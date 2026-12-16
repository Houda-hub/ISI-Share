package isi.share.client;

import isi.share.model.Message;
import isi.share.ui.Theme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Outils de conversation visibles par l'utilisateur :
 *  - statistiques (Collections, lambdas, Stream API)
 *  - export TXT / CSV (entrées-sorties java.nio)
 *  - sélecteur d'emojis
 * Le calcul des statistiques et l'export sont séparés de l'affichage pour pouvoir être testés.
 */
public final class ChatTools {
    private ChatTools() {}

    /** Un message de la conversation, indépendant de l'interface. */
    public static class Entry {
        public final String author;
        public final String content;
        public final long time;
        public final boolean mine;

        public Entry(String author, String content, long time, boolean mine) {
            this.author = author;
            this.content = content;
            this.time = time;
            this.mine = mine;
        }
    }

    /** Convertit des messages du protocole en entrées d'analyse (pour les statistiques et l'export). */
    public static List<Entry> toEntries(List<Message> messages, String me) {
        return messages.stream()
            .filter(m -> m.getType() == Message.Type.CHAT || m.getType() == Message.Type.PRIVATE
                      || m.getType() == Message.Type.FILE_NOTICE)
            .map(m -> new Entry(m.getSender(), m.getContent(),
                    m.getTimestamp().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), me.equals(m.getSender())))
            .collect(Collectors.toList());
    }

    /** Résultat du calcul des statistiques. */
    public static class Stats {
        public int total;
        public int mine;
        public int theirs;
        public double avgLength;
        public Entry longest;
        public long first;
        public long last;
        public Map<String, Long> perAuthor = new LinkedHashMap<>();
        public int[] perHour = new int[24];
        public List<Map.Entry<String, Long>> topWords = new ArrayList<>();
    }

    private static final Set<String> STOP_WORDS = new HashSet<>(Arrays.asList(
        "les", "des", "une", "est", "que", "qui", "pas", "pour", "dans", "sur", "avec", "mais",
        "vous", "nous", "tout", "plus", "par", "aux", "son", "ses", "ces", "cet", "cette", "elle",
        "the", "and", "for", "you", "are", "was", "this", "that", "with", "have", "not"));

    // ------------------------------------------------------------------
    // Statistiques (Stream API)
    // ------------------------------------------------------------------

    public static Stats computeStats(List<Entry> entries) {
        Stats s = new Stats();
        s.total = entries.size();
        if (entries.isEmpty()) return s;

        s.mine = (int) entries.stream().filter(e -> e.mine).count();
        s.theirs = s.total - s.mine;
        s.avgLength = entries.stream().mapToInt(e -> e.content.length()).average().orElse(0);
        s.longest = entries.stream().max(Comparator.comparingInt(e -> e.content.length())).orElse(null);
        s.first = entries.stream().mapToLong(e -> e.time).min().orElse(0);
        s.last = entries.stream().mapToLong(e -> e.time).max().orElse(0);

        s.perAuthor = entries.stream().collect(
            Collectors.groupingBy(e -> e.author, LinkedHashMap::new, Collectors.counting()));

        Map<Integer, Long> byHour = entries.stream().collect(
            Collectors.groupingBy(e -> hourOf(e.time), Collectors.counting()));
        byHour.forEach((h, c) -> s.perHour[h] = c.intValue());

        s.topWords = entries.stream()
            .flatMap(e -> Arrays.stream(e.content.toLowerCase().split("[^\\p{L}\\p{N}']+")))
            .filter(w -> w.length() >= 3 && !STOP_WORDS.contains(w))
            .collect(Collectors.groupingBy(Function.identity(), Collectors.counting()))
            .entrySet().stream()
            .sorted(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder())
                    .thenComparing(Map.Entry.comparingByKey()))
            .limit(5)
            .collect(Collectors.toList());
        return s;
    }

    private static int hourOf(long millis) {
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).getHour();
    }

    // ------------------------------------------------------------------
    // Export (java.nio)
    // ------------------------------------------------------------------

    /** Écrit la conversation dans un fichier TXT ou CSV (UTF-8). */
    public static void exportTo(File file, boolean csv, String me, String other, List<Entry> entries)
            throws IOException {
        DateTimeFormatter day = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        DateTimeFormatter hour = DateTimeFormatter.ofPattern("HH:mm:ss");
        List<String> lines = new ArrayList<>();

        if (csv) {
            lines.add("\uFEFFdate;heure;auteur;message");
            for (Entry e : entries) {
                java.time.ZonedDateTime t = Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault());
                lines.add(String.join(";", t.format(day), t.format(hour), quote(e.author), quote(e.content)));
            }
        } else {
            lines.add("Conversation entre " + me + " et " + other);
            lines.add("Exportée le " + LocalDate.now() + " - " + entries.size() + " message(s)");
            lines.add("----------------------------------------");
            for (Entry e : entries) {
                java.time.ZonedDateTime t = Instant.ofEpochMilli(e.time).atZone(ZoneId.systemDefault());
                lines.add("[" + t.format(day) + " " + t.format(hour) + "] " + e.author + " : "
                    + e.content.replace("\r", " ").replace("\n", " "));
            }
        }
        Files.write(file.toPath(), lines, StandardCharsets.UTF_8);
    }

    private static String quote(String s) {
        return "\"" + s.replace("\"", "\"\"").replace("\r", " ").replace("\n", " ") + "\"";
    }

    /** Boîte de dialogue « Enregistrer sous » puis export. */
    public static void exportDialog(Component parent, String other, String me, List<Entry> entries) {
        if (entries.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Il n'y a aucun message à exporter.",
                "Export", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Exporter la conversation");
        FileNameExtensionFilter txt = new FileNameExtensionFilter("Fichier texte (*.txt)", "txt");
        FileNameExtensionFilter csv = new FileNameExtensionFilter("Tableur CSV (*.csv)", "csv");
        chooser.addChoosableFileFilter(txt);
        chooser.addChoosableFileFilter(csv);
        chooser.setFileFilter(txt);
        chooser.setSelectedFile(new File("conversation_" + other + "_" + LocalDate.now() + ".txt"));

        if (chooser.showSaveDialog(parent) != JFileChooser.APPROVE_OPTION) return;

        File file = chooser.getSelectedFile();
        boolean asCsv = chooser.getFileFilter() == csv || file.getName().toLowerCase().endsWith(".csv");
        String lower = file.getName().toLowerCase();
        if (!lower.endsWith(".txt") && !lower.endsWith(".csv")) {
            file = new File(file.getParentFile(), file.getName() + (asCsv ? ".csv" : ".txt"));
        }
        if (file.exists() && JOptionPane.showConfirmDialog(parent,
                "Le fichier existe déjà. Le remplacer ?", "Export",
                JOptionPane.YES_NO_OPTION) != JOptionPane.YES_OPTION) {
            return;
        }
        try {
            exportTo(file, asCsv, me, other, entries);
            JOptionPane.showMessageDialog(parent, entries.size() + " message(s) exportés vers :\n" + file.getAbsolutePath(),
                "Export réussi", JOptionPane.INFORMATION_MESSAGE);
        } catch (IOException ex) {
            JOptionPane.showMessageDialog(parent, "Échec de l'export : " + ex.getMessage(),
                "Erreur", JOptionPane.ERROR_MESSAGE);
        }
    }

    // ------------------------------------------------------------------
    // Emojis
    // ------------------------------------------------------------------

    private static final String[] EMOJIS = {
        "\uD83D\uDE00", "\uD83D\uDE02", "\uD83D\uDE0D", "\uD83D\uDE0E", "\uD83E\uDD14", "\uD83D\uDE22",
        "\uD83D\uDE21", "\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDE4F", "\uD83D\uDC4F", "\uD83D\uDD25",
        "\uD83C\uDF89", "\u2764", "\uD83D\uDCAF", "\uD83D\uDE05", "\uD83E\uDD1D", "\u2705",
        "\u274C", "\uD83D\uDC4B", "\uD83D\uDE4C", "\uD83D\uDE34", "\uD83D\uDE2D", "\uD83E\uDD73"
    };

    public static JPopupMenu emojiPopup(Consumer<String> onPick) {
        JPopupMenu popup = new JPopupMenu();
        popup.setBackground(Theme.BG_CARD);
        popup.setBorder(BorderFactory.createLineBorder(Theme.BORDER));
        JPanel grid = new JPanel(new GridLayout(4, 6, 2, 2));
        grid.setBackground(Theme.BG_CARD);
        grid.setBorder(new EmptyBorder(8, 8, 8, 8));
        for (String emoji : EMOJIS) {
            JButton b = new JButton(emoji);
            b.setFont(new Font("Segoe UI Emoji", Font.PLAIN, 22));
            b.setForeground(Theme.TEXT);
            b.setContentAreaFilled(false);
            b.setBorderPainted(false);
            b.setFocusPainted(false);
            b.setCursor(new Cursor(Cursor.HAND_CURSOR));
            b.setPreferredSize(new Dimension(44, 40));
            b.addMouseListener(new java.awt.event.MouseAdapter() {
                @Override public void mouseEntered(java.awt.event.MouseEvent e) {
                    b.setContentAreaFilled(true); b.setBackground(Theme.BG_INPUT);
                }
                @Override public void mouseExited(java.awt.event.MouseEvent e) { b.setContentAreaFilled(false); }
            });
            b.addActionListener(e -> {
                popup.setVisible(false);
                onPick.accept(emoji);
            });
            grid.add(b);
        }
        popup.add(grid);
        return popup;
    }

    // ------------------------------------------------------------------
    // Fenêtre de statistiques
    // ------------------------------------------------------------------

    public static void showStats(Component parent, String other, List<Entry> entries) {
        if (entries.isEmpty()) {
            JOptionPane.showMessageDialog(parent, "Il n'y a pas encore de message à analyser.",
                "Statistiques", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Stats s = computeStats(entries);
        DateTimeFormatter df = DateTimeFormatter.ofPattern("dd/MM/yyyy");

        JDialog dlg = new JDialog(JOptionPane.getFrameForComponent(parent), "Statistiques", true);
        JPanel root = new JPanel();
        root.setLayout(new BoxLayout(root, BoxLayout.Y_AXIS));
        root.setBackground(Theme.BG_MAIN);
        root.setBorder(new EmptyBorder(22, 24, 22, 24));

        JLabel title = new JLabel("Conversation avec " + other);
        title.setFont(Theme.font(Font.BOLD, 20));
        title.setForeground(Theme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        root.add(title);
        root.add(Box.createRigidArea(new Dimension(0, 16)));

        // Cartes de synthèse
        JPanel cards = new JPanel(new GridLayout(1, 3, 12, 0));
        cards.setOpaque(false);
        cards.setAlignmentX(Component.LEFT_ALIGNMENT);
        cards.setMaximumSize(new Dimension(Integer.MAX_VALUE, 84));
        cards.add(card("Messages", String.valueOf(s.total)));
        cards.add(card("Longueur moyenne", Math.round(s.avgLength) + " car."));
        String period = Instant.ofEpochMilli(s.first).atZone(ZoneId.systemDefault()).toLocalDate().format(df);
        String periodEnd = Instant.ofEpochMilli(s.last).atZone(ZoneId.systemDefault()).toLocalDate().format(df);
        cards.add(card("Période", period.equals(periodEnd) ? period : period + " - " + periodEnd));
        root.add(cards);
        root.add(Box.createRigidArea(new Dimension(0, 22)));

        // Répartition par auteur
        root.add(section("Qui écrit le plus ?"));
        SplitBar split = new SplitBar(s.perAuthor);
        split.setAlignmentX(Component.LEFT_ALIGNMENT);
        split.setMaximumSize(new Dimension(Integer.MAX_VALUE, 20));
        split.setPreferredSize(new Dimension(300, 20));
        root.add(split);
        root.add(Box.createRigidArea(new Dimension(0, 8)));
        JPanel legend = new JPanel(new FlowLayout(FlowLayout.LEFT, 14, 0));
        legend.setOpaque(false);
        legend.setAlignmentX(Component.LEFT_ALIGNMENT);
        s.perAuthor.forEach((name, count) -> {
            long pct = Math.round(100.0 * count / s.total);
            JLabel l = new JLabel("\u25CF " + name + " : " + count + " (" + pct + " %)");
            l.setFont(Theme.font(Font.PLAIN, 12));
            l.setForeground(Theme.avatarColor(name));
            legend.add(l);
        });
        root.add(legend);
        root.add(Box.createRigidArea(new Dimension(0, 22)));

        // Activité par heure
        root.add(section("Activité par heure"));
        HourChart chart = new HourChart(s.perHour);
        chart.setAlignmentX(Component.LEFT_ALIGNMENT);
        chart.setPreferredSize(new Dimension(300, 130));
        chart.setMaximumSize(new Dimension(Integer.MAX_VALUE, 130));
        root.add(chart);
        root.add(Box.createRigidArea(new Dimension(0, 22)));

        // Mots les plus utilisés
        root.add(section("Mots les plus utilisés"));
        if (s.topWords.isEmpty()) {
            JLabel none = new JLabel("Pas assez de texte pour établir un classement.");
            none.setFont(Theme.font(Font.PLAIN, 12));
            none.setForeground(Theme.TEXT_MUTED);
            none.setAlignmentX(Component.LEFT_ALIGNMENT);
            root.add(none);
        } else {
            long max = s.topWords.get(0).getValue();
            for (Map.Entry<String, Long> w : s.topWords) {
                root.add(wordRow(w.getKey(), w.getValue(), max));
                root.add(Box.createRigidArea(new Dimension(0, 6)));
            }
        }

        // Plus long message
        if (s.longest != null) {
            root.add(Box.createRigidArea(new Dimension(0, 16)));
            String preview = s.longest.content.length() > 70
                ? s.longest.content.substring(0, 70) + "..." : s.longest.content;
            JLabel lg = new JLabel("<html>Message le plus long (" + s.longest.content.length()
                + " caractères) par <b>" + escape(s.longest.author) + "</b> : " + escape(preview) + "</html>");
            lg.setFont(Theme.font(Font.PLAIN, 12));
            lg.setForeground(Theme.TEXT_MUTED);
            lg.setAlignmentX(Component.LEFT_ALIGNMENT);
            root.add(lg);
        }

        JScrollPane sp = new JScrollPane(root);
        Theme.slimScroll(sp);
        sp.getViewport().setBackground(Theme.BG_MAIN);
        dlg.setContentPane(sp);
        dlg.setSize(580, 720);
        dlg.setLocationRelativeTo(parent);
        dlg.setVisible(true);
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private static JLabel section(String text) {
        JLabel l = new JLabel(text);
        l.setFont(Theme.font(Font.BOLD, 13));
        l.setForeground(Theme.ACCENT_ALT);
        l.setAlignmentX(Component.LEFT_ALIGNMENT);
        l.setBorder(new EmptyBorder(0, 0, 8, 0));
        return l;
    }

    private static JPanel card(String label, String value) {
        Theme.RoundPanel p = new Theme.RoundPanel(new BorderLayout(), 16, Theme.BG_CARD, null);
        p.setBorder(new EmptyBorder(12, 14, 12, 14));
        JLabel v = new JLabel(value);
        v.setFont(Theme.font(Font.BOLD, 18));
        v.setForeground(Theme.TEXT);
        JLabel l = new JLabel(label);
        l.setFont(Theme.font(Font.PLAIN, 12));
        l.setForeground(Theme.TEXT_MUTED);
        p.add(v, BorderLayout.CENTER);
        p.add(l, BorderLayout.SOUTH);
        return p;
    }

    private static JPanel wordRow(String word, long count, long max) {
        JPanel row = new JPanel(new BorderLayout(10, 0));
        row.setOpaque(false);
        row.setAlignmentX(Component.LEFT_ALIGNMENT);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, 22));
        JLabel w = new JLabel(word);
        w.setFont(Theme.font(Font.PLAIN, 13));
        w.setForeground(Theme.TEXT);
        w.setPreferredSize(new Dimension(110, 20));
        JLabel c = new JLabel(String.valueOf(count));
        c.setFont(Theme.font(Font.BOLD, 12));
        c.setForeground(Theme.TEXT_MUTED);
        final double ratio = (double) count / max;
        JComponent bar = new JComponent() {
            @Override protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                Theme.smooth(g2);
                int h = 10, y = (getHeight() - h) / 2;
                g2.setColor(Theme.BG_INPUT);
                g2.fillRoundRect(0, y, getWidth(), h, h, h);
                g2.setColor(Theme.ACCENT);
                g2.fillRoundRect(0, y, Math.max(h, (int) (getWidth() * ratio)), h, h, h);
                g2.dispose();
            }
        };
        row.add(w, BorderLayout.WEST);
        row.add(bar, BorderLayout.CENTER);
        row.add(c, BorderLayout.EAST);
        return row;
    }

    /** Barre segmentée : part de chaque auteur. */
    private static class SplitBar extends JComponent {
        private final Map<String, Long> data;
        SplitBar(Map<String, Long> data) { this.data = data; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            long total = data.values().stream().mapToLong(Long::longValue).sum();
            if (total == 0) { g2.dispose(); return; }
            g2.setClip(new java.awt.geom.RoundRectangle2D.Float(0, 0, getWidth(), getHeight(), getHeight(), getHeight()));
            int x = 0;
            int i = 0;
            for (Map.Entry<String, Long> e : data.entrySet()) {
                int w = (++i == data.size()) ? getWidth() - x : (int) Math.round(getWidth() * (double) e.getValue() / total);
                g2.setColor(Theme.avatarColor(e.getKey()));
                g2.fillRect(x, 0, w, getHeight());
                x += w;
            }
            g2.dispose();
        }
    }

    /** Histogramme des 24 heures. */
    private static class HourChart extends JComponent {
        private final int[] values;
        HourChart(int[] values) { this.values = values; }

        @Override protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            Theme.smooth(g2);
            int max = Math.max(1, Arrays.stream(values).max().orElse(1));
            int w = getWidth(), h = getHeight();
            int labelH = 16, topPad = 14;
            int chartH = h - labelH - topPad;
            double slot = (double) w / 24;
            int barW = (int) Math.max(4, slot - 5);
            g2.setFont(Theme.font(Font.PLAIN, 10));
            for (int i = 0; i < 24; i++) {
                int x = (int) (i * slot + (slot - barW) / 2);
                int bh = values[i] == 0 ? 2 : Math.max(4, (int) ((double) values[i] / max * chartH));
                g2.setColor(values[i] == 0 ? Theme.BG_INPUT : Theme.ACCENT);
                g2.fillRoundRect(x, topPad + chartH - bh, barW, bh, 4, 4);
                if (values[i] > 0) {
                    g2.setColor(Theme.TEXT_MUTED);
                    String v = String.valueOf(values[i]);
                    g2.drawString(v, x + (barW - g2.getFontMetrics().stringWidth(v)) / 2, topPad + chartH - bh - 3);
                }
                if (i % 3 == 0) {
                    g2.setColor(Theme.TEXT_MUTED);
                    String lbl = i + "h";
                    g2.drawString(lbl, x + (barW - g2.getFontMetrics().stringWidth(lbl)) / 2, h - 3);
                }
            }
            g2.dispose();
        }
    }
}
