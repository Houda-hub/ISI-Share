package isi.share.client;

import isi.share.model.Message;
import isi.share.ui.Theme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.net.InetSocketAddress;
import java.util.Optional;
import java.util.prefs.Preferences;
import java.util.regex.Pattern;

/** Contenu de la fenêtre de connexion / inscription (opérations réseau dans des SwingWorker). */
public class LoginPanel extends JPanel {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{3,20}");
    private static final int DEFAULT_UDP_PORT = 5001;

    private final Preferences prefs = Preferences.userNodeForPackage(LoginFrame.class);
    private final JTextField host = new JTextField(prefs.get("host", "localhost"));
    private final JTextField port = new JTextField(prefs.get("port", "5000"));
    private final JTextField user = new JTextField(prefs.get("user", ""));
    private final JPasswordField pass = new JPasswordField();
    private final JLabel status = new JLabel(" ");
    private final JLabel formTitle = new JLabel();
    private final JLabel formSubtitle = new JLabel();
    private final Theme.RoundButton mainBtn = new Theme.RoundButton("Se connecter", Theme.ACCENT, Theme.ACCENT_DARK, Color.WHITE);
    private final JButton switchBtn = Theme.linkButton("");
    private final JButton discoverBtn = Theme.linkButton("Chercher le serveur sur le réseau (UDP)");
    private boolean registerMode;

    public LoginPanel() {
        super(new GridLayout(1, 2));
        setPreferredSize(new Dimension(880, 580));
        add(brandPanel());
        add(formSide());
        applyMode();

        mainBtn.addActionListener(e -> submit());
        switchBtn.addActionListener(e -> { registerMode = !registerMode; applyMode(); });
        discoverBtn.addActionListener(e -> discover());
        pass.addActionListener(e -> submit());
        user.addActionListener(e -> pass.requestFocus());
    }

    private void retitle(String title) {
        if (SwingUtilities.getWindowAncestor(this) instanceof Frame f) f.setTitle(title);
    }

