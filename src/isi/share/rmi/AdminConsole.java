package isi.share.rmi;

import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.server.UnicastRemoteObject;
import java.util.Scanner;

/** Console d'administration (client RMI). Usage : AdminConsole [hote] [portRmi] */
public class AdminConsole {
    static class Listener extends UnicastRemoteObject implements AdminListener {
        Listener() throws RemoteException { }
        @Override public void onEvent(String e) { System.out.println("\n[événement] " + e); }
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "localhost";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 1099;
        AdminService admin = (AdminService) LocateRegistry.getRegistry(host, port).lookup(AdminService.NAME);
        Listener listener = new Listener();
        admin.addListener(listener);
        System.out.println("Connecté à l'administration. Commandes : users | stats | ban <nom> | unban <nom> | say <texte> | quit");
        Scanner sc = new Scanner(System.in);
        while (true) {
            System.out.print("admin> ");
            if (!sc.hasNextLine()) break;
            String[] p = sc.nextLine().trim().split("\\s+", 2);
            try {
                switch (p[0]) {
                    case "users" -> System.out.println(admin.getConnectedUsers());
                    case "stats" -> System.out.println(admin.getStats());
                    case "ban" -> System.out.println(admin.banUser(p[1]) ? "Banni." : "Utilisateur inconnu.");
                    case "unban" -> System.out.println(admin.unbanUser(p[1]) ? "Débanni." : "Utilisateur inconnu.");
                    case "say" -> admin.broadcast(p[1]);
                    case "quit" -> { admin.removeListener(listener); UnicastRemoteObject.unexportObject(listener, true); return; }
                    case "" -> { }
                    default -> System.out.println("Commande inconnue.");
                }
            } catch (ArrayIndexOutOfBoundsException e) { System.out.println("Argument manquant."); }
        }
        UnicastRemoteObject.unexportObject(listener, true);
    }
}
