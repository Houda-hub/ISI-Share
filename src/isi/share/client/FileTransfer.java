package isi.share.client;

import isi.share.model.Message;
import isi.share.model.Message.Type;

import java.io.*;
import java.util.Arrays;
import java.util.function.IntConsumer;

/** Envoi d'un fichier par fragments (à exécuter hors du thread graphique). */
public final class FileTransfer {
    private static final int CHUNK = 32 * 1024;
    private FileTransfer() { }

    public static void upload(ClientConnection conn, File file, IntConsumer progress) throws IOException {
        long total = file.length();
        long sent = 0;
        try (InputStream is = new BufferedInputStream(new FileInputStream(file))) {
            byte[] buf = new byte[CHUNK];
            int n;
            boolean any = false;
            while ((n = is.read(buf)) > 0) {
                any = true;
                sent += n;
                conn.send(new Message(Type.FILE_UPLOAD).content(file.getName())
                        .data(Arrays.copyOf(buf, n)).last(sent >= total).total(total));
                progress.accept((int) (sent * 100 / total));
            }
            if (!any) conn.send(new Message(Type.FILE_UPLOAD).content(file.getName()).data(new byte[0]).last(true));
        }
        progress.accept(100);
    }
}
