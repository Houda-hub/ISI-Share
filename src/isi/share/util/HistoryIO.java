package isi.share.util;

import isi.share.model.Message;

import java.io.*;
import java.nio.file.*;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** Export CSV et sauvegarde / chargement d'un historique par sérialisation d'objets. */
public final class HistoryIO {
    private HistoryIO() { }

    public static void exportCsv(List<Message> list, File f) throws IOException {
        DateTimeFormatter fmt = DateTimeFormatter.ISO_LOCAL_DATE_TIME;
        String body = list.stream()
                .map(m -> String.join(";", fmt.format(m.getTimestamp()), m.getType().name(),
                        nz(m.getSender()), nz(m.getRecipient()), "\"" + m.getContent().replace("\"", "\"\"") + "\""))
                .collect(Collectors.joining(System.lineSeparator()));
        Files.writeString(f.toPath(), "date;type;expediteur;destinataire;contenu" + System.lineSeparator() + body);
    }

    public static void save(List<Message> list, File f) throws IOException {
        try (ObjectOutputStream out = new ObjectOutputStream(new BufferedOutputStream(new FileOutputStream(f)))) {
            out.writeObject(new ArrayList<>(list));
        }
    }

    @SuppressWarnings("unchecked")
    public static List<Message> load(File f) throws IOException, ClassNotFoundException {
        try (ObjectInputStream in = Wire.protect(new ObjectInputStream(new BufferedInputStream(new FileInputStream(f))))) {
            return (List<Message>) in.readObject();
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }
}
