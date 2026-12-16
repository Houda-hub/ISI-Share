import isi.share.client.*;
import isi.share.dao.Database;
import isi.share.dao.MemoryDaos;
import isi.share.model.*;
import isi.share.model.Message.Type;
import isi.share.rmi.*;
import isi.share.server.*;
import isi.share.util.*;

import java.io.*;
import java.lang.reflect.Proxy;
import java.net.Socket;
import java.nio.file.*;
import java.rmi.registry.LocateRegistry;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Logger;

/** Tests sans dépendance externe (équivalent JUnit simplifié). Lancer : run-tests.bat / ./run-tests.sh */
public class AllTests {
    static int passed = 0, failed = 0;

    static void check(String name, boolean ok) {
        if (ok) { passed++; System.out.println("  OK   " + name); }
        else { failed++; System.out.println("  FAIL " + name); }
    }

    /** Client de test : collecte les messages reçus dans une file. */
    static class TestClient implements ClientConnection.Listener {
        final ClientConnection conn;
        final BlockingQueue<Message> inbox = new LinkedBlockingQueue<>();
        final BlockingQueue<String> presence = new LinkedBlockingQueue<>();
        volatile boolean disconnected;

        TestClient(int port, String user, boolean register) throws IOException {
            conn = new ClientConnection("localhost", port);
            if (register) conn.register(user, "secret1");
        }
        Message login(String user, String pw) throws IOException {
            Message r = conn.login(user, pw);
            if (r.getType() == Type.OK) conn.startListening(this);
            return r;
        }
        Message await(Type t) throws InterruptedException {
            long end = System.currentTimeMillis() + 4000;
            while (System.currentTimeMillis() < end) {
                Message m = inbox.poll(200, TimeUnit.MILLISECONDS);
                if (m != null && m.getType() == t) return m;
            }
            return null;
        }
        /** Attend un message du type voulu satisfaisant la condition. */
        Message await(Type t, java.util.function.Predicate<Message> cond) throws InterruptedException {
            long end = System.currentTimeMillis() + 4000;
            while (System.currentTimeMillis() < end) {
                Message m = inbox.poll(200, TimeUnit.MILLISECONDS);
                if (m != null && m.getType() == t && cond.test(m)) return m;
            }
            return null;
        }
        @Override public void onMessage(Message m) { inbox.add(m); }
        @Override public void onPresence(String u, String s) { presence.add(u + ":" + s); }
        @Override public void onDisconnected() { disconnected = true; }
    }

    @SuppressWarnings("unchecked")
    static List<UserEntry> entries(Message m) { return (List<UserEntry>) m.getPayload(); }

    // ---------------------------------------------------------------- faux pilote JDBC (pour tester le pool)
    static final AtomicInteger FAKE_OPENED = new AtomicInteger();

