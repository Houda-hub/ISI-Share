package isi.share.ui;

import javax.swing.*;
import javax.swing.border.*;
import java.awt.*;
import java.awt.event.*;

/**
 * Thème graphique de l'application : palette, polices et composants stylisés.
 * Aucune logique métier ici, uniquement de l'apparence.
 */
public final class Theme {
    private Theme() {}

    // Palette sombre (violet / turquoise)
    public static final Color BG_DEEP     = new Color(17, 17, 27);
    public static final Color BG_SIDEBAR  = new Color(24, 24, 37);
    public static final Color BG_MAIN     = new Color(30, 30, 46);
    public static final Color BG_CARD     = new Color(40, 40, 60);
    public static final Color BG_INPUT    = new Color(49, 50, 68);
    public static final Color BORDER      = new Color(69, 71, 90);
    public static final Color ACCENT      = new Color(137, 110, 255);
    public static final Color ACCENT_DARK = new Color(110, 84, 230);
    public static final Color ACCENT_ALT  = new Color(94, 234, 212);
    public static final Color TEXT        = new Color(230, 233, 245);
    public static final Color TEXT_MUTED  = new Color(147, 153, 178);
    public static final Color BUBBLE_ME   = new Color(124, 97, 245);
    public static final Color BUBBLE_OTHER= new Color(49, 50, 68);
    public static final Color ONLINE      = new Color(74, 222, 128);
    public static final Color OFFLINE     = new Color(108, 112, 134);
    public static final Color ERROR       = new Color(248, 113, 113);
    public static final Color SUCCESS     = new Color(74, 222, 128);
    public static final Color BADGE       = new Color(251, 113, 133);

    public static Font font(int style, int size) {
        return new Font("Segoe UI", style, size);
    }

    /** Active un rendu de texte lissé sur un Graphics2D. */
    public static void smooth(Graphics2D g2) {
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    /** Couleur d'avatar stable à partir du nom. */
    public static Color avatarColor(String name) {
        Color[] palette = {
            new Color(137, 110, 255), new Color(94, 234, 212), new Color(251, 146, 60),
            new Color(244, 114, 182), new Color(96, 165, 250), new Color(250, 204, 21)
        };
        return palette[Math.abs(name.hashCode()) % palette.length];
    }

    /** Pastille ronde avec l'initiale (et un point de statut optionnel). */
    public static class Avatar extends JComponent {
        private final String name;
        private final int size;
        private Boolean online; // null = pas de point de statut

        public Avatar(String name, int size, Boolean online) {
            this.name = name == null || name.isEmpty() ? "?" : name;
            this.size = size;
            this.online = online;
            setPreferredSize(new Dimension(size + 4, size + 4));
            setMinimumSize(getPreferredSize());
            setMaximumSize(getPreferredSize());
        }

        public void setOnline(Boolean online) { this.online = online; repaint(); }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            smooth(g2);
            g2.setColor(avatarColor(name));
            g2.fillOval(0, 0, size, size);
            g2.setColor(BG_DEEP);
            g2.setFont(font(Font.BOLD, size / 2));
            String s = name.substring(0, 1).toUpperCase();
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString(s, (size - fm.stringWidth(s)) / 2, (size - fm.getHeight()) / 2 + fm.getAscent());
            if (online != null) {
                int d = size / 3 + 2;
                int x = size - d + 3, y = size - d + 3;
                g2.setColor(BG_SIDEBAR);
                g2.fillOval(x - 2, y - 2, d + 4, d + 4);
                g2.setColor(online ? ONLINE : OFFLINE);
                g2.fillOval(x, y, d, d);
            }
            g2.dispose();
        }
    }

    /** Panneau aux coins arrondis. */
    public static class RoundPanel extends JPanel {
        private final int radius;
        private Color fill;
        private Color stroke;

        public RoundPanel(LayoutManager lm, int radius, Color fill, Color stroke) {
            super(lm);
            this.radius = radius;
            this.fill = fill;
            this.stroke = stroke;
            setOpaque(false);
        }

