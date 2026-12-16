package isi.share.server;

import isi.share.dao.Daos;
import isi.share.dao.FileDao;
import isi.share.model.Message;
import isi.share.model.Message.Type;
import isi.share.model.UserEntry;
import isi.share.rmi.AdminUserInfo;
import isi.share.rmi.AdminService;
import isi.share.rmi.AdminServiceImpl;
import isi.share.rmi.ServerStats;
import isi.share.util.Config;
import isi.share.util.Log;

import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.rmi.NoSuchObjectException;
import java.rmi.registry.LocateRegistry;
import java.rmi.registry.Registry;
import java.rmi.server.UnicastRemoteObject;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

/**
 * Serveur ISI-Share : TCP (chat + fichiers), UDP (découverte + présence), RMI (administration).
 */
public class ChatServer {
    public static final String DISCOVER = "ISI_DISCOVER";

    private final Config cfg;
    private final Daos daos;
    private final AuthService auth;
    private final HistoryService history;
    private final FileStorage storage;
    private final Map<String, ClientHandler> online = new ConcurrentHashMap<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Instant startedAt = Instant.now();

    private ServerSocket tcp;
    private DatagramSocket udp;
    private Registry registry;
    private AdminServiceImpl admin;
    private volatile boolean running;

    public ChatServer(Config cfg) throws IOException {
        this.cfg = cfg;
        Log.setFile(cfg.get("log.file"));
        this.daos = Daos.create(cfg);
        this.auth = new AuthService(daos.users);
        this.history = new HistoryService(daos.messages);
        this.storage = new FileStorage(cfg.get("storage.dir"));
    }

    public void start() throws IOException {
        running = true;
        tcp = new ServerSocket(cfg.getInt("tcp.port"));
        udp = new DatagramSocket(cfg.getInt("udp.port"));
        pool.submit(this::acceptLoop);
        pool.submit(this::discoveryLoop);
        admin = new AdminServiceImpl(this);
        registry = LocateRegistry.createRegistry(cfg.getInt("rmi.port"));
        registry.rebind(AdminService.NAME, admin);
        Log.info("Serveur démarré : TCP " + tcp.getLocalPort() + ", UDP " + udp.getLocalPort() + ", RMI " + cfg.getInt("rmi.port"));
    }

    public void stop() {
        running = false;
        online.values().forEach(ClientHandler::close);
        try { tcp.close(); } catch (IOException ignored) { }
        udp.close();
        try {
            registry.unbind(AdminService.NAME);
            UnicastRemoteObject.unexportObject(admin, true);
            UnicastRemoteObject.unexportObject(registry, true);
        } catch (Exception ignored) { }
        pool.shutdownNow();
        daos.close();
        Log.info("Serveur arrêté");
    }

    // ---------- boucles réseau ----------
    private void acceptLoop() {
        while (running) {
            try { pool.submit(new ClientHandler(this, tcp.accept())); }
            catch (IOException e) { if (running) Log.error("accept : " + e); }
        }
    }

