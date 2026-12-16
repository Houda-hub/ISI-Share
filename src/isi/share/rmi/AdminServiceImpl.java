package isi.share.rmi;

import isi.share.server.ChatServer;

import java.rmi.RemoteException;
import java.rmi.server.UnicastRemoteObject;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public class AdminServiceImpl extends UnicastRemoteObject implements AdminService {
    private final transient ChatServer server;
    private final transient List<AdminListener> listeners = new CopyOnWriteArrayList<>();

    public AdminServiceImpl(ChatServer server) throws RemoteException { this.server = server; }

    @Override public List<String> getConnectedUsers() { return server.onlineUsers(); }
    @Override public List<AdminUserInfo> getUsers() { return new java.util.ArrayList<>(server.adminUsers()); }
    @Override public boolean kickUser(String u) { return server.kick(u); }
    @Override public boolean banUser(String u) { return server.ban(u, true); }
    @Override public boolean unbanUser(String u) { return server.ban(u, false); }
    @Override public ServerStats getStats() { return server.stats(); }
    @Override public void broadcast(String msg) { server.broadcastSystem("[Admin] " + msg); }
    @Override public void addListener(AdminListener l) { listeners.add(l); }
    @Override public void removeListener(AdminListener l) { listeners.remove(l); }

    /** Callback vers les consoles d'administration abonnées (en arrière-plan). */
    public void fire(String event) {
        for (AdminListener l : listeners) {
            server.pool().submit(() -> {
                try { l.onEvent(event); }
                catch (RemoteException e) { listeners.remove(l); }
            });
        }
    }
}
