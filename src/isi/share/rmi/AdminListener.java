package isi.share.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;

/** Callback RMI : le serveur notifie l'administrateur. */
public interface AdminListener extends Remote {
    void onEvent(String event) throws RemoteException;
}
