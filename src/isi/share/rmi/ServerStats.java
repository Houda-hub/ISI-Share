package isi.share.rmi;

import java.io.Serializable;
import java.util.Map;

public class ServerStats implements Serializable {
    private static final long serialVersionUID = 1L;
    public final int connectedUsers, registeredUsers, totalMessages, totalFiles;
    public final long uptimeSeconds;
    public final Map<String, Long> topSenders;

    public ServerStats(int connected, int registered, int messages, int files, long uptime, Map<String, Long> top) {
        connectedUsers = connected; registeredUsers = registered; totalMessages = messages;
        totalFiles = files; uptimeSeconds = uptime; topSenders = top;
    }

    @Override public String toString() {
        return "Connectés : " + connectedUsers + " | Comptes : " + registeredUsers + " | Messages : " + totalMessages
                + " | Fichiers : " + totalFiles + " | Uptime : " + uptimeSeconds + " s | Top : " + topSenders;
    }
}
