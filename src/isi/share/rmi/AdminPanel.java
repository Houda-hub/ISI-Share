package isi.share.rmi;

import isi.share.ui.Theme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import java.awt.*;
import java.rmi.RemoteException;
import java.rmi.registry.LocateRegistry;
import java.rmi.server.UnicastRemoteObject;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Console d'administration graphique (client RMI) : comptes, statistiques en direct,
 * bannissement, déconnexion forcée, annonce générale et journal des événements reçus par callback.
 */
public class AdminPanel extends JPanel {
    /** Photo de l'état du serveur à un instant donné. */
    public record Snapshot(List<AdminUserInfo> users, ServerStats stats) { }

    /** Callback RMI : le serveur nous prévient de chaque événement. */
    private class Listener extends UnicastRemoteObject implements AdminListener {
        Listener() throws RemoteException { }
        @Override public void onEvent(String event) {
            SwingUtilities.invokeLater(() -> { log(event); refreshAsync(); });
        }
    }

    private final JTextField host = new JTextField("localhost");
    private final JTextField port = new JTextField("1099");
    private final Theme.RoundButton connectBtn = new Theme.RoundButton("Se connecter", Theme.ACCENT, Theme.ACCENT_DARK, Color.WHITE);
    private final JLabel state = new JLabel("Non connecté");
    private final DefaultTableModel tableModel = new DefaultTableModel(new Object[]{"Utilisateur", "Présence", "Statut"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(tableModel);
    private final JLabel[] cards = new JLabel[5];
    private final DefaultListModel<String> topModel = new DefaultListModel<>();
    private final JTextArea events = new JTextArea();
    private final JTextField announce = new JTextField();
    private final JButton banBtn = button("Bannir"), unbanBtn = button("Débannir"), kickBtn = button("Déconnecter"), sayBtn = button("Annoncer");
    private final javax.swing.Timer autoRefresh = new javax.swing.Timer(5000, e -> refreshAsync());

    private AdminService admin;
    private Listener listener;

    public AdminPanel() {
        super(new BorderLayout());
        setBackground(Theme.BG_MAIN);
        setPreferredSize(new Dimension(980, 640));
        add(topBar(), BorderLayout.NORTH);
        add(body(), BorderLayout.CENTER);
        add(actionBar(), BorderLayout.SOUTH);
        setConnected(false);

        connectBtn.addActionListener(e -> { if (admin == null) connectAsync(); else disconnect(); });
        banBtn.addActionListener(e -> act("ban"));
        unbanBtn.addActionListener(e -> act("unban"));
        kickBtn.addActionListener(e -> act("kick"));
        sayBtn.addActionListener(e -> sendAnnouncement());
        announce.addActionListener(e -> sendAnnouncement());
    }

    // ------------------------------------------------------------------ construction

    private static JButton button(String t) {
        Theme.RoundButton b = new Theme.RoundButton(t, Theme.BG_CARD, Theme.BG_INPUT, Theme.TEXT);
        b.setFont(Theme.font(Font.BOLD, 13));
        b.setBorder(new EmptyBorder(8, 16, 8, 16));
        return b;
    }

    private JPanel topBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setBackground(Theme.BG_DEEP);
        bar.setBorder(new EmptyBorder(14, 20, 14, 20));
        JLabel title = new JLabel("ISI-Share  \u2022  Administration");
        title.setFont(Theme.font(Font.BOLD, 18));
        title.setForeground(Theme.ACCENT_ALT);
        Theme.styleField(host);
        Theme.styleField(port);
        host.setPreferredSize(new Dimension(160, 38));
        port.setPreferredSize(new Dimension(70, 38));
        state.setFont(Theme.font(Font.PLAIN, 12));
        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(state);
        right.add(host);
        right.add(port);
        right.add(connectBtn);
        bar.add(title, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JPanel body() {
        JPanel body = new JPanel(new GridLayout(1, 2, 16, 0));
        body.setOpaque(false);
        body.setBorder(new EmptyBorder(16, 20, 8, 20));

        // comptes
        table.setBackground(Theme.BG_MAIN);
        table.setForeground(Theme.TEXT);
        table.setGridColor(Theme.BORDER);
        table.setRowHeight(34);
        table.setShowVerticalLines(false);
        table.setFont(Theme.font(Font.PLAIN, 13));
        table.setSelectionBackground(Theme.BG_CARD);
        table.setSelectionForeground(Theme.TEXT);
        table.setIntercellSpacing(new Dimension(0, 1));
        table.getTableHeader().setBackground(Theme.BG_SIDEBAR);
        table.getTableHeader().setForeground(Theme.TEXT_MUTED);
        table.getTableHeader().setFont(Theme.font(Font.BOLD, 12));
        table.getTableHeader().setReorderingAllowed(false);
        DefaultTableCellRenderer cell = new DefaultTableCellRenderer() {
            @Override public Component getTableCellRendererComponent(JTable t, Object v, boolean sel, boolean foc, int r, int c) {
                super.getTableCellRendererComponent(t, v, sel, foc, r, c);
                setBorder(new EmptyBorder(0, 12, 0, 12));
                String s = String.valueOf(v);
                setForeground(s.equals("En ligne") ? Theme.ONLINE : s.equals("Banni") ? Theme.ERROR : s.equals("Hors ligne") ? Theme.TEXT_MUTED : Theme.TEXT);
                setBackground(sel ? Theme.BG_CARD : Theme.BG_MAIN);
                return this;
            }
        };
        table.setDefaultRenderer(Object.class, cell);
        JScrollPane tableScroll = new JScrollPane(table);
        Theme.slimScroll(tableScroll);
        tableScroll.getViewport().setBackground(Theme.BG_MAIN);
        tableScroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        JPanel left = new JPanel(new BorderLayout(0, 8));
        left.setOpaque(false);
        left.add(caption("Comptes"), BorderLayout.NORTH);
        left.add(tableScroll, BorderLayout.CENTER);

        // statistiques + journal
        JPanel cardRow = new JPanel(new GridLayout(1, 5, 8, 0));
        cardRow.setOpaque(false);
        String[] names = {"Connectés", "Comptes", "Messages", "Fichiers", "Durée"};
        for (int i = 0; i < 5; i++) {
            cards[i] = new JLabel("-");
            cards[i].setFont(Theme.font(Font.BOLD, 20));
            cards[i].setForeground(Theme.TEXT);
            JLabel cap = new JLabel(names[i]);
            cap.setFont(Theme.font(Font.PLAIN, 11));
            cap.setForeground(Theme.TEXT_MUTED);
            Theme.RoundPanel card = new Theme.RoundPanel(new BorderLayout(), 14, Theme.BG_CARD, null);
            card.setBorder(new EmptyBorder(10, 12, 10, 12));
            card.add(cards[i], BorderLayout.CENTER);
            card.add(cap, BorderLayout.SOUTH);
            cardRow.add(card);
        }
        JList<String> top = new JList<>(topModel);
        top.setBackground(Theme.BG_MAIN);
        top.setForeground(Theme.TEXT);
        top.setFont(Theme.font(Font.PLAIN, 13));
        top.setVisibleRowCount(5);
        top.setEnabled(false);
        top.setCellRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean s, boolean f) {
                JLabel c = (JLabel) super.getListCellRendererComponent(l, v, i, false, false);
                c.setForeground(Theme.TEXT);
                c.setBorder(new EmptyBorder(3, 10, 3, 10));
                return c;
            }
        });
        events.setEditable(false);
        events.setLineWrap(true);
        events.setWrapStyleWord(true);
        events.setBackground(Theme.BG_MAIN);
        events.setForeground(Theme.TEXT);
        events.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        events.setBorder(new EmptyBorder(8, 10, 8, 10));
        JScrollPane evScroll = new JScrollPane(events);
        Theme.slimScroll(evScroll);
        evScroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        JScrollPane topScroll = new JScrollPane(top);
        Theme.slimScroll(topScroll);
        topScroll.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        topScroll.setPreferredSize(new Dimension(100, 120));

        JPanel right = new JPanel();
        right.setOpaque(false);
        right.setLayout(new BoxLayout(right, BoxLayout.Y_AXIS));
        right.add(caption("Serveur en direct"));
        right.add(Box.createRigidArea(new Dimension(0, 8)));
        right.add(cardRow);
        right.add(Box.createRigidArea(new Dimension(0, 14)));
        right.add(caption("Expéditeurs les plus actifs"));
        right.add(Box.createRigidArea(new Dimension(0, 8)));
        right.add(topScroll);
        right.add(Box.createRigidArea(new Dimension(0, 14)));
        right.add(caption("Événements (callbacks RMI)"));
        right.add(Box.createRigidArea(new Dimension(0, 8)));
        right.add(evScroll);
        for (Component c : right.getComponents()) if (c instanceof JComponent j) j.setAlignmentX(Component.LEFT_ALIGNMENT);

        body.add(left);
        body.add(right);
        return body;
    }

