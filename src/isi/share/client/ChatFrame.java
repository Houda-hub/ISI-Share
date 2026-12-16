package isi.share.client;

import javax.swing.*;

/** Fenêtre principale : simple coque autour de {@link ChatPanel} (qui porte toute l'interface). */
public class ChatFrame extends JFrame {
    private final ChatPanel panel;

    public ChatFrame(ClientConnection conn, String me) {
        super("ISI-Share - " + me);
        panel = new ChatPanel(conn, me);
        setContentPane(panel);
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        pack();
        setLocationRelativeTo(null);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { panel.quit(); }
        });
    }
}