    private JPanel brandPanel() {
        JPanel p = new JPanel(new GridBagLayout()) {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setPaint(new GradientPaint(0, 0, new Color(88, 60, 210), getWidth(), getHeight(), new Color(20, 184, 166)));
                g2.fillRect(0, 0, getWidth(), getHeight());
                g2.setColor(new Color(255, 255, 255, 28));
                g2.fillOval(-80, getHeight() - 220, 300, 300);
                g2.fillOval(getWidth() - 140, -90, 260, 260);
                g2.dispose();
            }
        };
        JPanel inner = new JPanel();
        inner.setOpaque(false);
        inner.setLayout(new BoxLayout(inner, BoxLayout.Y_AXIS));
        JLabel title = label("ISI-Share", Theme.font(Font.BOLD, 42), Color.WHITE);
        JLabel slogan = label("<html>Messagerie et partage de fichiers<br>en temps réel.</html>", Theme.font(Font.PLAIN, 17), new Color(255, 255, 255, 225));
        JLabel feats = label("<html><br>\u2022 Salon public et messages privés<br>\u2022 Envoi de fichiers par glisser-déposer<br>"
                + "\u2022 Messages remis même hors ligne</html>", Theme.font(Font.PLAIN, 14), new Color(255, 255, 255, 200));
        inner.add(title);
        inner.add(Box.createRigidArea(new Dimension(0, 10)));
        inner.add(slogan);
        inner.add(feats);
        p.add(inner);
        return p;
    }

    private static JLabel label(String text, Font f, Color c) {
        JLabel l = new JLabel(text);
        l.setFont(f);
        l.setForeground(c);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        return l;
    }

    private JPanel formSide() {
        JPanel side = new JPanel(new GridBagLayout());
        side.setBackground(Theme.BG_MAIN);
        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setPreferredSize(new Dimension(340, 500));

        formTitle.setFont(Theme.font(Font.BOLD, 26));
        formTitle.setForeground(Theme.TEXT);
        formTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        formSubtitle.setFont(Theme.font(Font.PLAIN, 13));
        formSubtitle.setForeground(Theme.TEXT_MUTED);
        formSubtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        status.setFont(Theme.font(Font.PLAIN, 12));
        status.setAlignmentX(Component.LEFT_ALIGNMENT);
        for (JTextField f : new JTextField[]{host, port, user, pass}) Theme.styleField(f);

        form.add(formTitle);
        form.add(Box.createRigidArea(new Dimension(0, 4)));
        form.add(formSubtitle);
        form.add(Box.createRigidArea(new Dimension(0, 20)));

        JPanel serverRow = new JPanel(new BorderLayout(10, 0));
        serverRow.setOpaque(false);
        serverRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        serverRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        JPanel hostBox = fieldBox("Serveur", host);
        JPanel portBox = fieldBox("Port", port);
        portBox.setPreferredSize(new Dimension(90, 62));
        serverRow.add(hostBox, BorderLayout.CENTER);
        serverRow.add(portBox, BorderLayout.EAST);
        form.add(serverRow);
        form.add(Box.createRigidArea(new Dimension(0, 12)));
        form.add(fieldBox("Nom d'utilisateur", user));
        form.add(Box.createRigidArea(new Dimension(0, 12)));
        form.add(fieldBox("Mot de passe", pass));
        form.add(Box.createRigidArea(new Dimension(0, 8)));
        form.add(status);
        form.add(Box.createRigidArea(new Dimension(0, 8)));
        mainBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        mainBtn.setMaximumSize(new Dimension(Integer.MAX_VALUE, 44));
        form.add(mainBtn);
        form.add(Box.createRigidArea(new Dimension(0, 12)));
        switchBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        discoverBtn.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(switchBtn);
        form.add(discoverBtn);
        side.add(form);
        return side;
    }

    private JPanel fieldBox(String caption, JTextField field) {
        JPanel box = new JPanel(new BorderLayout(0, 5));
        box.setOpaque(false);
        box.setAlignmentX(Component.LEFT_ALIGNMENT);
        box.setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
        JLabel l = new JLabel(caption);
        l.setFont(Theme.font(Font.BOLD, 12));
        l.setForeground(Theme.TEXT_MUTED);
        field.setPreferredSize(new Dimension(100, 40));
        box.add(l, BorderLayout.NORTH);
        box.add(field, BorderLayout.CENTER);
        return box;
    }

    private void applyMode() {
        formTitle.setText(registerMode ? "Créer un compte" : "Bon retour !");
        formSubtitle.setText(registerMode ? "3 à 20 caractères (lettres, chiffres, _), mot de passe de 4 minimum"
                                          : "Connectez-vous pour rejoindre la conversation");
        mainBtn.setText(registerMode ? "S'inscrire" : "Se connecter");
        switchBtn.setText(registerMode ? "J'ai déjà un compte" : "Pas de compte ? Créer un compte");
        retitle(registerMode ? "ISI-Share - Inscription" : "ISI-Share - Connexion");
        say("", Theme.TEXT_MUTED);
    }

    private void say(String text, Color c) {
        status.setText(text.isEmpty() ? " " : text);
        status.setForeground(c);
    }

    private void setBusy(boolean busy, String text) {
        mainBtn.setEnabled(!busy); switchBtn.setEnabled(!busy); discoverBtn.setEnabled(!busy);
        say(text, Theme.TEXT_MUTED);
    }

    private void discover() {
        setBusy(true, "Recherche du serveur (UDP)...");
        new SwingWorker<Optional<InetSocketAddress>, Void>() {
            @Override protected Optional<InetSocketAddress> doInBackground() { return ServerDiscovery.find(DEFAULT_UDP_PORT, 2000); }
            @Override protected void done() {
                try {
                    Optional<InetSocketAddress> r = get();
                    if (r.isPresent()) {
                        host.setText(r.get().getAddress().getHostAddress());
                        port.setText(String.valueOf(r.get().getPort()));
                        setBusy(false, "");
                        say("Serveur trouvé : " + r.get().getAddress().getHostAddress(), Theme.SUCCESS);
                    } else {
                        setBusy(false, "");
                        say("Aucun serveur trouvé sur le réseau", Theme.ERROR);
                    }
                } catch (Exception e) { setBusy(false, ""); say("Erreur : " + e.getMessage(), Theme.ERROR); }
            }
        }.execute();
    }

    private void submit() {
        String u = user.getText().trim();
        String p = new String(pass.getPassword());
        if (!NAME.matcher(u).matches()) { say("Nom invalide : 3 à 20 caractères (lettres, chiffres, _)", Theme.ERROR); return; }
        if (p.length() < 4) { say("Mot de passe trop court (4 caractères minimum)", Theme.ERROR); return; }
        final boolean register = registerMode;
        final int tcpPort;
        try { tcpPort = Integer.parseInt(port.getText().trim()); }
        catch (NumberFormatException e) { say("Port invalide", Theme.ERROR); return; }

        setBusy(true, register ? "Création du compte..." : "Connexion...");
        new SwingWorker<Object[], Void>() {
            @Override protected Object[] doInBackground() throws Exception {
                ClientConnection conn = new ClientConnection(host.getText().trim(), tcpPort);
                Message reply = register ? conn.register(u, p) : conn.login(u, p);
                return new Object[]{conn, reply};
            }
            @Override protected void done() {
                try {
                    Object[] r = get();
                    ClientConnection conn = (ClientConnection) r[0];
                    Message reply = (Message) r[1];
                    boolean ok = reply.getType() == Message.Type.OK;
                    if (ok && !register) {
                        prefs.put("host", host.getText().trim());
                        prefs.put("port", port.getText().trim());
                        prefs.put("user", u);
                        new ChatFrame(conn, u).setVisible(true);
                        Window w = SwingUtilities.getWindowAncestor(LoginPanel.this);
                        if (w != null) w.dispose();
                        return;
                    }
                    conn.close();
                    setBusy(false, "");
                    if (ok) {                                   // inscription réussie : retour à l'écran de connexion
                        registerMode = false;
                        applyMode();
                        pass.requestFocus();
                        say("Compte créé ! Connectez-vous avec votre mot de passe.", Theme.SUCCESS);
                    } else {
                        say(reply.getContent(), Theme.ERROR);
                    }
                } catch (Exception e) {
                    Throwable t = e.getCause() != null ? e.getCause() : e;
                    setBusy(false, "");
                    say("Échec : " + t.getMessage(), Theme.ERROR);
                }
            }
        }.execute();
    }
}