    private JPanel actionBar() {
        JPanel bar = new JPanel(new BorderLayout(16, 0));
        bar.setOpaque(false);
        bar.setBorder(new EmptyBorder(8, 20, 16, 20));
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actions.setOpaque(false);
        banBtn.setForeground(Theme.ERROR);
        actions.add(banBtn); actions.add(unbanBtn); actions.add(kickBtn);
        Theme.styleField(announce);
        JPanel say = new JPanel(new BorderLayout(8, 0));
        say.setOpaque(false);
        say.add(announce, BorderLayout.CENTER);
        say.add(sayBtn, BorderLayout.EAST);
        bar.add(actions, BorderLayout.WEST);
        bar.add(say, BorderLayout.CENTER);
        return bar;
    }

    private static JLabel caption(String t) {
        JLabel l = new JLabel(t.toUpperCase());
        l.setFont(Theme.font(Font.BOLD, 11));
        l.setForeground(Theme.TEXT_MUTED);
        return l;
    }

    // ------------------------------------------------------------------ logique

    private void setConnected(boolean on) {
        connectBtn.setText(on ? "Se déconnecter" : "Se connecter");
        for (JComponent c : new JComponent[]{banBtn, unbanBtn, kickBtn, sayBtn, announce}) c.setEnabled(on);
        host.setEnabled(!on);
        port.setEnabled(!on);
        state.setText(on ? "\u25CF Connecté" : "\u25CF Non connecté");
        state.setForeground(on ? Theme.ONLINE : Theme.TEXT_MUTED);
    }

