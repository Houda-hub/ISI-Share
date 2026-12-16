package isi.share.rmi;

import javax.swing.*;

/** Console d'administration graphique. Usage : AdminFrame (puis « Se connecter » sur localhost:1099). */
public class AdminFrame extends JFrame {
    public AdminFrame() {
        super("ISI-Share - Administration");
        AdminPanel panel = new AdminPanel();
        setContentPane(panel);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        pack();
        setLocationRelativeTo(null);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { panel.shutdown(); dispose(); System.exit(0); }
        });
    }

    public static void main(String[] args) {
        SwingUtilities.invokeLater(() -> new AdminFrame().setVisible(true));
    }
}
