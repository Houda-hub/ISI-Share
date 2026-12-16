package isi.share.dao;

import java.sql.*;

/** Accès JDBC avec pool de connexions (SQLite ou MySQL selon db.url). */
public final class Database implements AutoCloseable {
    private final String url, user, password;
    private final ConnectionPool pool;

    public Database(String url, String user, String password) { this(url, user, password, 4); }

    public Database(String url, String user, String password, int poolSize) {
        this.url = url; this.user = user; this.password = password;
        // SQLite n'accepte qu'un seul écrivain : une seule connexion évite les erreurs "database is locked"
        int size = url.startsWith("jdbc:sqlite") ? 1 : poolSize;
        this.pool = new ConnectionPool(this::openPhysical, size, 10_000);
    }

    public static boolean driverAvailable(String url) {
        try { DriverManager.getDriver(url); return true; }
        catch (SQLException e) { return false; }
    }

    private Connection openPhysical() throws SQLException {
        return (user == null || user.isEmpty())
                ? DriverManager.getConnection(url)
                : DriverManager.getConnection(url, user, password);
    }

    /** Emprunte une connexion au pool ; {@code close()} la rend au pool. */
    public Connection open() throws SQLException { return pool.borrow(); }

    public int physicalConnections() { return pool.createdCount(); }

    @Override public void close() { pool.close(); }

    public void initSchema() {
        boolean mysql = url.startsWith("jdbc:mysql") || url.startsWith("jdbc:mariadb");
        String suffix = mysql ? " ENGINE=InnoDB DEFAULT CHARSET=utf8mb4" : "";
        String[] ddl = {
            "CREATE TABLE IF NOT EXISTS utilisateur (nom VARCHAR(50) PRIMARY KEY, mot_de_passe VARCHAR(128) NOT NULL, sel VARCHAR(64) NOT NULL, banni INT NOT NULL DEFAULT 0)" + suffix,
            "CREATE TABLE IF NOT EXISTS message (expediteur VARCHAR(50), destinataire VARCHAR(50), contenu TEXT, type VARCHAR(20) NOT NULL, cree_le BIGINT NOT NULL)" + suffix,
            "CREATE TABLE IF NOT EXISTS fichier (nom VARCHAR(255) PRIMARY KEY, proprietaire VARCHAR(50) NOT NULL, taille BIGINT NOT NULL, cree_le BIGINT NOT NULL)" + suffix
        };
        String[] indexes = {
            "CREATE INDEX idx_message_date ON message(cree_le)",
            "CREATE INDEX idx_message_dest ON message(destinataire)"
        };
        try (Connection c = open(); Statement s = c.createStatement()) {
            for (String q : ddl) s.execute(q);
            for (String q : indexes) {           // l'index existe peut-être déjà : on ignore cette erreur précise
                try { s.execute(q); } catch (SQLException ignored) { }
            }
        } catch (SQLException e) { throw new DaoException(e); }
    }
}
