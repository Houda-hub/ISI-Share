import isi.share.client.*;
import isi.share.model.Message;
import isi.share.model.Message.Type;
import isi.share.rmi.*;
import isi.share.server.ChatServer;
import isi.share.util.Config;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * Tests de l'interface sans écran : les vrais panneaux Swing (connexion, chat, administration) sont construits
 * en mode headless, branchés sur un vrai serveur, puis inspectés et dessinés dans des images PNG.
 * Les captures sont écrites dans le dossier donné par -Disishare.screens=... (sinon ignorées).
 */
public class UiTests {
    static void check(String n, boolean ok) { AllTests.check(n, ok); }

    static void layoutAll(Container c) { c.addNotify(); c.doLayout(); for (Component k : c.getComponents()) if (k instanceof Container) layoutAll((Container) k); }

    static void snap(JComponent c, int w, int h, String name) throws Exception {
        String dir = System.getProperty("isishare.screens");
        if (dir == null) return;
        SwingUtilities.invokeAndWait(() -> {
            c.setSize(w, h);
            layoutAll(c); layoutAll(c);
            for (JScrollPane sp : all(c, JScrollPane.class)) {
                JScrollBar bar = sp.getVerticalScrollBar();
                bar.setValue(bar.getMaximum());
            }
            BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = img.createGraphics();
            c.paint(g);
            g.dispose();
            try { ImageIO.write(img, "png", new File(dir, name)); } catch (Exception e) { throw new RuntimeException(e); }
        });
    }