    /** Connexion RMI (bloquante) : annuaire, recherche du service, abonnement aux callbacks. */
    public void connect(String h, int p) throws Exception {
        AdminService svc = (AdminService) LocateRegistry.getRegistry(h, p).lookup(AdminService.NAME);
        Listener l = new Listener();
        svc.addListener(l);
        admin = svc;
        listener = l;
    }

    /** Interroge le serveur (bloquant) : comptes + statistiques. */
    public Snapshot fetch() throws RemoteException {
        return new Snapshot(admin.getUsers(), admin.getStats());
    }

    /** Affiche une photo de l'état du serveur (thread graphique). */
    public void apply(Snapshot s) {
        String selected = selectedUser();
        tableModel.setRowCount(0);
        for (AdminUserInfo u : s.users())
            tableModel.addRow(new Object[]{u.name(), u.online() ? "En ligne" : "Hors ligne", u.banned() ? "Banni" : "Actif"});
        for (int i = 0; i < tableModel.getRowCount(); i++)
            if (tableModel.getValueAt(i, 0).equals(selected)) table.setRowSelectionInterval(i, i);
        ServerStats st = s.stats();
        cards[0].setText(String.valueOf(st.connectedUsers));
        cards[1].setText(String.valueOf(st.registeredUsers));
        cards[2].setText(String.valueOf(st.totalMessages));
        cards[3].setText(String.valueOf(st.totalFiles));
        long up = st.uptimeSeconds;
        cards[4].setText(up >= 3600 ? up / 3600 + " h " + (up % 3600) / 60 + " min" : up >= 60 ? up / 60 + " min" : up + " s");
        topModel.clear();
        st.topSenders.forEach((name, n) -> topModel.addElement(name + "  \u2014  " + n + " message(s)"));
    }