    static class FakeDriver implements Driver {
        @Override public Connection connect(String url, Properties info) throws SQLException {
            if (!acceptsURL(url)) return null;
            FAKE_OPENED.incrementAndGet();
            boolean[] closed = {false};
            return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
                (p, m, a) -> switch (m.getName()) {
                    case "close" -> { closed[0] = true; yield null; }
                    case "isClosed" -> closed[0];
                    case "isValid", "getAutoCommit" -> true;
                    default -> m.getReturnType() == boolean.class ? (Object) false : m.getReturnType() == int.class ? (Object) 0 : null;
                });
        }
        @Override public boolean acceptsURL(String url) { return url.startsWith("jdbc:fake:"); }
        @Override public DriverPropertyInfo[] getPropertyInfo(String u, Properties i) { return new DriverPropertyInfo[0]; }
        @Override public int getMajorVersion() { return 1; }
        @Override public int getMinorVersion() { return 0; }
        @Override public boolean jdbcCompliant() { return false; }
        @Override public Logger getParentLogger() { return Logger.getGlobal(); }
    }

    static boolean blocksFor(Callable<Connection> task, long ms) throws Exception {
        ExecutorService ex = Executors.newSingleThreadExecutor();
        try {
            Future<Connection> f = ex.submit(task);
            try { f.get(ms, TimeUnit.MILLISECONDS); return false; }
            catch (TimeoutException e) { return true; }
        } finally { ex.shutdownNow(); }
    }

    public static void main(String[] args) throws Exception {
        System.out.println("== Tests unitaires : sécurité ==");
        String salt = Security.newSalt();
        String h = Security.hash("abc", salt);
        check("hash identique pour même sel+mdp", h.equals(Security.hash("abc", salt)));
        check("hash différent pour sel différent", !h.equals(Security.hash("abc", Security.newSalt())));
        check("format PBKDF2 (pbkdf2$itérations$hex)", h.startsWith("pbkdf2$120000$") && h.length() == 14 + 64);
        check("verify : bon mot de passe", Security.verify("abc", salt, h));
        check("verify : mauvais mot de passe", !Security.verify("abd", salt, h));
        check("verify : ancien format SHA-256 toujours accepté", Security.verify("abc", salt, Security.legacyHash("abc", salt)));
        check("needsUpgrade : ancien oui, nouveau non", Security.needsUpgrade(Security.legacyHash("abc", salt)) && !Security.needsUpgrade(h));
        check("verify : entrées nulles refusées", !Security.verify(null, salt, h) && !Security.verify("abc", null, h));

        System.out.println("== Tests unitaires : sérialisation protégée ==");
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        new ObjectOutputStream(bos).writeObject(Message.of(Type.CHAT, "a", null, "salut é"));
        Message back = (Message) Wire.protect(new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))).readObject();
        check("sérialisation de Message", back.getContent().equals("salut é") && back.getType() == Type.CHAT);

        Message rich = new Message(Type.USER_LIST).payload(new ArrayList<>(List.of(new UserEntry("alice", true), new UserEntry("bob", false))))
                .data(new byte[32 * 1024]).last(true);
        bos = new ByteArrayOutputStream();
        new ObjectOutputStream(bos).writeObject(rich);
        Message richBack = (Message) Wire.protect(new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))).readObject();
        check("liste blanche : UserEntry, ArrayList et byte[] acceptés",
                ((List<?>) richBack.getPayload()).size() == 2 && richBack.getData().length == 32 * 1024);

        bos = new ByteArrayOutputStream();
        new ObjectOutputStream(bos).writeObject(new File("evil"));
        boolean rejected = false;
        try { Wire.protect(new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))).readObject(); }
        catch (InvalidClassException e) { rejected = true; }
        check("liste blanche : classe inconnue (java.io.File) refusée", rejected);

        bos = new ByteArrayOutputStream();
        new ObjectOutputStream(bos).writeObject(new Message(Type.CHAT).data(new byte[1_000_000]));
        rejected = false;
        try { Wire.protect(new ObjectInputStream(new ByteArrayInputStream(bos.toByteArray()))).readObject(); }
        catch (InvalidClassException e) { rejected = true; }
        check("liste blanche : tableau géant (1 Mo) refusé", rejected);

        System.out.println("== Tests unitaires : historique, authentification, fichiers ==");
        MemoryDaos.Messages md = new MemoryDaos.Messages();
        md.save(Message.of(Type.CHAT, "alice", null, "Bonjour Java"));
        md.save(Message.of(Type.CHAT, "bob", null, "Salut"));
        md.save(Message.of(Type.PRIVATE, "bob", "carol", "secret"));
        md.save(Message.of(Type.CHAT, "alice", null, "Java Streams"));
        md.save(Message.of(Type.CHAT, "alice", null, "Encore"));
        HistoryService hs = new HistoryService(md);
        check("filtre par mot-clé (Stream)", hs.search("alice", "java", "").size() == 2);
        check("filtre par auteur", hs.search("alice", "", "bob").size() == 1);
        check("messages privés invisibles aux tiers", hs.search("alice", "secret", "").isEmpty());
        check("messages privés visibles au destinataire", hs.search("carol", "secret", "").size() == 1);
        check("top des expéditeurs", hs.topSenders(1).keySet().iterator().next().equals("alice"));
        check("recent(n) : les n derniers messages visibles", hs.recent("alice", 2).size() == 2
                && hs.recent("alice", 2).get(1).getContent().equals("Encore"));

        MemoryDaos.Users userDao = new MemoryDaos.Users();
        AuthService auth = new AuthService(userDao);
        check("inscription valide", auth.register("alice", "pass1") == null);
        check("inscription en double refusée", auth.register("alice", "pass1") != null);
        check("nom invalide refusé", auth.register("a b", "pass1") != null);
        check("mot de passe trop court refusé", auth.register("bobby", "abc") != null);
        check("exists()", auth.exists("alice") && !auth.exists("personne"));
        check("login ok", auth.login("alice", "pass1") == AuthService.LoginResult.OK);
        check("mauvais mot de passe", auth.login("alice", "x") == AuthService.LoginResult.BAD_CREDENTIALS);
        auth.setBanned("alice", true);
        check("utilisateur banni", auth.login("alice", "pass1") == AuthService.LoginResult.BANNED);

        String oldSalt = Security.newSalt();
        userDao.save(new UserAccount("ancien", Security.legacyHash("vieux1", oldSalt), oldSalt, false));
        check("compte ancien format : connexion possible", auth.login("ancien", "vieux1") == AuthService.LoginResult.OK);
        check("compte ancien format : migré vers PBKDF2", !Security.needsUpgrade(userDao.findByUsername("ancien").get().getPasswordHash()));
        check("compte migré : connexion toujours possible", auth.login("ancien", "vieux1") == AuthService.LoginResult.OK);

        AtomicLong clock = new AtomicLong(1_000_000);
        AuthService strict = new AuthService(userDao, clock::get, 3, 30_000);
        strict.register("zoe", "bonmdp");
        check("anti force brute : 1re erreur", strict.login("zoe", "x") == AuthService.LoginResult.BAD_CREDENTIALS);
        check("anti force brute : 2e erreur", strict.login("zoe", "x") == AuthService.LoginResult.BAD_CREDENTIALS);
        check("anti force brute : verrouillage à la 3e", strict.login("zoe", "x") == AuthService.LoginResult.LOCKED);
        check("anti force brute : bon mot de passe refusé pendant le verrouillage", strict.login("zoe", "bonmdp") == AuthService.LoginResult.LOCKED);
        check("anti force brute : durée restante annoncée", strict.lockSecondsLeft("zoe") == 30);
        clock.addAndGet(31_000);
        check("anti force brute : déverrouillage après 30 s", strict.login("zoe", "bonmdp") == AuthService.LoginResult.OK);

        Path tmp = Files.createTempDirectory("isishare-test");
        File csv = tmp.resolve("h.csv").toFile();
        HistoryIO.exportCsv(hs.search("alice", "", ""), csv);
        check("export CSV", Files.readAllLines(csv.toPath()).size() == 5);
        File ser = tmp.resolve("h.ser").toFile();
        HistoryIO.save(hs.search("alice", "", ""), ser);
        check("sauvegarde/chargement .ser", HistoryIO.load(ser).size() == 4);

        System.out.println("== Tests unitaires : pool de connexions JDBC (faux pilote) ==");
        DriverManager.registerDriver(new FakeDriver());
        try (Database db = new Database("jdbc:fake:test", "", "", 2)) {
            for (int i = 0; i < 10; i++) db.open().close();
            check("pool : 10 emprunts séquentiels = 1 seule connexion physique", FAKE_OPENED.get() == 1 && db.physicalConnections() == 1);
            Connection c1 = db.open(), c2 = db.open();
            check("pool : 2 emprunts simultanés = 2 connexions physiques", db.physicalConnections() == 2);
            check("pool : la 3e demande attend (pool de 2 plein)", blocksFor(db::open, 400));
            c1.close();
            Connection c3 = db.open();
            check("pool : libération puis réemprunt sans nouvelle connexion", db.physicalConnections() == 2);
            c3.close(); c3.close();                                   // double close : ne doit libérer qu'une fois
            Connection c4 = db.open();
            check("pool : double close() sans effet (la limite reste respectée)", blocksFor(db::open, 400));
            check("pool : connexion rendue inutilisable", c3.isClosed() && failsOn(c3));
            c2.close(); c4.close();
            db.close();
            boolean refused = false;
            try { db.open(); } catch (SQLException e) { refused = true; }
            check("pool : refuse les emprunts après fermeture", refused);
        }
        DriverManager.registerDriver(new FakeDriver() {
            @Override public boolean acceptsURL(String url) { return url.startsWith("jdbc:failing:"); }
            @Override public Connection connect(String url, Properties info) throws SQLException {
                if (!acceptsURL(url)) return null;
                throw new SQLException("Access denied for user 'root'@'localhost'");
            }
        });
        String startupError = "";
        try { isi.share.dao.Daos.create(Config.defaults().set("db.url", "jdbc:failing:db")); }
        catch (IllegalStateException e) { startupError = e.getMessage(); }
        check("base inaccessible : échec immédiat avec message explicite (pas de repli silencieux en mémoire)",
                startupError.contains("Connexion à la base impossible") && startupError.contains("Access denied") && startupError.contains("db.password"));
        check("pool : SQLite = une seule connexion (évite « database is locked »)",
                new Database("jdbc:sqlite:x.db", "", "", 8) != null && sqlitePoolIsOne());

        System.out.println("== Test d'intégration (TCP + UDP + RMI + fichiers + threads) ==");
        Config cfg = Config.defaults()
                .set("tcp.port", "15000").set("udp.port", "15001").set("rmi.port", "11099")
                .set("db.url", "jdbc:none:test")
                .set("storage.dir", tmp.resolve("storage").toString())
                .set("log.file", tmp.resolve("test.log").toString());
        ChatServer server = new ChatServer(cfg);
        server.start();
        try {
            TestClient alice = new TestClient(15000, "alice", true);
            TestClient bob = new TestClient(15000, "bob", true);
            check("login alice", alice.login("alice", "secret1").getType() == Type.OK);
            check("mauvais mot de passe refusé", new TestClient(15000, "x", false).login("alice", "nope").getType() == Type.ERROR);
            check("login bob", bob.login("bob", "secret1").getType() == Type.OK);
            check("double connexion refusée", new TestClient(15000, "x", false).login("bob", "secret1").getType() == Type.ERROR);

            Message ul = alice.await(Type.USER_LIST, m -> entries(m).stream().filter(UserEntry::online).count() == 2);
            check("liste des utilisateurs : 2 comptes en ligne", ul != null && entries(ul).size() == 2);

            new TestClient(15000, "dave", true);                       // compte créé mais jamais connecté
            Message ul2 = alice.await(Type.USER_LIST, m -> entries(m).stream().anyMatch(e -> e.name().equals("dave")));
            check("nouveau compte visible hors ligne pour les autres",
                    ul2 != null && entries(ul2).stream().anyMatch(e -> e.name().equals("dave") && !e.online()));
            check("comptes en ligne triés avant les hors ligne", entries(ul2).get(0).online() && !entries(ul2).get(entries(ul2).size() - 1).online());

            alice.conn.send(Message.of(Type.CHAT, "alice", null, "hello tout le monde"));
            Message got = bob.await(Type.CHAT);
            check("chat public reçu par bob", got != null && got.getContent().equals("hello tout le monde"));

            bob.conn.send(Message.of(Type.PRIVATE, "bob", "alice", "psst"));
            Message pm = alice.await(Type.PRIVATE);
            check("message privé reçu", pm != null && pm.getContent().equals("psst"));

            alice.conn.send(Message.of(Type.CHAT, "alice", null, "x".repeat(2001)));
            Message tooLong = alice.await(Type.ERROR);
            check("message de plus de 2000 caractères refusé", tooLong != null && tooLong.getContent().contains("trop long"));
            alice.conn.send(Message.of(Type.PRIVATE, "alice", "inconnu", "hello"));
            Message unknown = alice.await(Type.ERROR);
            check("message privé à un compte inexistant refusé", unknown != null && unknown.getContent().contains("inconnu"));

            // indicateur « est en train d'écrire »
            alice.conn.send(Message.of(Type.TYPING, "alice", null, ""));
            Message tp = bob.await(Type.TYPING);
            check("TYPING public transmis aux autres", tp != null && tp.getSender().equals("alice") && tp.getRecipient() == null);
            bob.conn.send(Message.of(Type.TYPING, "bob", "alice", ""));
            Message tpPriv = alice.await(Type.TYPING, m -> m.getSender().equals("bob"));
            check("TYPING privé transmis au destinataire", tpPriv != null && "alice".equals(tpPriv.getRecipient()));
            check("TYPING non enregistré dans l'historique", server.stats().totalMessages == 2);

            // message privé à un compte hors ligne, remis à la connexion suivante
            new TestClient(15000, "erin", true);
            alice.conn.send(Message.of(Type.PRIVATE, "alice", "erin", "tu verras ça demain"));
            Message echo = alice.await(Type.SYSTEM, m -> m.getContent().contains("hors ligne"));
            check("message privé hors ligne : l'expéditeur est prévenu", echo != null);
            TestClient erin = new TestClient(15000, "erin", false);
            check("login erin", erin.login("erin", "secret1").getType() == Type.OK);
            Message bl = erin.await(Type.BACKLOG);
            check("BACKLOG à la connexion : message privé hors ligne remis",
                    bl != null && ((List<?>) bl.getPayload()).stream().anyMatch(o -> ((Message) o).getContent().equals("tu verras ça demain")));
            check("BACKLOG : le chat public passé est présent",
                    ((List<?>) bl.getPayload()).stream().anyMatch(o -> ((Message) o).getContent().equals("hello tout le monde")));
            check("BACKLOG : les privés des autres n'y sont pas",
                    ((List<?>) bl.getPayload()).stream().noneMatch(o -> ((Message) o).getContent().equals("psst")));

            TestClient carol = new TestClient(15000, "carol", true);
            carol.login("carol", "secret1");
            boolean seen = false;
            for (String p; !seen && (p = alice.presence.poll(3, TimeUnit.SECONDS)) != null; ) seen = p.equals("carol:ONLINE");
            check("présence UDP (ONLINE) reçue", seen);

            // fichier de 200 Ko : upload par fragments puis téléchargement
            byte[] content = new byte[200 * 1024];
            new Random(1).nextBytes(content);
            File src = tmp.resolve("data.bin").toFile();
            Files.write(src.toPath(), content);
            FileTransfer.upload(alice.conn, src, p -> { });
            check("notification de fichier partagé", bob.await(Type.FILE_NOTICE) != null);
            bob.conn.send(new Message(Type.FILE_LIST_REQUEST));
            Message fl = bob.await(Type.FILE_LIST);
            check("liste des fichiers", fl != null && ((List<?>) fl.getPayload()).size() == 1);

            File dst = tmp.resolve("copie.bin").toFile();
            CountDownLatch done = new CountDownLatch(1);
            Downloader dl = new Downloader(dst, p -> { }, done::countDown);
            bob.conn.send(Message.of(Type.FILE_DOWNLOAD, "bob", null, "data.bin"));
            while (done.getCount() > 0) {
                Message ch = bob.await(Type.FILE_CHUNK);
                if (ch == null) break;
                dl.accept(ch);
            }
            check("fichier téléchargé identique (200 Ko, liste blanche comprise)", done.getCount() == 0 && Arrays.equals(content, Files.readAllBytes(dst.toPath())));

            bob.conn.send(Message.of(Type.HISTORY_REQUEST, "bob", "", "hello"));
            Message hr = bob.await(Type.HISTORY_RESPONSE);
            check("historique filtré", hr != null && ((List<?>) hr.getPayload()).size() == 1);

            check("découverte UDP du serveur", ServerDiscovery.find(15001, 2000).map(a -> a.getPort() == 15000).orElse(false));

            // sécurité réseau
            try (Socket evil = new Socket("localhost", 15000)) {
                evil.setSoTimeout(3000);
                boolean closedByServer;
                try {
                    ObjectOutputStream eo = new ObjectOutputStream(evil.getOutputStream());
                    eo.writeObject(new File("pirate"));
                    eo.flush();
                    closedByServer = evil.getInputStream().readAllBytes().length >= 0;   // fin de flux = fermé par le serveur
                } catch (java.net.SocketTimeoutException e) { closedByServer = false; }     // le serveur n'a PAS coupé : échec
                catch (IOException e) { closedByServer = true; }                          // coupure (même pendant l'envoi) : attendu
                check("objet inattendu sur le réseau : connexion coupée par le serveur", closedByServer);
            }
            alice.conn.send(Message.of(Type.CHAT, "alice", null, "toujours là"));
            check("le serveur continue de fonctionner après l'attaque", bob.await(Type.CHAT, m -> m.getContent().equals("toujours là")) != null);

            TestClient zed = new TestClient(15000, "zed", true);
            Message last = null;
            for (int i = 0; i < 5; i++) last = new TestClient(15000, "x", false).login("zed", "faux");
            check("anti force brute côté serveur : verrouillage annoncé", last != null && last.getContent().contains("Trop de tentatives"));
            check("compte verrouillé : même le bon mot de passe est refusé", zed.login("zed", "secret1").getType() == Type.ERROR);

            // administration RMI
            AdminService admin = (AdminService) LocateRegistry.getRegistry("localhost", 11099).lookup(AdminService.NAME);
            check("RMI : utilisateurs connectés", admin.getConnectedUsers().equals(List.of("alice", "bob", "carol", "erin")));
            List<AdminUserInfo> all = admin.getUsers();
            check("RMI : tous les comptes (en ligne / hors ligne)", all.size() == 6
                    && all.stream().anyMatch(u -> u.name().equals("dave") && !u.online())
                    && all.stream().anyMatch(u -> u.name().equals("alice") && u.online()));
            check("RMI : déconnexion forcée d'un utilisateur", admin.kickUser("erin"));
            Thread.sleep(500);
            check("RMI : l'utilisateur déconnecté l'a bien été", erin.disconnected);
            check("RMI : déconnexion d'un utilisateur absent refusée", !admin.kickUser("dave"));
            CopyOnWriteArrayList<String> events = new CopyOnWriteArrayList<>();
            AdminListener l = new AdminListenerImpl(events);
            admin.addListener(l);
            check("RMI : bannissement", admin.banUser("carol"));
            Thread.sleep(800);
            check("RMI : callback reçu", events.stream().anyMatch(e -> e.contains("carol a été banni")));
            check("client banni déconnecté", carol.disconnected);
            check("banni ne peut plus se connecter", new TestClient(15000, "x", false).login("carol", "secret1").getType() == Type.ERROR);
            check("RMI : état « banni » visible dans la liste", admin.getUsers().stream().anyMatch(u -> u.name().equals("carol") && u.banned()));
            ServerStats st = admin.getStats();
            check("RMI : statistiques", st.totalMessages >= 4 && st.totalFiles == 1 && st.registeredUsers == 6);
            System.out.println("     " + st);
            java.rmi.server.UnicastRemoteObject.unexportObject(l, true);

            alice.conn.close();
            bob.conn.close();
        } finally {
            server.stop();
        }
        ToolsTests.run();
        System.out.println("\nRésultat : " + passed + " réussis, " + failed + " échoués");
        System.exit(failed == 0 ? 0 : 1);
    }

    static boolean failsOn(Connection c) {
        try { c.createStatement(); return false; } catch (SQLException e) { return true; }
    }

    static boolean sqlitePoolIsOne() throws Exception {
        // Le pilote SQLite n'est pas présent : on vérifie le réglage via le faux pilote sous une URL "jdbc:sqlite"
        DriverManager.registerDriver(new FakeDriver() {
            @Override public boolean acceptsURL(String url) { return url.startsWith("jdbc:sqlite:"); }
        });
        try (Database db = new Database("jdbc:sqlite:fake.db", "", "", 8)) {
            Connection a = db.open();
            boolean second = blocksFor(db::open, 400);
            a.close();
            return second;
        }
    }

    static class AdminListenerImpl extends java.rmi.server.UnicastRemoteObject implements AdminListener {
        final List<String> events;
        AdminListenerImpl(List<String> e) throws java.rmi.RemoteException { events = e; }
        @Override public void onEvent(String s) { events.add(s); }
    }
}
