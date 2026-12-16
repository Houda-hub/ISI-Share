package isi.share.util;

import java.io.IOException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/** Journalisation simple et thread-safe dans un fichier (+ console). */
public final class Log {
    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static Path file = Paths.get("logs/isishare.log");

    private Log() { }

    public static synchronized void setFile(String path) { file = Paths.get(path); }

    public static synchronized void info(String msg) { write("INFO", msg); }
    public static synchronized void error(String msg) { write("ERROR", msg); }

    private static void write(String level, String msg) {
        String line = LocalDateTime.now().format(FMT) + " [" + level + "] [" + Thread.currentThread().getName() + "] " + msg;
        System.out.println(line);
        try {
            if (file.getParent() != null) Files.createDirectories(file.getParent());
            Files.writeString(file, line + System.lineSeparator(), StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException e) {
            System.err.println("Journal inaccessible : " + e.getMessage());
        }
    }
}
