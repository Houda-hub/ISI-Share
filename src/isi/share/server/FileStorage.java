package isi.share.server;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.*;

/** Stockage des fichiers partagés sur le disque du serveur. */
public class FileStorage {
    private final Path dir;

    public FileStorage(String dir) throws IOException {
        this.dir = Paths.get(dir);
        Files.createDirectories(this.dir);
    }

    /** Nom sûr (sans chemin) et unique : photo.png, photo(1).png ... */
    public synchronized String uniqueName(String requested) {
        String base = Paths.get(requested == null || requested.isBlank() ? "fichier" : requested).getFileName().toString()
                .replaceAll("[^A-Za-z0-9._() -]", "_");
        String name = base;
        int i = 1;
        int dot = base.lastIndexOf('.');
        while (Files.exists(dir.resolve(name))) {
            name = dot > 0 ? base.substring(0, dot) + "(" + i + ")" + base.substring(dot) : base + "(" + i + ")";
            i++;
        }
        try { Files.createFile(dir.resolve(name)); } catch (IOException e) { throw new IllegalStateException(e); }
        return name;
    }

    public Path path(String name) { return dir.resolve(Paths.get(name).getFileName().toString()); }
    public OutputStream openWrite(String name) throws IOException { return Files.newOutputStream(path(name)); }
    public void delete(String name) { try { Files.deleteIfExists(path(name)); } catch (IOException ignored) { } }
}