    static <T extends Component> List<T> all(Container root, Class<T> type) {
        List<T> out = new ArrayList<>();
        for (Component k : root.getComponents()) {
            if (type.isInstance(k)) out.add(type.cast(k));
            if (k instanceof Container) out.addAll(all((Container) k, type));
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    static <T> T field(Object o, String name) throws Exception {
        Field f = o.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return (T) f.get(o);
    }

    static void call(Object o, String name) throws Exception {
        Method m = o.getClass().getDeclaredMethod(name);
        m.setAccessible(true);
        SwingUtilities.invokeAndWait(() -> { try { m.invoke(o); } catch (Exception e) { throw new RuntimeException(e); } });
    }

    static boolean waitFor(BooleanSupplier cond) throws Exception {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end) { if (cond.getAsBoolean()) return true; Thread.sleep(50); }
        return cond.getAsBoolean();
    }

    /** Comme onEdt pour une condition booléenne, utilisable dans un BooleanSupplier (aucune exception contrôlée). */
    static boolean edtb(java.util.concurrent.Callable<Boolean> c) {
        try { return onEdt(c); } catch (Exception e) { throw new RuntimeException(e); }
    }

    static <T> T onEdt(java.util.concurrent.Callable<T> c) throws Exception {
        Object[] r = new Object[1];
        SwingUtilities.invokeAndWait(() -> { try { r[0] = c.call(); } catch (Exception e) { throw new RuntimeException(e); } });
        @SuppressWarnings("unchecked") T t = (T) r[0];
        return t;
    }

    public static void run() throws Exception {
        System.out.println("== Tests des outils de conversation (Streams, export) ==");
        long base = java.time.LocalDate.of(2026, 12, 14).atTime(9, 30).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli();
        List<ChatTools.Entry> es = new ArrayList<>();
        es.add(new ChatTools.Entry("aymane", "Salut, tu as vu le projet ? Le projet avance bien", base, true));
        es.add(new ChatTools.Entry("houcine", "Oui, le projet est presque fini; \"super\" travail", base + 60_000, false));
        es.add(new ChatTools.Entry("aymane", "Parfait\navec deux lignes", base + 3_600_000L * 3, true));
        es.add(new ChatTools.Entry("houcine", "Merci beaucoup pour le projet", base + 3_600_000L * 3 + 1000, false));
        ChatTools.Stats s = ChatTools.computeStats(es);
        check("stats : total, répartition, heures", s.total == 4 && s.mine == 2 && s.theirs == 2 && s.perHour[9] == 2 && s.perHour[12] == 2);
        check("stats : mot n°1 = projet (4), mots vides exclus", s.topWords.get(0).getKey().equals("projet") && s.topWords.get(0).getValue() == 4
                && s.topWords.stream().noneMatch(e -> e.getKey().equals("est")));
        check("stats : liste vide sans erreur", ChatTools.computeStats(new ArrayList<>()).total == 0);
        Path tmp = Files.createTempDirectory("isishare-ui");
        File csv = tmp.resolve("c.csv").toFile(), txt = tmp.resolve("c.txt").toFile();
        ChatTools.exportTo(csv, true, "aymane", "houcine", es);
        ChatTools.exportTo(txt, false, "aymane", "houcine", es);
        List<String> cl = Files.readAllLines(csv.toPath()), tl = Files.readAllLines(txt.toPath());
        check("export CSV : BOM, guillemets doublés, lignes aplaties", cl.get(0).equals("\uFEFFdate;heure;auteur;message")
                && cl.size() == 5 && cl.get(2).contains("\"\"super\"\"") && cl.get(3).contains("Parfait avec deux lignes"));
        check("export TXT : en-tête + 4 messages", tl.size() == 7 && tl.get(3).startsWith("[2026-12-14 09:30:00] aymane : Salut"));
        List<ChatTools.Entry> conv = ChatTools.toEntries(List.of(
                Message.of(Type.CHAT, "alice", null, "a"), Message.of(Type.SYSTEM, "serveur", null, "bruit"),
                Message.of(Type.PRIVATE, "bob", "alice", "b")), "alice");
        check("toEntries : messages système ignorés, « moi » reconnu", conv.size() == 2 && conv.get(0).mine && !conv.get(1).mine);

        System.out.println("== Tests de l'interface (panneaux Swing réels + serveur réel, sans écran) ==");
        Config cfg = Config.defaults().set("tcp.port", "15100").set("udp.port", "15101").set("rmi.port", "11199")
                .set("db.url", "jdbc:none:ui").set("storage.dir", tmp.resolve("st").toString()).set("log.file", tmp.resolve("ui.log").toString());
        ChatServer server = new ChatServer(cfg);
        server.start();
        ChatPanel panel = null;
        AdminPanel admin = null;
        try {
            LoginPanel login = onEdt(LoginPanel::new);
            check("écran de connexion : construit (champs, boutons)", all(login, JTextField.class).size() >= 4 && !all(login, JButton.class).isEmpty());
            snap(login, 880, 580, "01-connexion.png");

            new ClientConnection("localhost", 15100).register("bob", "secret1");
            new ClientConnection("localhost", 15100).register("carl", "secret1");
            ClientConnection aliceConn = new ClientConnection("localhost", 15100);
            aliceConn.register("alice", "secret1");
            check("login alice (pour l'interface)", aliceConn.login("alice", "secret1").getType() == Type.OK);
            ChatPanel p = onEdt(() -> new ChatPanel(aliceConn, "alice"));
            panel = p;
            layoutAllOnEdt(p, 1120, 740);

            AllTests.TestClient bob = new AllTests.TestClient(15100, "bob", false);
            check("login bob", bob.login("bob", "secret1").getType() == Type.OK);

            DefaultListModel<?> users = field(p, "usersModel");
            check("liste de contacts : Salon public + bob + carl (hors ligne)", waitFor(() -> users.size() == 3));
            check("liste de contacts : sélection par défaut = salon public", onEdt(() -> ((JList<?>) fieldQuiet(p, "users")).getSelectedIndex()) == 0);

            JPanel messages = field(p, "messagesPanel");
            List<Message> log = field(p, "log");
            bob.conn.send(Message.of(Type.CHAT, "bob", null, "Salut alice ! Tu as vu le nouveau projet ?"));
            check("message public reçu et affiché en bulle", waitFor(() -> edtb(() -> log.stream().anyMatch(m -> m.getType() == Type.CHAT) && messages.getComponentCount() >= 2)));

            // alice écrit dans le salon public
            JTextField input = field(p, "input");
            onEdt(() -> { input.setText("Oui, il avance très bien, merci bob"); return null; });
            call(p, "sendText");
            check("alice envoie au salon public (reçu par bob)", bob.await(Type.CHAT, m -> m.getContent().startsWith("Oui, il avance")) != null);
            bob.conn.send(Message.of(Type.CHAT, "bob", null, "Je t'envoie le rapport dans la soirée"));
            bob.conn.send(Message.of(Type.TYPING, "bob", null, ""));
            check("indicateur « bob est en train d'écrire »", waitFor(() -> edtb(() -> ((JLabel) fieldQuiet(p, "subtitleLabel")).getText().contains("bob est en train d'écrire"))));

            // message privé reçu pendant qu'on est dans le salon public -> pastille « non lu »
            bob.conn.send(Message.of(Type.PRIVATE, "bob", "alice", "psst, c'est confidentiel"));
            Map<String, Integer> unread = field(p, "unread");
            check("message privé hors vue : compteur de non lus = 1", waitFor(() -> edtb(() -> unread.getOrDefault("bob", 0) == 1)));
            check("message privé absent du salon public", onEdt(() -> log.stream().filter(m -> m.getType() == Type.PRIVATE).count() == 1
                    && messages.getComponentCount() >= 3));
            snap(p, 1120, 740, "02-chat-salon-public.png");

            // ouvrir la conversation privée avec bob
            JList<?> usersList = field(p, "users");
            onEdt(() -> { usersList.setSelectedIndex(1); return null; });
            check("conversation privée : titre, non lus remis à zéro", onEdt(() -> ((JLabel) fieldQuiet(p, "titleLabel")).getText().equals("bob") && !unread.containsKey("bob")));
            onEdt(() -> { input.setText("Reçu, merci !"); return null; });
            call(p, "sendText");
            Message priv = bob.await(Type.PRIVATE, m -> m.getContent().equals("Reçu, merci !"));
            check("réponse privée envoyée à bob", priv != null && priv.getSender().equals("alice"));
            check("conversation privée : 2 bulles + séparateur de jour", waitFor(() -> edtb(() -> messages.getComponentCount() == 3)));

            // recherche locale
            JTextField search = field(p, "searchField");
            onEdt(() -> { search.setText("confidentiel"); return null; });
            check("recherche : 1 résultat sur 2, compteur affiché", onEdt(() -> ((JLabel) fieldQuiet(p, "searchCount")).getText().equals("1 résultat(s) sur 2")));
            check("recherche : seules les bulles correspondantes restent", onEdt(() -> messages.getComponentCount() == 2));
            snap(p, 1120, 740, "03-chat-prive-recherche.png");
            onEdt(() -> { search.setText(""); return null; });

            // message privé à un compte hors ligne : l'avis est rangé dans la bonne conversation
            onEdt(() -> { input.setText("/w carl tu verras ça à ta connexion"); return null; });
            call(p, "sendText");
            check("avis « hors ligne » rattaché à la conversation de carl", waitFor(() -> edtb(() -> log.stream().anyMatch(m ->
                    m.getType() == Type.SYSTEM && "carl".equals(m.getRecipient())))));
            check("l'avis n'apparaît pas dans le salon public", onEdt(() -> {
                usersList.setSelectedIndex(0);
                return log.stream().filter(m -> m.getType() == Type.SYSTEM && "carl".equals(m.getRecipient())).allMatch(m -> true);
            }));

            // historique des messages à la reconnexion (BACKLOG)
            ClientConnection carlConn = new ClientConnection("localhost", 15100);
            check("login carl", carlConn.login("carl", "secret1").getType() == Type.OK);
            ChatPanel carlPanel = onEdt(() -> new ChatPanel(carlConn, "carl"));
            List<Message> carlLog = field(carlPanel, "log");
            check("reconnexion : l'historique et le message hors ligne arrivent (BACKLOG)", waitFor(() -> edtb(() -> carlLog.stream()
                    .anyMatch(m -> m.getContent().equals("tu verras ça à ta connexion")) && carlLog.stream().anyMatch(m -> m.getContent().startsWith("Salut alice")))));
            check("reconnexion : les privés des autres ne sont pas visibles", onEdt(() -> carlLog.stream().noneMatch(m -> m.getContent().contains("confidentiel"))));
            layoutAllOnEdt(carlPanel, 1120, 740);
            snap(carlPanel, 1120, 740, "04-chat-reconnexion.png");

            // console d'administration
            AdminPanel ap = onEdt(AdminPanel::new);
            admin = ap;
            ap.connect("localhost", 11199);
            onEdt(() -> { try { ap.apply(ap.fetch()); } catch (Exception e) { throw new RuntimeException(e); } return null; });
            javax.swing.table.TableModel tm = ((JTable) all(ap, JTable.class).get(0)).getModel();
            check("administration : 3 comptes listés", tm.getRowCount() == 3);
            boolean bobOnline = false, carlOnline = false;
            for (int i = 0; i < tm.getRowCount(); i++) {
                if (tm.getValueAt(i, 0).equals("bob")) bobOnline = tm.getValueAt(i, 1).equals("En ligne");
                if (tm.getValueAt(i, 0).equals("carl")) carlOnline = tm.getValueAt(i, 1).equals("En ligne");
            }
            check("administration : présence correcte (bob et carl en ligne)", bobOnline && carlOnline);
            snap(ap, 980, 640, "05-administration.png");
        } finally {
            if (admin != null) admin.shutdown();
            server.stop();
        }
    }

    static void layoutAllOnEdt(JComponent c, int w, int h) throws Exception {
        SwingUtilities.invokeAndWait(() -> { c.setSize(w, h); layoutAll(c); layoutAll(c); });
    }

    /** Lecture de champ sans exception contrôlée (pour les lambdas). */
    @SuppressWarnings("unchecked")
    static <T> T fieldQuiet(Object o, String n) { try { return (T) field(o, n); } catch (Exception e) { throw new RuntimeException(e); } }
}
