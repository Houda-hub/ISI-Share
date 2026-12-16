package isi.share.client;

import isi.share.model.FileInfo;
import isi.share.model.Message;
import isi.share.model.UserEntry;
import isi.share.ui.Theme;
import isi.share.util.HistoryIO;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.border.MatteBorder;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.io.File;
import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Contenu de la fenêtre principale : salon public, messages privés, fichiers partagés, historique.
 * Tous les événements réseau arrivent depuis les threads de lecture et sont repassés au thread graphique.
 */
public class ChatPanel extends JPanel implements ClientConnection.Listener {
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern OFFLINE_NOTICE = Pattern.compile("^(\\w+) est hors ligne : .*");
    private static final String PUBLIC = "";           // clé du salon public dans la table des non lus
    private static final int MAX_TEXT = 2000;

    private final ClientConnection conn;
    private final String me;

    // données
    private final List<Message> log = new ArrayList<>();
    private final Map<String, Integer> unread = new HashMap<>();
    private List<UserEntry> allUsers = new ArrayList<>();
    private String target = null;                      // null = salon public, sinon nom du destinataire privé
    private String searchQuery = "";
    private boolean suppressSearch, updatingUsers;
    private long lastTypingSent;
    private LocalDate lastDay;
    private Downloader downloader;

    // composants
    private final DefaultListModel<UserEntry> usersModel = new DefaultListModel<>();
    private final JList<UserEntry> users = new JList<>(usersModel);
    private final DefaultListModel<FileInfo> filesModel = new DefaultListModel<>();
    private final JList<FileInfo> files = new JList<>(filesModel);
    private final JProgressBar progress = new JProgressBar(0, 100);
    private final JLabel status = new JLabel("Prêt");
    private final JPanel messagesPanel = new JPanel();
    private JScrollPane messagesScroll;
    private final JLabel titleLabel = new JLabel();
    private final JLabel subtitleLabel = new JLabel();
    private final JTextField input = new JTextField();
    private final JTextField searchField = new JTextField();
    private final JLabel searchCount = new JLabel(" ");
    private JPanel searchPanel;
    private JButton sendBtn, emojiBtn, searchBtn, statsBtn, exportBtn, historyBtn;
    private javax.swing.Timer typingTimer;

    public ChatPanel(ClientConnection conn, String me) {
        super(new BorderLayout());
        this.conn = conn;
        this.me = me;
        setBackground(Theme.BG_MAIN);
        setPreferredSize(new Dimension(1120, 740));
        setMinimumSize(new Dimension(880, 560));
        add(buildSidebar(), BorderLayout.WEST);
        add(buildCenter(), BorderLayout.CENTER);
        enableFileDrop();
        updateHeader();
        conn.startListening(this);
        trySend(new Message(Message.Type.FILE_LIST_REQUEST));
    }

    /** Ferme la connexion et quitte l'application. */
    public void quit() {
        conn.close();
        System.exit(0);
    }

    private boolean windowActive() {
        Window w = SwingUtilities.getWindowAncestor(this);
        return w != null && w.isActive();
    }

    // =====================================================================================
    //  Construction de l'interface
    // =====================================================================================

