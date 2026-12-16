package isi.share.client;

import isi.share.model.Message;

import java.io.*;
import java.util.function.IntConsumer;

/** Reçoit les fragments FILE_CHUNK et les écrit dans un fichier local. */
public class Downloader {
    private final OutputStream out;
    private final IntConsumer progress;
    private final Runnable onDone;
    private long received;

    public Downloader(File target, IntConsumer progress, Runnable onDone) throws IOException {
        this.out = new BufferedOutputStream(new FileOutputStream(target));
        this.progress = progress;
        this.onDone = onDone;
    }

    public void accept(Message chunk) throws IOException {
        byte[] d = chunk.getData();
        if (d != null) { out.write(d); received += d.length; }
        if (chunk.getTotal() > 0) progress.accept((int) (received * 100 / chunk.getTotal()));
        if (chunk.isLast()) { out.close(); progress.accept(100); onDone.run(); }
    }

    public void abort() { try { out.close(); } catch (IOException ignored) { } }
}