    /** UDP : répond aux requêtes de découverte "ISI_DISCOVER" par "ISI_SERVER;portTCP". */
    private void discoveryLoop() {
        byte[] buf = new byte[256];
        while (running) {
            try {
                DatagramPacket p = new DatagramPacket(buf, buf.length);
                udp.receive(p);
                if (DISCOVER.equals(new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8))) {
                    byte[] r = ("ISI_SERVER;" + tcp.getLocalPort()).getBytes(StandardCharsets.UTF_8);
                    udp.send(new DatagramPacket(r, r.length, p.getAddress(), p.getPort()));
                }
            } catch (IOException e) { if (running) Log.error("udp : " + e); }
        }
    }

    /** UDP : notifie les clients de l'arrivée / du départ d'un utilisateur. */
    private void notifyPresence(String user, String status) {
        if (!running) return;   // arrêt en cours : plus de notification
        byte[] b = ("PRESENCE;" + user + ";" + status).getBytes(StandardCharsets.UTF_8);
        online.values().stream().filter(h -> h.isReady() && h.udpPort() > 0).forEach(h -> {
            try { udp.send(new DatagramPacket(b, b.length, h.address(), h.udpPort())); }
            catch (IOException e) { Log.error("présence UDP : " + e); }
        });
    }

    // ---------- gestion des clients ----------
    boolean tryRegister(ClientHandler h) { return online.putIfAbsent(h.username(), h) == null; }

    void userJoined(ClientHandler h) {
        Log.info(h.username() + " connecté (" + h.address().getHostAddress() + ")");
        broadcastSystem(h.username() + " a rejoint le chat");
        broadcastUserList();
        notifyPresence(h.username(), "ONLINE");
        admin.fire(h.username() + " s'est connecté");
    }

    void userLeft(ClientHandler h) {
        if (!online.remove(h.username(), h)) return;
        Log.info(h.username() + " déconnecté");
        broadcastSystem(h.username() + " a quitté le chat");
        broadcastUserList();
        notifyPresence(h.username(), "OFFLINE");
        admin.fire(h.username() + " s'est déconnecté");
    }

    public void broadcast(Message m) { online.values().stream().filter(ClientHandler::isReady).forEach(h -> h.send(m)); }

    public void broadcastSystem(String text) { broadcast(Message.of(Type.SYSTEM, "serveur", null, text)); }

    private void broadcastUserList() { broadcast(new Message(Type.USER_LIST).payload(new ArrayList<>(userEntries()))); }

    /** Tous les comptes avec leur présence (en ligne d'abord, puis ordre alphabétique). */
    public List<UserEntry> userEntries() {
        Set<String> on = new HashSet<>(onlineUsers());
        return daos.users.findAll().stream()
                .map(u -> new UserEntry(u.getUsername(), on.contains(u.getUsername())))
                .sorted(Comparator.comparing((UserEntry e) -> !e.online()).thenComparing(UserEntry::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** Un nouveau compte vient d'être créé : tout le monde met à jour sa liste de contacts. */
    void userRegistered() { broadcastUserList(); }

    /** Transmet "est en train d'écrire" : au destinataire, ou à tous les autres si c'est le salon public. */
    void typing(String from, String to) {
        Message m = Message.of(Type.TYPING, from, to, "");
        if (to == null) online.values().stream().filter(h -> h.isReady() && !from.equals(h.username())).forEach(h -> h.send(m));
        else sendTo(to, m);
    }

    public boolean sendTo(String user, Message m) {
        ClientHandler h = online.get(user);
        if (h == null || !h.isReady()) return false;
        h.send(m);
        return true;
    }

    void store(Message m) { daos.messages.save(m); }

    // ---------- API d'administration (appelée via RMI) ----------
    public List<String> onlineUsers() {
        return online.values().stream().filter(ClientHandler::isReady).map(ClientHandler::username).sorted().toList();
    }

    public boolean ban(String user, boolean banned) {
        if (!auth.setBanned(user, banned)) return false;
        if (banned) {
            ClientHandler h = online.get(user);
            if (h != null) { h.send(Message.of(Type.SYSTEM, "serveur", null, "Vous avez été banni par l'administrateur")); h.close(); }
        }
        Log.info(user + (banned ? " banni" : " débanni"));
        admin.fire(user + (banned ? " a été banni" : " a été débanni"));
        return true;
    }

    public boolean kick(String user) {
        ClientHandler h = online.get(user);
        if (h == null) return false;
        h.send(Message.of(Type.SYSTEM, "serveur", null, "Vous avez été déconnecté par l'administrateur"));
        h.close();
        Log.info(user + " déconnecté par l'administrateur");
        return true;
    }

    public List<AdminUserInfo> adminUsers() {
        Set<String> on = new HashSet<>(onlineUsers());
        return daos.users.findAll().stream()
                .map(u -> new AdminUserInfo(u.getUsername(), on.contains(u.getUsername()), u.isBanned()))
                .sorted(Comparator.comparing((AdminUserInfo u) -> !u.online()).thenComparing(AdminUserInfo::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    public ServerStats stats() {
        return new ServerStats(onlineUsers().size(), daos.users.count(), daos.messages.count(), daos.files.count(),
                Duration.between(startedAt, Instant.now()).toSeconds(), history.topSenders(5));
    }

    // ---------- accès pour les handlers ----------
    AuthService auth() { return auth; }
    HistoryService history() { return history; }
    FileStorage storage() { return storage; }
    FileDao files() { return daos.files; }
    public ExecutorService pool() { return pool; }
    long maxFileBytes() { return cfg.getInt("max.file.mb") * 1024L * 1024L; }

    public static void main(String[] args) throws Exception {
        Config cfg = Config.load(args.length > 0 ? args[0] : "config.properties");
        try {
            ChatServer s = new ChatServer(cfg);
            s.start();
            Runtime.getRuntime().addShutdownHook(new Thread(s::stop));
        } catch (IllegalStateException e) {                    // base de données inaccessible : message clair, pas de pile d'erreurs
            Log.error(e.getMessage());
            System.exit(1);
        } catch (java.net.BindException e) {
            Log.error("Port déjà utilisé (" + e.getMessage() + ") : un autre serveur tourne-t-il déjà ? Sinon changez tcp.port / udp.port dans config.properties.");
            System.exit(1);
        }
    }
}
