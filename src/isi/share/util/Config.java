package isi.share.util;

import java.io.*;
import java.util.Properties;

/** Configuration chargée depuis config.properties (créé avec les valeurs par défaut s'il n'existe pas). */
public class Config {
    private final Properties props;

    private Config(Properties p) { props = p; }

    public static Config defaults() {
        Properties d = new Properties();
        d.setProperty("tcp.port", "5000");
        d.setProperty("udp.port", "5001");
        d.setProperty("rmi.port", "1099");
        d.setProperty("db.url", "jdbc:sqlite:isishare.db");
        d.setProperty("db.user", "");
        d.setProperty("db.password", "");
        d.setProperty("db.pool.size", "4");
        d.setProperty("storage.dir", "storage");
        d.setProperty("max.file.mb", "20");
        d.setProperty("log.file", "logs/isishare.log");
        return new Config(d);
    }

    public static Config load(String path) {
        Config c = defaults();
        File f = new File(path);
        if (f.exists()) {
            try (Reader r = new FileReader(f)) { c.props.load(r); }
            catch (IOException e) { System.err.println("Config illisible : " + e.getMessage()); }
        } else {
            try (Writer w = new FileWriter(f)) { c.props.store(w, "Configuration ISI-Share"); }
            catch (IOException ignored) { }
        }
        return c;
    }

    public String get(String k) { return props.getProperty(k); }
    public int getInt(String k) { return Integer.parseInt(props.getProperty(k).trim()); }
    public int getIntOr(String k, int def) {
        try { return Integer.parseInt(props.getProperty(k).trim()); } catch (RuntimeException e) { return def; }
    }
    public Config set(String k, String v) { props.setProperty(k, v); return this; }
}