    private JPanel buildSidebar() {
        JPanel side = new JPanel(new BorderLayout());
        side.setBackground(Theme.BG_SIDEBAR);
        side.setBorder(new MatteBorder(0, 0, 0, 1, Theme.BORDER));
        side.setPreferredSize(new Dimension(310, 0));

        JLabel brand = new JLabel("ISI-Share");
        brand.setFont(Theme.font(Font.BOLD, 22));
        brand.setForeground(Theme.ACCENT_ALT);
        brand.setBorder(new EmptyBorder(20, 20, 12, 20));
        side.add(brand, BorderLayout.NORTH);

        // utilisateurs
        users.setCellRenderer(new UserRenderer());
        users.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        users.setBackground(Theme.BG_SIDEBAR);
        users.setBorder(new EmptyBorder(0, 8, 0, 8));
        users.addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting() && !updatingUsers && users.getSelectedValue() != null) {
                String name = users.getSelectedValue().name();
                setTarget(name.isEmpty() ? null : name);
            }
        });
        JScrollPane usersScroll = new JScrollPane(users);
        Theme.slimScroll(usersScroll);
        usersScroll.getViewport().setBackground(Theme.BG_SIDEBAR);

        // fichiers
        files.setCellRenderer(new FileRenderer());
        files.setBackground(Theme.BG_SIDEBAR);
        files.setBorder(new EmptyBorder(0, 8, 0, 8));
        files.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 2 && files.getSelectedValue() != null) download();
            }
        });
        JScrollPane filesScroll = new JScrollPane(files);
        Theme.slimScroll(filesScroll);
        filesScroll.getViewport().setBackground(Theme.BG_SIDEBAR);

        JButton uploadBtn = smallButton("Envoyer un fichier");
        JButton downloadBtn = smallButton("Télécharger");
        uploadBtn.addActionListener(e -> chooseAndUpload());
        downloadBtn.addActionListener(e -> download());
        JPanel fileButtons = new JPanel(new GridLayout(1, 2, 8, 0));
        fileButtons.setOpaque(false);
        fileButtons.setBorder(new EmptyBorder(8, 14, 8, 14));
        fileButtons.add(uploadBtn);
        fileButtons.add(downloadBtn);

        progress.setStringPainted(true);
        progress.setForeground(Theme.ACCENT);
        progress.setBackground(Theme.BG_INPUT);
        progress.setBorderPainted(false);
        progress.setPreferredSize(new Dimension(100, 18));
        progress.setVisible(false);
        JPanel progressBox = new JPanel(new BorderLayout());
        progressBox.setOpaque(false);
        progressBox.setBorder(new EmptyBorder(0, 14, 10, 14));
        progressBox.add(progress, BorderLayout.CENTER);

        JPanel filesPanel = new JPanel(new BorderLayout());
        filesPanel.setOpaque(false);
        filesPanel.add(sectionTitle("Fichiers partagés"), BorderLayout.NORTH);
        filesPanel.add(filesScroll, BorderLayout.CENTER);
        JPanel filesBottom = new JPanel(new BorderLayout());
        filesBottom.setOpaque(false);
        filesBottom.add(fileButtons, BorderLayout.NORTH);
        filesBottom.add(progressBox, BorderLayout.SOUTH);
        filesPanel.add(filesBottom, BorderLayout.SOUTH);

        JPanel usersPanel = new JPanel(new BorderLayout());
        usersPanel.setOpaque(false);
        usersPanel.add(sectionTitle("Conversations"), BorderLayout.NORTH);
        usersPanel.add(usersScroll, BorderLayout.CENTER);

        JPanel middle = new JPanel(new GridLayout(2, 1));
        middle.setOpaque(false);
        middle.add(usersPanel);
        middle.add(filesPanel);
        side.add(middle, BorderLayout.CENTER);
        side.add(profileBar(), BorderLayout.SOUTH);
        return side;
    }

    private JPanel profileBar() {
        JPanel bar = new JPanel(new BorderLayout(12, 0));
        bar.setBackground(Theme.BG_DEEP);
        bar.setBorder(new EmptyBorder(12, 16, 12, 16));
        JLabel name = new JLabel(me);
        name.setFont(Theme.font(Font.BOLD, 14));
        name.setForeground(Theme.TEXT);
        JLabel st = new JLabel("En ligne");
        st.setFont(Theme.font(Font.PLAIN, 12));
        st.setForeground(Theme.ONLINE);
        JPanel names = new JPanel();
        names.setOpaque(false);
        names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
        names.add(name);
        names.add(st);
        JButton quit = Theme.linkButton("Quitter");
        quit.setForeground(Theme.BADGE);
        quit.setFont(Theme.font(Font.BOLD, 13));
        quit.addActionListener(e -> quit());
        bar.add(new Theme.Avatar(me, 38, true), BorderLayout.WEST);
        bar.add(names, BorderLayout.CENTER);
        bar.add(quit, BorderLayout.EAST);
        return bar;
    }

    private JLabel sectionTitle(String t) {
        JLabel l = new JLabel(t.toUpperCase());
        l.setFont(Theme.font(Font.BOLD, 11));
        l.setForeground(Theme.TEXT_MUTED);
        l.setBorder(new EmptyBorder(10, 20, 6, 20));
        return l;
    }

    private JButton smallButton(String text) {
        Theme.RoundButton b = new Theme.RoundButton(text, Theme.BG_CARD, Theme.BG_INPUT, Theme.TEXT);
        b.setFont(Theme.font(Font.PLAIN, 12));
        b.setBorder(new EmptyBorder(7, 8, 7, 8));
        return b;
    }

    private JPanel buildCenter() {
        JPanel center = new JPanel(new BorderLayout());
        center.setBackground(Theme.BG_MAIN);

        // en-tête : titre + outils + recherche
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(Theme.BG_MAIN);
        header.setBorder(new MatteBorder(0, 0, 1, 0, Theme.BORDER));
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.setBorder(new EmptyBorder(14, 24, 14, 16));

        titleLabel.setFont(Theme.font(Font.BOLD, 18));
        titleLabel.setForeground(Theme.TEXT);
        subtitleLabel.setFont(Theme.font(Font.PLAIN, 12));
        subtitleLabel.setForeground(Theme.TEXT_MUTED);
        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));
        titles.add(titleLabel);
        titles.add(Box.createRigidArea(new Dimension(0, 2)));
        titles.add(subtitleLabel);

        searchBtn = toolButton("Rechercher");
        statsBtn = toolButton("Statistiques");
        exportBtn = toolButton("Exporter");
        historyBtn = toolButton("Historique \u25BE");
        searchBtn.addActionListener(e -> toggleSearch());
        statsBtn.addActionListener(e -> ChatTools.showStats(this, titleLabel.getText(), ChatTools.toEntries(viewMessages(), me)));
        exportBtn.addActionListener(e -> ChatTools.exportDialog(this, titleLabel.getText().replace("# ", ""), me,
                ChatTools.toEntries(viewMessages(), me)));
        JPopupMenu historyMenu = new JPopupMenu();
        JMenuItem search = new JMenuItem("Chercher dans l'historique du serveur...");
        JMenuItem open = new JMenuItem("Ouvrir une sauvegarde (.ser)...");
        search.addActionListener(e -> requestHistory());
        open.addActionListener(e -> openSavedHistory());
        historyMenu.add(search);
        historyMenu.add(open);
        historyBtn.addActionListener(e -> historyMenu.show(historyBtn, 0, historyBtn.getHeight()));
        JPanel tools = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        tools.setOpaque(false);
        tools.add(searchBtn); tools.add(statsBtn); tools.add(exportBtn); tools.add(historyBtn);
        top.add(titles, BorderLayout.CENTER);
        top.add(tools, BorderLayout.EAST);

        searchPanel = new JPanel(new BorderLayout(12, 0));
        searchPanel.setOpaque(false);
        searchPanel.setBorder(new EmptyBorder(0, 24, 12, 24));
        Theme.styleField(searchField);
        searchCount.setFont(Theme.font(Font.PLAIN, 12));
        searchCount.setForeground(Theme.TEXT_MUTED);
        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { applySearch(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { applySearch(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { applySearch(); }
        });
        searchPanel.add(searchField, BorderLayout.CENTER);
        searchPanel.add(searchCount, BorderLayout.EAST);
        searchPanel.setVisible(false);
        header.add(top, BorderLayout.NORTH);
        header.add(searchPanel, BorderLayout.SOUTH);

        // messages
        messagesPanel.setLayout(new BoxLayout(messagesPanel, BoxLayout.Y_AXIS));
        messagesPanel.setBackground(Theme.BG_MAIN);
        messagesPanel.setBorder(new EmptyBorder(16, 24, 16, 24));
        class ScrollHost extends JPanel implements Scrollable {
            ScrollHost() { super(new BorderLayout()); setBackground(Theme.BG_MAIN); }
            public Dimension getPreferredScrollableViewportSize() { return getPreferredSize(); }
            public int getScrollableUnitIncrement(Rectangle r, int o, int d) { return 16; }
            public int getScrollableBlockIncrement(Rectangle r, int o, int d) { return 120; }
            public boolean getScrollableTracksViewportWidth() { return true; }
            public boolean getScrollableTracksViewportHeight() { return false; }
        }
        ScrollHost host = new ScrollHost();
        host.add(messagesPanel, BorderLayout.NORTH);
        messagesScroll = new JScrollPane(host);
        Theme.slimScroll(messagesScroll);
        messagesScroll.getViewport().setBackground(Theme.BG_MAIN);
        messagesScroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);

        // saisie
        Theme.RoundPanel pill = new Theme.RoundPanel(new BorderLayout(8, 0), 28, Theme.BG_INPUT, Theme.BORDER);
        pill.setBorder(new EmptyBorder(6, 12, 6, 6));
        input.setFont(Theme.font(Font.PLAIN, 14));
        input.setForeground(Theme.TEXT);
        input.setCaretColor(Theme.ACCENT_ALT);
        input.setOpaque(false);
        input.setBorder(new EmptyBorder(6, 0, 6, 0));
        input.addActionListener(e -> sendText());
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { notifyTyping(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
        emojiBtn = new JButton("\uD83D\uDE00");
        emojiBtn.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 20));
        emojiBtn.setForeground(Theme.TEXT_MUTED);
        emojiBtn.setContentAreaFilled(false);
        emojiBtn.setBorderPainted(false);
        emojiBtn.setFocusPainted(false);
        emojiBtn.setCursor(new Cursor(Cursor.HAND_CURSOR));
        JPopupMenu emojiPopup = ChatTools.emojiPopup(emoji -> { input.replaceSelection(emoji); input.requestFocus(); });
        emojiBtn.addActionListener(e -> emojiPopup.show(emojiBtn, 0, -emojiPopup.getPreferredSize().height - 4));
        Theme.RoundButton send = new Theme.RoundButton("Envoyer", Theme.ACCENT, Theme.ACCENT_DARK, Color.WHITE);
        send.setPreferredSize(new Dimension(110, 40));
        send.addActionListener(e -> sendText());
        sendBtn = send;
        pill.add(emojiBtn, BorderLayout.WEST);
        pill.add(input, BorderLayout.CENTER);
        pill.add(sendBtn, BorderLayout.EAST);

        status.setFont(Theme.font(Font.PLAIN, 12));
        status.setForeground(Theme.TEXT_MUTED);
        status.setBorder(new EmptyBorder(6, 6, 0, 0));
        JPanel bottom = new JPanel(new BorderLayout());
        bottom.setBackground(Theme.BG_MAIN);
        bottom.setBorder(new EmptyBorder(8, 20, 14, 20));
        bottom.add(pill, BorderLayout.CENTER);
        bottom.add(status, BorderLayout.SOUTH);

        center.add(header, BorderLayout.NORTH);
        center.add(messagesScroll, BorderLayout.CENTER);
        center.add(bottom, BorderLayout.SOUTH);
        return center;
    }

    private JButton toolButton(String text) {
        Theme.RoundButton b = new Theme.RoundButton(text, Theme.BG_CARD, Theme.BG_INPUT, Theme.TEXT);
        b.setFont(Theme.font(Font.PLAIN, 12));
        b.setBorder(new EmptyBorder(7, 12, 7, 12));
        return b;
    }

    /** Glisser-déposer d'un fichier sur la fenêtre = envoi au serveur. */
    private void enableFileDrop() {
        setTransferHandler(new TransferHandler() {
            @Override public boolean canImport(TransferSupport s) { return s.isDataFlavorSupported(DataFlavor.javaFileListFlavor); }
            @Override @SuppressWarnings("unchecked") public boolean importData(TransferSupport s) {
                try {
                    List<File> dropped = (List<File>) s.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                    for (File f : dropped) if (f.isFile()) upload(f);
                    return true;
                } catch (Exception e) { status("Dépôt impossible : " + e.getMessage(), true); return false; }
            }
        });
    }

    // =====================================================================================
    //  Conversation courante (salon public ou message privé)
    // =====================================================================================

    private void setTarget(String name) {
        target = name;
        unread.remove(name == null ? PUBLIC : name);
        resetSearch();
        updateHeader();
        render();
        users.repaint();
        input.requestFocus();
    }

    private void updateHeader() {
        titleLabel.setText(target == null ? "# Salon public" : target);
        subtitleLabel.setForeground(Theme.TEXT_MUTED);
        if (target == null) {
            long on = allUsers.stream().filter(UserEntry::online).count();
            subtitleLabel.setText(on + " utilisateur(s) en ligne");
        } else {
            boolean online = allUsers.stream().anyMatch(u -> u.name().equals(target) && u.online());
            subtitleLabel.setText(online ? "En ligne - message privé" : "Hors ligne - il recevra vos messages à sa prochaine connexion");
        }
    }

    /** Le message appartient-il à la conversation affichée ? */
    private boolean inView(Message m) {
        return switch (m.getType()) {
            case CHAT, FILE_NOTICE -> target == null;
            case PRIVATE -> target != null
                    && ((me.equals(m.getSender()) && target.equals(m.getRecipient()))
                     || (target.equals(m.getSender()) && me.equals(m.getRecipient())));
            case SYSTEM -> m.getRecipient() == null ? target == null : m.getRecipient().equals(target);
            default -> false;
        };
    }

    private List<Message> viewMessages() {
        return log.stream().filter(this::inView).toList();
    }

    private boolean matchesSearch(Message m) {
        return searchQuery.isEmpty() || m.getContent().toLowerCase().contains(searchQuery);
    }

    private void render() {
        messagesPanel.removeAll();
        lastDay = null;
        long total = 0, shown = 0;
        for (Message m : log) {
            if (!inView(m)) continue;
            total++;
            if (!matchesSearch(m)) continue;
            shown++;
            addMessageView(m);
        }
        if (shown == 0) addPill(searchQuery.isEmpty() ? "Aucun message pour l'instant. Dites bonjour !" : "Aucun résultat", false);
        searchCount.setText(searchQuery.isEmpty() ? " " : shown + " résultat(s) sur " + total);
        messagesPanel.revalidate();
        messagesPanel.repaint();
        scrollToBottom();
    }

    private void appendIfVisible(Message m) {
        if (!inView(m) || !matchesSearch(m)) return;
        addMessageView(m);
        messagesPanel.revalidate();
        messagesPanel.repaint();
        scrollToBottom();
    }

    private void scrollToBottom() {
        SwingUtilities.invokeLater(() -> {
            JScrollBar bar = messagesScroll.getVerticalScrollBar();
            bar.setValue(bar.getMaximum());
        });
    }

    // ---- recherche locale ---------------------------------------------------------------

    private void toggleSearch() {
        boolean show = !searchPanel.isVisible();
        searchPanel.setVisible(show);
        if (show) searchField.requestFocus();
        else { resetSearch(); render(); }
        searchPanel.getParent().revalidate();
    }

    private void resetSearch() {
        suppressSearch = true;
        searchField.setText("");
        suppressSearch = false;
        searchQuery = "";
    }

    private void applySearch() {
        if (suppressSearch) return;
        searchQuery = searchField.getText().trim().toLowerCase();
        render();
    }

    // ---- affichage des bulles -----------------------------------------------------------

    private void addMessageView(Message m) {
        ensureDaySeparator(m.getTimestamp().toLocalDate());
        switch (m.getType()) {
            case SYSTEM -> addPill(m.getContent(), false);
            default -> addBubble(m);
        }
    }

    private void ensureDaySeparator(LocalDate d) {
        if (d.equals(lastDay)) return;
        lastDay = d;
        LocalDate today = LocalDate.now();
        String label = d.equals(today) ? "Aujourd'hui" : d.equals(today.minusDays(1)) ? "Hier"
                : d.format(DateTimeFormatter.ofPattern("EEEE d MMMM yyyy", Locale.FRENCH));
        addPill(label, false);
    }

    private void addPill(String text, boolean error) {
        JLabel label = new JLabel(text);
        label.setFont(Theme.font(Font.PLAIN, 12));
        label.setForeground(error ? Color.WHITE : Theme.TEXT_MUTED);
        Theme.RoundPanel pill = new Theme.RoundPanel(new BorderLayout(), 20, error ? Theme.ERROR.darker() : Theme.BG_CARD, null);
        pill.setBorder(new EmptyBorder(4, 14, 4, 14));
        pill.add(label, BorderLayout.CENTER);
        JPanel row = new JPanel(new FlowLayout(FlowLayout.CENTER, 0, 0));
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(6, 0, 6, 0));
        row.add(pill);
        addRow(row);
    }

    private void addBubble(Message m) {
        boolean mine = me.equals(m.getSender());
        boolean file = m.getType() == Message.Type.FILE_NOTICE;
        String text = file ? "\uD83D\uDCCE " + m.getContent() : m.getContent();
        Font body = Theme.font(Font.PLAIN, 14);

        int maxWidth = messagesScroll.getWidth() > 0 ? Math.max(240, (int) (messagesScroll.getWidth() * 0.62)) : 420;
        FontMetrics fm = new JLabel().getFontMetrics(body);
        int longest = 0;
        for (String line : text.split("\n", -1)) longest = Math.max(longest, fm.stringWidth(line));
        int textWidth = Math.min(maxWidth, Math.max(40, longest + 6));

        Theme.Bubble bubble = new Theme.Bubble(mine ? Theme.BUBBLE_ME : Theme.BUBBLE_OTHER, mine);
        if (!mine && (target == null || file)) {
            JLabel name = new JLabel(m.getSender());
            name.setFont(Theme.font(Font.BOLD, 12));
            name.setForeground(Theme.avatarColor(m.getSender()));
            name.setAlignmentX(Component.LEFT_ALIGNMENT);
            bubble.add(name);
            bubble.add(Box.createRigidArea(new Dimension(0, 3)));
        } else if (mine && file) {
            JLabel name = new JLabel("Vous");
            name.setFont(Theme.font(Font.BOLD, 12));
            name.setForeground(new Color(255, 255, 255, 200));
            name.setAlignmentX(Component.LEFT_ALIGNMENT);
            bubble.add(name);
            bubble.add(Box.createRigidArea(new Dimension(0, 3)));
        }
        JLabel content = new JLabel("<html><body style='width:" + textWidth + "px'>" + highlight(text, searchQuery) + "</body></html>");
        content.setFont(new Font("Segoe UI", Font.PLAIN, 14));
        content.setForeground(mine ? Color.WHITE : Theme.TEXT);
        content.setAlignmentX(Component.LEFT_ALIGNMENT);
        bubble.add(content);
        JLabel time = new JLabel(m.getTimestamp().format(HOUR));
        time.setFont(Theme.font(Font.PLAIN, 10));
        time.setForeground(mine ? new Color(255, 255, 255, 170) : Theme.TEXT_MUTED);
        JPanel timeRow = new JPanel(new BorderLayout());          // l'heure à droite, sans fausser l'alignement du BoxLayout
        timeRow.setOpaque(false);
        timeRow.add(time, BorderLayout.EAST);
        timeRow.setAlignmentX(Component.LEFT_ALIGNMENT);
        timeRow.setMaximumSize(new Dimension(Integer.MAX_VALUE, timeRow.getPreferredSize().height));
        bubble.add(Box.createRigidArea(new Dimension(0, 3)));
        bubble.add(timeRow);

        JPanel row = new JPanel(new BorderLayout());
        row.setOpaque(false);
        row.setBorder(new EmptyBorder(4, 0, 4, 0));
        row.add(bubble, mine ? BorderLayout.EAST : BorderLayout.WEST);
        addRow(row);
    }

    private void addRow(JPanel row) {
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        messagesPanel.add(row);
    }

    private static String escapeHtml(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\n", "<br>");
    }

    private static String highlight(String text, String query) {
        if (query == null || query.isEmpty()) return escapeHtml(text);
        String lower = text.toLowerCase();
        StringBuilder sb = new StringBuilder();
        int from = 0, idx;
        while ((idx = lower.indexOf(query, from)) >= 0) {
            sb.append(escapeHtml(text.substring(from, idx)))
              .append("<span style='background-color:#FACC15;color:#111111'>")
              .append(escapeHtml(text.substring(idx, idx + query.length()))).append("</span>");
            from = idx + query.length();
        }
        return sb.append(escapeHtml(text.substring(from))).toString();
    }

    // =====================================================================================
    //  Actions de l'utilisateur
    // =====================================================================================

    private void status(String text, boolean error) {
        status.setText(text);
        status.setForeground(error ? Theme.ERROR : Theme.TEXT_MUTED);
    }

    private void trySend(Message m) {
        try { conn.send(m); }
        catch (IOException e) { status("Erreur d'envoi : " + e.getMessage(), true); }
    }

    private void sendText() {
        String t = input.getText().strip();
        if (t.isEmpty()) return;
        if (t.length() > MAX_TEXT) { status("Message trop long (" + MAX_TEXT + " caractères maximum)", true); return; }
        if (t.startsWith("/w ")) {                                       // raccourci : /w nom message
            String[] p = t.substring(3).split("\\s+", 2);
            if (p.length < 2) { status("Usage : /w nom message", true); return; }
            trySend(Message.of(Message.Type.PRIVATE, me, p[0], p[1]));
        } else if (target != null) {
            trySend(Message.of(Message.Type.PRIVATE, me, target, t));
        } else {
            trySend(Message.of(Message.Type.CHAT, me, null, t));
        }
        input.setText("");
    }

    /** Envoie « je suis en train d'écrire » au plus une fois toutes les 2 secondes. */
    private void notifyTyping() {
        long now = System.currentTimeMillis();
        if (now - lastTypingSent > 2000) {
            lastTypingSent = now;
            trySend(Message.of(Message.Type.TYPING, me, target, ""));
        }
    }

    private void showTyping(Message m) {
        boolean relevant = m.getRecipient() == null ? target == null : (me.equals(m.getRecipient()) && m.getSender().equals(target));
        if (!relevant) return;
        subtitleLabel.setText(m.getSender() + " est en train d'écrire...");
        subtitleLabel.setForeground(Theme.ACCENT_ALT);
        if (typingTimer == null) {
            typingTimer = new javax.swing.Timer(3000, e -> updateHeader());
            typingTimer.setRepeats(false);
        }
        typingTimer.restart();
    }

    /** Affiche la progression d'un transfert, puis masque la barre peu après la fin. */
    private void showProgress(int percent) {
        progress.setVisible(true);
        progress.setValue(percent);
        if (percent >= 100) {
            javax.swing.Timer hide = new javax.swing.Timer(1500, e -> progress.setVisible(false));
            hide.setRepeats(false);
            hide.start();
        }
    }

    private void chooseAndUpload() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) upload(fc.getSelectedFile());
    }

    private void upload(File f) {
        status("Envoi de " + f.getName() + "...", false);
        new SwingWorker<Void, Integer>() {
            @Override protected Void doInBackground() throws Exception {
                FileTransfer.upload(conn, f, this::publish);
                return null;
            }
            @Override protected void process(List<Integer> chunks) { showProgress(chunks.get(chunks.size() - 1)); }
            @Override protected void done() {
                try { get(); status("Fichier envoyé : " + f.getName(), false); }
                catch (Exception e) { status("Échec de l'envoi : " + e.getMessage(), true); }
            }
        }.execute();
    }

    private void download() {
        FileInfo fi = files.getSelectedValue();
        if (fi == null) { status("Sélectionnez un fichier dans la liste", true); return; }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(fi.getName()));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            downloader = new Downloader(fc.getSelectedFile(), this::showProgress,
                    () -> status("Téléchargement terminé : " + fi.getName(), false));
            status("Téléchargement de " + fi.getName() + "...", false);
            trySend(Message.of(Message.Type.FILE_DOWNLOAD, me, null, fi.getName()));
        } catch (IOException e) { status("Écriture impossible : " + e.getMessage(), true); }
    }

    // ---- historique serveur / sauvegardes -----------------------------------------------

    private void requestHistory() {
        JTextField kw = new JTextField(14), author = new JTextField(14);
        JPanel p = new JPanel(new GridLayout(2, 2, 8, 8));
        p.add(new JLabel("Mot-clé :")); p.add(kw);
        p.add(new JLabel("Auteur :")); p.add(author);
        if (JOptionPane.showConfirmDialog(this, p, "Historique du serveur", JOptionPane.OK_CANCEL_OPTION) != JOptionPane.OK_OPTION) return;
        trySend(Message.of(Message.Type.HISTORY_REQUEST, me, author.getText().trim(), kw.getText().trim()));
    }

    private void openSavedHistory() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try { showHistory(HistoryIO.load(fc.getSelectedFile()), "Sauvegarde : " + fc.getSelectedFile().getName()); }
        catch (Exception e) { status("Fichier illisible : " + e.getMessage(), true); }
    }

    private void showHistory(List<Message> list, String title) {
        StringBuilder sb = new StringBuilder();
        for (Message m : list) sb.append(formatLine(m)).append('\n');
        JTextArea area = new JTextArea(sb.toString(), 18, 64);
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBackground(Theme.BG_MAIN);
        area.setForeground(Theme.TEXT);
        area.setFont(Theme.font(Font.PLAIN, 13));
        area.setBorder(new EmptyBorder(10, 12, 10, 12));
        JButton csv = smallButton("Exporter CSV...");
        JButton ser = smallButton("Sauvegarder (.ser)...");
        csv.addActionListener(e -> saveHistory(list, true));
        ser.addActionListener(e -> saveHistory(list, false));
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.CENTER, 10, 8));
        bar.setBackground(Theme.BG_SIDEBAR);
        bar.add(csv); bar.add(ser);
        JDialog d = new JDialog(SwingUtilities.getWindowAncestor(this), title + " (" + list.size() + " messages)", Dialog.ModalityType.MODELESS);
        JScrollPane sp = new JScrollPane(area);
        Theme.slimScroll(sp);
        d.add(sp, BorderLayout.CENTER);
        d.add(bar, BorderLayout.SOUTH);
        d.pack();
        d.setLocationRelativeTo(this);
        d.setVisible(true);
    }

    private void saveHistory(List<Message> list, boolean asCsv) {
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(asCsv ? "historique.csv" : "historique.ser"));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        try {
            if (asCsv) HistoryIO.exportCsv(list, fc.getSelectedFile()); else HistoryIO.save(list, fc.getSelectedFile());
            status("Historique enregistré : " + fc.getSelectedFile().getName(), false);
        } catch (IOException e) { status("Échec : " + e.getMessage(), true); }
    }

    private String formatLine(Message m) {
        String h = "[" + m.getTimestamp().format(DateTimeFormatter.ofPattern("dd/MM HH:mm")) + "] ";
        return switch (m.getType()) {
            case PRIVATE -> h + "(privé) " + m.getSender() + " -> " + m.getRecipient() + " : " + m.getContent();
            case FILE_NOTICE -> h + m.getSender() + " " + m.getContent();
            case SYSTEM -> h + "* " + m.getContent();
            default -> h + m.getSender() + " : " + m.getContent();
        };
    }

    // =====================================================================================
    //  Réception (threads réseau -> thread graphique)
    // =====================================================================================

    @Override public void onMessage(Message m) { SwingUtilities.invokeLater(() -> handle(m)); }

    @SuppressWarnings("unchecked")
    private void handle(Message m) {
        switch (m.getType()) {
            case CHAT, FILE_NOTICE -> {
                log.add(m);
                incoming(m, PUBLIC);
                if (m.getType() == Message.Type.FILE_NOTICE) trySend(new Message(Message.Type.FILE_LIST_REQUEST));
            }
            case PRIVATE -> {
                log.add(m);
                incoming(m, me.equals(m.getSender()) ? m.getRecipient() : m.getSender());
            }
            case SYSTEM -> {
                Matcher mt = OFFLINE_NOTICE.matcher(m.getContent());
                if (mt.matches()) m.recipient(mt.group(1));             // l'avis « hors ligne » appartient à la conversation privée
                log.add(m);
                incoming(m, m.getRecipient() == null ? PUBLIC : m.getRecipient());
            }
            case BACKLOG -> {
                log.addAll((List<Message>) m.getPayload());
                log.sort(Comparator.comparing(Message::getTimestamp));
                render();
            }
            case USER_LIST -> updateUsers((List<UserEntry>) m.getPayload());
            case TYPING -> showTyping(m);
            case FILE_LIST -> {
                filesModel.clear();
                ((List<FileInfo>) m.getPayload()).forEach(filesModel::addElement);
            }
            case HISTORY_RESPONSE -> showHistory((List<Message>) m.getPayload(), "Historique du serveur");
            case FILE_CHUNK -> {
                if (downloader != null) {
                    try { downloader.accept(m); if (m.isLast()) downloader = null; }
                    catch (IOException e) { status("Erreur de téléchargement : " + e.getMessage(), true); downloader = null; }
                }
            }
            case ERROR -> { status(m.getContent(), true); addPill(m.getContent(), true); messagesPanel.revalidate(); scrollToBottom(); }
            default -> { }
        }
    }

    /** Nouveau message rangé dans la conversation {@code key} : affichage, compteur de non lus, signal sonore. */
    private void incoming(Message m, String key) {
        boolean active = key.equals(target == null ? PUBLIC : target);
        boolean fromMe = me.equals(m.getSender());
        if (active) {
            appendIfVisible(m);
            if (m.getRecipient() == null || fromMe) { /* rien à effacer */ }
            if (target != null || m.getType() == Message.Type.CHAT) updateHeader();
        }
        if (m.getType() == Message.Type.SYSTEM || fromMe) return;
        if (!active) { unread.merge(key, 1, Integer::sum); users.repaint(); }
        if (!active || !windowActive()) Toolkit.getDefaultToolkit().beep();
    }

    private void updateUsers(List<UserEntry> list) {
        allUsers = list;
        updatingUsers = true;
        try {
            usersModel.clear();
            usersModel.addElement(new UserEntry(PUBLIC, true));          // entrée « Salon public »
            list.stream().filter(u -> !u.name().equals(me)).forEach(usersModel::addElement);
            int sel = 0;
            for (int i = 0; i < usersModel.size(); i++) if (usersModel.get(i).name().equals(target == null ? PUBLIC : target)) sel = i;
            users.setSelectedIndex(sel);
        } finally { updatingUsers = false; }
        updateHeader();
    }

    @Override public void onPresence(String user, String st) {
        SwingUtilities.invokeLater(() -> status(user + (st.equals("ONLINE") ? " vient de se connecter" : " s'est déconnecté") + " (UDP)", false));
    }

    @Override public void onDisconnected() {
        SwingUtilities.invokeLater(() -> {
            addPill("Connexion au serveur perdue", true);
            messagesPanel.revalidate();
            input.setEnabled(false);
            sendBtn.setEnabled(false);
            status("Déconnecté du serveur", true);
        });
    }

    // =====================================================================================
    //  Rendus de listes
    // =====================================================================================

    private class UserRenderer extends JPanel implements ListCellRenderer<UserEntry> {
        private boolean selected;

        UserRenderer() {
            setLayout(new BorderLayout(12, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(9, 14, 9, 14));
        }

        @Override protected void paintComponent(Graphics g) {
            if (selected) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(Theme.BG_CARD);
                g2.fillRoundRect(0, 2, getWidth(), getHeight() - 4, 16, 16);
                g2.setColor(Theme.ACCENT);
                g2.fillRoundRect(0, 12, 4, getHeight() - 24, 4, 4);
                g2.dispose();
            }
            super.paintComponent(g);
        }

        @Override public Component getListCellRendererComponent(JList<? extends UserEntry> list, UserEntry u, int index,
                                                               boolean isSelected, boolean focus) {
            removeAll();
            selected = isSelected;
            boolean isPublic = u.name().isEmpty();
            String key = u.name();
            Theme.Avatar avatar = new Theme.Avatar(isPublic ? "#" : u.name(), 38, isPublic ? null : u.online());
            JLabel name = new JLabel(isPublic ? "Salon public" : u.name());
            name.setFont(Theme.font(Font.BOLD, 14));
            name.setForeground(Theme.TEXT);
            String sub = isPublic ? allUsers.stream().filter(UserEntry::online).count() + " en ligne" : (u.online() ? "En ligne" : "Hors ligne");
            JLabel st = new JLabel(sub);
            st.setFont(Theme.font(Font.PLAIN, 12));
            st.setForeground(!isPublic && u.online() ? Theme.ONLINE : Theme.TEXT_MUTED);
            JPanel names = new JPanel();
            names.setOpaque(false);
            names.setLayout(new BoxLayout(names, BoxLayout.Y_AXIS));
            names.add(name);
            names.add(st);
            add(avatar, BorderLayout.WEST);
            add(names, BorderLayout.CENTER);
            int n = unread.getOrDefault(key, 0);
            if (n > 0) {
                JLabel badge = new JLabel(String.valueOf(n), SwingConstants.CENTER) {
                    @Override protected void paintComponent(Graphics g) {
                        Graphics2D g2 = (Graphics2D) g.create();
                        Theme.smooth(g2);
                        g2.setColor(Theme.BADGE);
                        g2.fillRoundRect(0, 0, getWidth(), getHeight(), getHeight(), getHeight());
                        g2.dispose();
                        super.paintComponent(g);
                    }
                };
                badge.setFont(Theme.font(Font.BOLD, 11));
                badge.setForeground(Color.WHITE);
                badge.setBorder(new EmptyBorder(2, 8, 2, 8));
                JPanel east = new JPanel(new GridBagLayout());
                east.setOpaque(false);
                east.add(badge);
                add(east, BorderLayout.EAST);
            }
            return this;
        }
    }

    private static class FileRenderer extends JPanel implements ListCellRenderer<FileInfo> {
        private boolean selected;

        FileRenderer() {
            setLayout(new BorderLayout(10, 0));
            setOpaque(false);
            setBorder(new EmptyBorder(7, 14, 7, 14));
        }

        @Override protected void paintComponent(Graphics g) {
            if (selected) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                g2.setColor(Theme.BG_CARD);
                g2.fillRoundRect(0, 1, getWidth(), getHeight() - 2, 14, 14);
                g2.dispose();
            }
            super.paintComponent(g);
        }

        @Override public Component getListCellRendererComponent(JList<? extends FileInfo> list, FileInfo f, int index,
                                                               boolean isSelected, boolean focus) {
            removeAll();
            selected = isSelected;
            JLabel icon = new JLabel("\uD83D\uDCC4");
            icon.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 18));
            icon.setForeground(Theme.TEXT_MUTED);
            JLabel name = new JLabel(f.getName());
            name.setFont(Theme.font(Font.BOLD, 13));
            name.setForeground(Theme.TEXT);
            long s = f.getSize();
            String size = s < 1024 ? s + " o" : s < 1024 * 1024 ? s / 1024 + " Ko" : String.format("%.1f Mo", s / 1048576.0);
            JLabel meta = new JLabel(size + " - " + f.getOwner());
            meta.setFont(Theme.font(Font.PLAIN, 11));
            meta.setForeground(Theme.TEXT_MUTED);
            JPanel text = new JPanel();
            text.setOpaque(false);
            text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));
            text.add(name);
            text.add(meta);
            add(icon, BorderLayout.WEST);
            add(text, BorderLayout.CENTER);
            return this;
        }
    }
}
