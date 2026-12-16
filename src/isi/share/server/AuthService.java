package isi.share.server;

import isi.share.dao.UserDao;
import isi.share.model.UserAccount;
import isi.share.util.Security;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.regex.Pattern;

/** Inscription et authentification (PBKDF2, migration des anciens hachages, verrouillage anti force brute). */
public class AuthService {
    public enum LoginResult { OK, BAD_CREDENTIALS, BANNED, LOCKED }

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,20}");
    private static final int TRACKED_MAX = 5000;

    private static final class Attempts { int failures; long lockedUntil; }

    private final UserDao users;
    private final LongSupplier clock;
    private final int maxFailures;
    private final long lockMillis;
    private final Map<String, Attempts> attempts = new ConcurrentHashMap<>();

    public AuthService(UserDao users) { this(users, System::currentTimeMillis, 5, 30_000); }

    /** Constructeur complet (horloge injectable pour les tests). */
    public AuthService(UserDao users, LongSupplier clock, int maxFailures, long lockMillis) {
        this.users = users; this.clock = clock; this.maxFailures = maxFailures; this.lockMillis = lockMillis;
    }

    /** @return null si OK, sinon le message d'erreur. */
    public synchronized String register(String name, String password) {
        if (name == null || !NAME.matcher(name).matches()) return "Nom invalide (3-20 caractères : lettres, chiffres, _)";
        if (password == null || password.length() < 4) return "Mot de passe trop court (4 minimum)";
        if (users.findByUsername(name).isPresent()) return "Ce nom est déjà utilisé";
        String salt = Security.newSalt();
        users.save(new UserAccount(name, Security.hash(password, salt), salt, false));
        return null;
    }

    public boolean exists(String name) { return name != null && users.findByUsername(name).isPresent(); }

    public LoginResult login(String name, String password) {
        String key = name == null ? "" : name;
        if (attempts.size() > TRACKED_MAX) purge();
        Attempts a = attempts.computeIfAbsent(key, k -> new Attempts());
        synchronized (a) {
            long now = clock.getAsLong();
            if (a.lockedUntil > now) return LoginResult.LOCKED;
            Optional<UserAccount> u = users.findByUsername(key);
            if (u.isEmpty() || !Security.verify(password, u.get().getSalt(), u.get().getPasswordHash())) {
                if (++a.failures >= maxFailures) { a.lockedUntil = now + lockMillis; a.failures = 0; }
                return a.lockedUntil > now ? LoginResult.LOCKED : LoginResult.BAD_CREDENTIALS;
            }
            a.failures = 0;
            UserAccount acc = u.get();
            if (Security.needsUpgrade(acc.getPasswordHash())) {          // migration SHA-256 -> PBKDF2
                users.save(new UserAccount(acc.getUsername(), Security.hash(password, acc.getSalt()), acc.getSalt(), acc.isBanned()));
            }
            return acc.isBanned() ? LoginResult.BANNED : LoginResult.OK;
        }
    }

    /** Secondes restantes avant la fin du verrouillage d'un compte (0 si non verrouillé). */
    public long lockSecondsLeft(String name) {
        Attempts a = attempts.get(name == null ? "" : name);
        if (a == null) return 0;
        long left = a.lockedUntil - clock.getAsLong();
        return left <= 0 ? 0 : (left + 999) / 1000;
    }

    private void purge() {
        long now = clock.getAsLong();
        attempts.entrySet().removeIf(e -> e.getValue().failures == 0 && e.getValue().lockedUntil <= now);
    }

    /** @return false si l'utilisateur n'existe pas. */
    public synchronized boolean setBanned(String name, boolean banned) {
        Optional<UserAccount> u = users.findByUsername(name);
        if (u.isEmpty()) return false;
        u.get().setBanned(banned);
        users.save(u.get());
        return true;
    }
}
