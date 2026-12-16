package isi.share.server;

import isi.share.model.FileInfo;
import isi.share.model.Message;
import isi.share.model.Message.Type;
import isi.share.util.Log;
import isi.share.util.Wire;

import java.io.*;
import java.net.Socket;
import java.net.SocketException;
import java.nio.file.*;
import java.time.LocalDateTime;
import java.util.ArrayList;

/** Un thread (via ExecutorService) par client connecté. */
public class ClientHandler implements Runnable {
    private static final int CHUNK = 32 * 1024;
    private static final int MAX_TEXT = 2000;
    private static final int BACKLOG_SIZE = 50;

    private final ChatServer server;
    private final Socket socket;
    private ObjectOutputStream out;
    private ObjectInputStream in;
    private volatile String username;
    private volatile int udpPort;
    private volatile boolean ready;

    // état d'un upload en cours
    private OutputStream upload;
    private String uploadName;
    private long uploadBytes;

    public ClientHandler(ChatServer server, Socket socket) { this.server = server; this.socket = socket; }

    public String username() { return username; }
    public int udpPort() { return udpPort; }
    public boolean isReady() { return ready; }
    public java.net.InetAddress address() { return socket.getInetAddress(); }

    @Override public void run() {
        try {
            out = new ObjectOutputStream(socket.getOutputStream());
            out.flush();
            in = Wire.protect(new ObjectInputStream(socket.getInputStream()));
            if (authenticate()) loop();
        } catch (EOFException | SocketException e) {
            // déconnexion brutale du client
        } catch (IOException | ClassNotFoundException e) {
            Log.error("Client " + username + " : " + e);
        } finally {
            cleanup();
        }
    }

    private boolean authenticate() throws IOException, ClassNotFoundException {
        while (true) {
            Message m = (Message) in.readObject();
            switch (m.getType()) {
                case REGISTER -> {
                    String err = server.auth().register(m.getSender(), m.getContent());
                    if (err == null) server.userRegistered();
                    send(err == null ? Message.of(Type.OK, null, null, "Compte créé, vous pouvez vous connecter")
                                     : Message.of(Type.ERROR, null, null, err));
                }
                case LOGIN -> {
                    var r = server.auth().login(m.getSender(), m.getContent());
                    if (r == AuthService.LoginResult.LOCKED) send(Message.of(Type.ERROR, null, null,
                            "Trop de tentatives échouées. Réessayez dans " + server.auth().lockSecondsLeft(m.getSender()) + " s"));
                    else if (r == AuthService.LoginResult.BANNED) send(Message.of(Type.ERROR, null, null, "Vous êtes banni"));
                    else if (r != AuthService.LoginResult.OK) send(Message.of(Type.ERROR, null, null, "Identifiants incorrects"));
                    else {
                        username = m.getSender();
                        udpPort = m.getUdpPort();
                        if (!server.tryRegister(this)) {
                            username = null;
                            send(Message.of(Type.ERROR, null, null, "Utilisateur déjà connecté"));
                        } else {
                            send(Message.of(Type.OK, null, null, "Bienvenue " + username));
                            ready = true;
                            server.userJoined(this);
                            send(new Message(Type.BACKLOG).payload(server.history().recent(username, BACKLOG_SIZE)));
                            return true;
                        }
                    }
                }
                case LOGOUT -> { return false; }
                default -> send(Message.of(Type.ERROR, null, null, "Authentification requise"));
            }
        }
    }

    private void loop() throws IOException, ClassNotFoundException {
        while (true) {
            Message m = (Message) in.readObject();
            switch (m.getType()) {
                case CHAT -> {
                    String text = checkedText(m.getContent());
                    if (text != null) {
                        Message msg = Message.of(Type.CHAT, username, null, text);
                        server.store(msg);
                        server.broadcast(msg);
                    }
                }
                case PRIVATE -> {
                    String text = checkedText(m.getContent());
                    if (text != null) handlePrivate(m.getRecipient(), text);
                }
                case TYPING -> server.typing(username, blankToNull(m.getRecipient()));
                case HISTORY_REQUEST -> send(new Message(Type.HISTORY_RESPONSE)
                        .payload(server.history().search(username, m.getContent(), m.getRecipient())));
                case FILE_LIST_REQUEST -> send(new Message(Type.FILE_LIST)
                        .payload(new ArrayList<>(server.files().findAll())));
                case FILE_UPLOAD -> handleUpload(m);
                case FILE_DOWNLOAD -> {
                    String name = m.getContent();
                    server.pool().submit(() -> streamFile(name));   // transfert en arrière-plan
                }
                case LOGOUT -> { return; }
                default -> send(Message.of(Type.ERROR, null, null, "Commande inconnue : " + m.getType()));
            }
        }
    }

