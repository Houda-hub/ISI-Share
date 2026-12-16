package isi.share.client;

import javax.swing.*;

/** Fenêtre de connexion : simple coque autour de {@link LoginPanel}. Point d'entrée du client. */
public class LoginFrame extends JFrame {
    public LoginFrame() {
        super("ISI-Share - Connexion");
        setContentPane(new LoginPanel());
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setResizable(false);
        pack();
        setLocationRelativeTo(null);
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new LoginFrame().setVisible(true));
    }
}
