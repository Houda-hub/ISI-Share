package isi.share.model;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Unité d'échange du protocole : objet sérialisé envoyé via ObjectOutputStream (TCP). */
public class Message implements Serializable {
    private static final long serialVersionUID = 1L;

    public enum Type {
        REGISTER, LOGIN, LOGOUT, OK, ERROR,
        CHAT, PRIVATE, SYSTEM, USER_LIST,
        HISTORY_REQUEST, HISTORY_RESPONSE,
        FILE_UPLOAD, FILE_NOTICE, FILE_LIST_REQUEST, FILE_LIST, FILE_DOWNLOAD, FILE_CHUNK,
        TYPING,   // "est en train d'écrire" (client -> serveur -> destinataires)
        BACKLOG   // derniers messages envoyés au client juste après la connexion
    }

    private final Type type;
    private String sender;
    private String recipient;
    private String content;
    private LocalDateTime timestamp = LocalDateTime.now();
    private byte[] data;          // fragment de fichier
    private boolean last;         // dernier fragment ?
    private long total;           // taille totale du fichier
    private int udpPort;          // port UDP du client (présence)
    private Serializable payload; // liste d'utilisateurs, historique, fichiers...

    public Message(Type type) { this.type = type; }

    public static Message of(Type type, String sender, String recipient, String content) {
        return new Message(type).sender(sender).recipient(recipient).content(content);
    }

    public Message sender(String v) { sender = v; return this; }
    public Message recipient(String v) { recipient = v; return this; }
    public Message content(String v) { content = v; return this; }
    public Message timestamp(LocalDateTime v) { timestamp = v; return this; }
    public Message data(byte[] v) { data = v; return this; }
    public Message last(boolean v) { last = v; return this; }
    public Message total(long v) { total = v; return this; }
    public Message udpPort(int v) { udpPort = v; return this; }
    public Message payload(Serializable v) { payload = v; return this; }

    public Type getType() { return type; }
    public String getSender() { return sender; }
    public String getRecipient() { return recipient; }
    public String getContent() { return content == null ? "" : content; }
    public LocalDateTime getTimestamp() { return timestamp; }
    public byte[] getData() { return data; }
    public boolean isLast() { return last; }
    public long getTotal() { return total; }
    public int getUdpPort() { return udpPort; }
    public Serializable getPayload() { return payload; }

    @Override public String toString() {
        return "[" + type + "] " + sender + (recipient != null ? " -> " + recipient : "") + " : " + getContent();
    }
}