    private String selectedUser() {
        int r = table.getSelectedRow();
        return r < 0 ? null : String.valueOf(tableModel.getValueAt(r, 0));
    }

    private void log(String text) {
        events.append("[" + LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss")) + "] " + text + "\n");
        events.setCaretPosition(events.getDocument().getLength());
    }

    private void connectAsync() {
        connectBtn.setEnabled(false);
        state.setText("Connexion...");
        new SwingWorker<Snapshot, Void>() {
            @Override protected Snapshot doInBackground() throws Exception {
                connect(host.getText().trim(), Integer.parseInt(port.getText().trim()));
                return fetch();
            }
            @Override protected void done() {
                connectBtn.setEnabled(true);
                try {
                    apply(get());
                    setConnected(true);
                    log("Connecté à l'administration");
                    autoRefresh.start();
                } catch (Exception e) {
                    admin = null;
                    setConnected(false);
                    state.setText("\u25CF Échec : " + (e.getCause() != null ? e.getCause().getMessage() : e.getMessage()));
                    state.setForeground(Theme.ERROR);
                }
            }
        }.execute();
    }

    public void disconnect() {
        autoRefresh.stop();
        try {
            if (admin != null && listener != null) admin.removeListener(listener);
            if (listener != null) UnicastRemoteObject.unexportObject(listener, true);
        } catch (RemoteException ignored) { }
        admin = null;
        listener = null;
        setConnected(false);
    }

    private void refreshAsync() {
        if (admin == null) return;
        new SwingWorker<Snapshot, Void>() {
            @Override protected Snapshot doInBackground() throws Exception { return fetch(); }
            @Override protected void done() {
                try { apply(get()); }
                catch (Exception e) { log("Serveur injoignable : " + e.getMessage()); disconnect(); }
            }
        }.execute();
    }

    private void act(String what) {
        String user = selectedUser();
        if (user == null) { log("Sélectionnez d'abord un compte dans la liste"); return; }
        new SwingWorker<Boolean, Void>() {
            @Override protected Boolean doInBackground() throws Exception {
                return switch (what) {
                    case "ban" -> admin.banUser(user);
                    case "unban" -> admin.unbanUser(user);
                    default -> admin.kickUser(user);
                };
            }
            @Override protected void done() {
                try {
                    boolean ok = get();
                    log(ok ? "Action « " + what + " » effectuée sur " + user : "Action « " + what + " » impossible sur " + user + " (absent ou hors ligne)");
                    refreshAsync();
                } catch (Exception e) { log("Erreur : " + e.getMessage()); }
            }
        }.execute();
    }

    private void sendAnnouncement() {
        String t = announce.getText().strip();
        if (t.isEmpty() || admin == null) return;
        new SwingWorker<Void, Void>() {
            @Override protected Void doInBackground() throws Exception { admin.broadcast(t); return null; }
            @Override protected void done() {
                try { get(); log("Annonce envoyée : " + t); announce.setText(""); }
                catch (Exception e) { log("Erreur : " + e.getMessage()); }
            }
        }.execute();
    }

    /** Ferme proprement la console (désabonnement RMI). */
    public void shutdown() { disconnect(); }
}
