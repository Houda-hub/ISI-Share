package isi.share.model;

/** Compte utilisateur (mot de passe stocké salé + haché). */
public class UserAccount {
    private final String username, passwordHash, salt;
    private boolean banned;

    public UserAccount(String username, String passwordHash, String salt, boolean banned) {
        this.username = username; this.passwordHash = passwordHash; this.salt = salt; this.banned = banned;
    }
    public String getUsername() { return username; }
    public String getPasswordHash() { return passwordHash; }
    public String getSalt() { return salt; }
    public boolean isBanned() { return banned; }
    public void setBanned(boolean b) { banned = b; }
}
