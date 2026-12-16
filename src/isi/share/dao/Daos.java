package isi.share.dao;

import isi.share.util.Config;
import isi.share.util.Log;

/** Regroupe les DAO et choisit JDBC si le pilote est disponible, sinon mémoire. */
public final class Daos implements AutoCloseable {
    public final UserDao users;
    public final MessageDao messages;
    public final FileDao files;
    public final boolean persistent;
    private final Database db;

    private Daos(UserDao u, MessageDao m, FileDao f, boolean p, Database db) {
        users = u; messages = m; files = f; persistent = p; this.db = db;
    }

    public static Daos create(Config cfg) {
        String url = cfg.get("db.url");
        if (Database.driverAvailable(url)) {
            Database db = new Database(url, cfg.get("db.user"), cfg.get("db.password"), cfg.getIntOr("db.pool.size", 4));
            try {
                db.initSchema();
            } catch (DaoException e) {
                db.close();
                throw new IllegalStateException("Connexion à la base impossible (" + url + ") : " + rootMessage(e)
                        + "\n  -> vérifiez que le serveur MySQL est démarré, ainsi que db.url, db.user et db.password dans config.properties", e);
            }
            Log.info("Base de données JDBC : " + url);
            return new Daos(new JdbcUserDao(db), new JdbcMessageDao(db), new JdbcFileDao(db), true, db);
        }
        Log.error("Aucun pilote JDBC pour " + url + " (placez le .jar dans lib/). Repli sur le stockage MÉMOIRE : les données seront perdues à l'arrêt.");
        return new Daos(new MemoryDaos.Users(), new MemoryDaos.Messages(), new MemoryDaos.Files(), false, null);
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        return t.getMessage();
    }

    @Override public void close() { if (db != null) db.close(); }
}