    /** Message privé : remis tout de suite si le destinataire est connecté, sinon conservé pour sa prochaine connexion. */
    private void handlePrivate(String to, String text) {
        if (to == null || to.isBlank() || to.equals(username)) {
            send(Message.of(Type.ERROR, null, null, "Destinataire invalide"));
            return;
        }
        Message msg = Message.of(Type.PRIVATE, username, to, text);
        if (server.sendTo(to, msg)) {
            server.store(msg);
            send(msg);
        } else if (server.auth().exists(to)) {
            server.store(msg);
            send(msg);
            send(Message.of(Type.SYSTEM, "serveur", null, to + " est hors ligne : il recevra le message à sa prochaine connexion"));
        } else {
            send(Message.of(Type.ERROR, null, null, "Utilisateur inconnu : " + to));
        }
    }

    /** @return le texte nettoyé, ou null (avec erreur envoyée si trop long) s'il ne faut pas le traiter. */
    private String checkedText(String raw) {
        String t = raw == null ? "" : raw.strip();
        if (t.isEmpty()) return null;
        if (t.length() > MAX_TEXT) {
            send(Message.of(Type.ERROR, null, null, "Message trop long (maximum " + MAX_TEXT + " caractères)"));
            return null;
        }
        return t;
    }

    private static String blankToNull(String s) { return s == null || s.isBlank() ? null : s; }

    private void handleUpload(Message m) throws IOException {
        if (upload == null) {
            uploadName = server.storage().uniqueName(m.getContent());
            upload = server.storage().openWrite(uploadName);
            uploadBytes = 0;
        }
        byte[] d = m.getData();
        if (d != null) {
            uploadBytes += d.length;
            if (uploadBytes > server.maxFileBytes()) {
                abortUpload();
                send(Message.of(Type.ERROR, null, null, "Fichier trop volumineux (max " + server.maxFileBytes() / (1024 * 1024) + " Mo)"));
                return;
            }
            upload.write(d);
        }
        if (m.isLast()) {
            upload.close();
            upload = null;
            FileInfo fi = new FileInfo(uploadName, username, uploadBytes, LocalDateTime.now());
            server.files().save(fi);
            Message notice = Message.of(Type.FILE_NOTICE, username, null, "a partagé le fichier : " + uploadName);
            server.store(notice);
            server.broadcast(notice);
            Log.info(username + " a envoyé " + uploadName + " (" + uploadBytes + " octets)");
        }
    }

    private void abortUpload() {
        try { if (upload != null) upload.close(); } catch (IOException ignored) { }
        upload = null;
        if (uploadName != null) server.storage().delete(uploadName);
    }

    private void streamFile(String name) {
        try {
            if (server.files().findByName(name).isEmpty()) {
                send(Message.of(Type.ERROR, null, null, "Fichier introuvable : " + name));
                return;
            }
            Path p = server.storage().path(name);
            long total = Files.size(p);
            if (total == 0) { send(new Message(Type.FILE_CHUNK).content(name).data(new byte[0]).last(true).total(0)); return; }
            try (InputStream is = new BufferedInputStream(Files.newInputStream(p))) {
                byte[] buf = new byte[CHUNK];
                long sent = 0;
                int n;
                while ((n = is.read(buf)) > 0) {
                    sent += n;
                    send(new Message(Type.FILE_CHUNK).content(name).data(java.util.Arrays.copyOf(buf, n)).last(sent >= total).total(total));
                }
            }
        } catch (IOException e) {
            Log.error("Téléchargement de " + name + " : " + e);
        }
    }

    /** Écriture synchronisée : plusieurs threads peuvent écrire vers ce client. */
    public synchronized void send(Message m) {
        try {
            out.writeObject(m);
            out.flush();
            out.reset();
        } catch (IOException e) {
            close();
        }
    }

    public void close() { try { socket.close(); } catch (IOException ignored) { } }

    private void cleanup() {
        abortUpload();
        if (username != null) server.userLeft(this);
        close();
    }
}
