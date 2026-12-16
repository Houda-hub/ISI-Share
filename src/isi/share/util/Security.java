package isi.share.util;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.InvalidKeySpecException;

/**
 * Sel aléatoire + dérivation de clé PBKDF2-HMAC-SHA256 (120 000 itérations).
 * Les anciens comptes (simple SHA-256 salé) restent vérifiables et sont migrés à la première connexion.
 */
public final class Security {
    private static final String PREFIX = "pbkdf2$";
    private static final int ITERATIONS = 120_000;
    private static final int KEY_BITS = 256;

    private Security() { }

    public static String newSalt() {
        byte[] b = new byte[16];
        new SecureRandom().nextBytes(b);
        return hex(b);
    }

    /** Hachage courant : {@code pbkdf2$<itérations>$<hex>}. */
    public static String hash(String password, String salt) {
        return PREFIX + ITERATIONS + "$" + hex(pbkdf2(password, salt, ITERATIONS));
    }

    /** Ancien format (SHA-256 de sel + mot de passe), conservé pour migrer les comptes existants. */
    public static String legacyHash(String password, String salt) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return hex(md.digest((salt + password).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Vérifie un mot de passe contre un hachage stocké (nouveau ou ancien format), en temps constant. */
    public static boolean verify(String password, String salt, String stored) {
        if (password == null || salt == null || stored == null) return false;
        String computed;
        if (stored.startsWith(PREFIX)) {
            String[] p = stored.split("\\$");
            if (p.length != 3) return false;
            try { computed = PREFIX + p[1] + "$" + hex(pbkdf2(password, salt, Integer.parseInt(p[1]))); }
            catch (NumberFormatException e) { return false; }
        } else {
            computed = legacyHash(password, salt);
        }
        return MessageDigest.isEqual(computed.getBytes(StandardCharsets.UTF_8), stored.getBytes(StandardCharsets.UTF_8));
    }

    /** Vrai si le hachage stocké utilise l'ancien format. */
    public static boolean needsUpgrade(String stored) { return stored == null || !stored.startsWith(PREFIX); }

    private static byte[] pbkdf2(String password, String salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt.getBytes(StandardCharsets.UTF_8), iterations, KEY_BITS);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (NoSuchAlgorithmException | InvalidKeySpecException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String hex(byte[] b) {
        StringBuilder sb = new StringBuilder(b.length * 2);
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