        public void setFill(Color c) { this.fill = c; repaint(); }
        public void setStroke(Color c) { this.stroke = c; repaint(); }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            smooth(g2);
            g2.setColor(fill);
            g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            if (stroke != null) {
                g2.setColor(stroke);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, radius, radius);
            }
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Bulle de message avec queue côté expéditeur. */
    public static class Bubble extends JPanel {
        private final Color fill;
        private final boolean mine;

        public Bubble(Color fill, boolean mine) {
            this.fill = fill;
            this.mine = mine;
            setOpaque(false);
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setBorder(new EmptyBorder(8, 14, 8, 14));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            smooth(g2);
            g2.setColor(fill);
            int w = getWidth(), h = getHeight(), r = 18;
            g2.fillRoundRect(0, 0, w, h, r, r);
            // petit coin carré côté expéditeur
            if (mine) g2.fillRect(w - r / 2, h - r / 2, r / 2, r / 2);
            else g2.fillRect(0, h - r / 2, r / 2, r / 2);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Bouton plein, arrondi, avec survol. */
    public static class RoundButton extends JButton {
        private final Color base;
        private final Color hover;
        private boolean over = false;

        public RoundButton(String text, Color base, Color hover, Color fg) {
            super(text);
            this.base = base;
            this.hover = hover;
            setForeground(fg);
            setFont(font(Font.BOLD, 14));
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setCursor(new Cursor(Cursor.HAND_CURSOR));
            setBorder(new EmptyBorder(10, 20, 10, 20));
            addMouseListener(new MouseAdapter() {
                @Override public void mouseEntered(MouseEvent e) { over = true; repaint(); }
                @Override public void mouseExited(MouseEvent e) { over = false; repaint(); }
            });
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            smooth(g2);
            Color c = !isEnabled() ? BORDER : (over ? hover : base);
            g2.setColor(c);
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Bouton de texte discret (lien). */
    public static JButton linkButton(String text) {
        JButton b = new JButton(text);
        b.setFont(font(Font.PLAIN, 13));
        b.setForeground(ACCENT_ALT);
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setBorder(new EmptyBorder(3, 0, 3, 0));
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setCursor(new Cursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Applique le style sombre arrondi à un champ de saisie, avec halo au focus. */
    public static void styleField(JTextField field) {
        field.setFont(font(Font.PLAIN, 14));
        field.setForeground(TEXT);
        field.setCaretColor(ACCENT_ALT);
        field.setBackground(BG_INPUT);
        field.setOpaque(true);
        field.setBorder(fieldBorder(false));
        field.addFocusListener(new FocusAdapter() {
            @Override public void focusGained(FocusEvent e) { field.setBorder(fieldBorder(true)); }
            @Override public void focusLost(FocusEvent e) { field.setBorder(fieldBorder(false)); }
        });
    }

    private static Border fieldBorder(boolean focus) {
        return new CompoundBorder(
            new LineBorder(focus ? ACCENT : BORDER, focus ? 2 : 1, true),
            new EmptyBorder(focus ? 8 : 9, focus ? 11 : 12, focus ? 8 : 9, focus ? 11 : 12));
    }

    /** Barre de défilement fine et discrète. */
    public static void slimScroll(JScrollPane sp) {
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.getViewport().setBackground(sp.getViewport().getView() != null
            ? sp.getViewport().getView().getBackground() : BG_MAIN);
        sp.getVerticalScrollBar().setUnitIncrement(16);
        sp.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        sp.getVerticalScrollBar().setUI(new javax.swing.plaf.basic.BasicScrollBarUI() {
            @Override protected void configureScrollBarColors() {
                thumbColor = BORDER;
                trackColor = sp.getViewport().getBackground();
            }
            @Override protected JButton createDecreaseButton(int o) { return zero(); }
            @Override protected JButton createIncreaseButton(int o) { return zero(); }
            private JButton zero() {
                JButton b = new JButton();
                b.setPreferredSize(new Dimension(0, 0));
                return b;
            }
        });
    }
}
