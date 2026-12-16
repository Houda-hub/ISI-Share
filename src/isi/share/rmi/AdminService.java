package isi.share.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.List;

/** Interface distante d'administration du serveur. */
public interface AdminService extends Remote {
    String NAME = "AdminService";
    List<String> getConnectedUsers() throws RemoteException;
    List<AdminUserInfo> getUsers() throws RemoteException;      // tous les comptes (en ligne / banni)
    boolean kickUser(String username) throws RemoteException;   // déconnexion sans bannissement
    boolean banUser(String username) throws RemoteException;
    boolean unbanUser(String username) throws RemoteException;
    ServerStats getStats() throws RemoteException;
    void broadcast(String message) throws RemoteException;
    void addListener(AdminListener l) throws RemoteException;
    void removeListener(AdminListener l) throws RemoteException;
}
