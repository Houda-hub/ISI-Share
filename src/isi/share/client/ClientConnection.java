package isi.share.client;

import isi.share.model.Message;
import isi.share.model.Message.Type;
import isi.share.util.Wire;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;

/** Connexion TCP au serveur + écoute UDP des notifications de présence. */
public class ClientConnection implements Closeable {
    public interface Listener {
        void onMessage(Message m);
        void onPresence(String user, String status);
        void onDisconnected();
    }

    private final Socket socket;
    private final ObjectOutputStream out;
    private final ObjectInputStream in;
    private final DatagramSocket udp;
    private volatile boolean closed;

    public ClientConnection(String host, int port) throws IOException {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 4000);
        out = new ObjectOutputStream(socket.getOutputStream());
        out.flush();
        in = Wire.protect(new ObjectInputStream(socket.getInputStream()));
        udp = new DatagramSocket();
    }

    public synchronized void send(Message m) throws IOException {
        out.writeObject(m);
        out.flush();
        out.reset();
    }

    private Message call(Message m) throws IOException {
        send(m);
        try { return (Message) in.readObject(); }
        catch (ClassNotFoundException e) { throw new IOException(e); }
    }

    /** @return la réponse du serveur (OK ou ERROR). */
    public Message register(String user, String password) throws IOException {
        return call(Message.of(Type.REGISTER, user, null, password));
    }

    public Message login(String user, String password) throws IOException {
        return call(Message.of(Type.LOGIN, user, null, password).udpPort(udp.getLocalPort()));
    }

    /** À appeler après un login réussi : démarre les threads de lecture TCP et UDP. */
    public void startListening(Listener l) {
        Thread tcpReader = new Thread(() -> {
            try {
                while (!closed) l.onMessage((Message) in.readObject());
            } catch (IOException | ClassNotFoundException e) {
                if (!closed) l.onDisconnected();
            }
        }, "tcp-reader");
        Thread udpReader = new Thread(() -> {
            byte[] buf = new byte[512];
            while (!closed) {
                try {
                    DatagramPacket p = new DatagramPacket(buf, buf.length);
                    udp.receive(p);
                    String[] parts = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split(";");
                    if (parts.length == 3 && parts[0].equals("PRESENCE")) l.onPresence(parts[1], parts[2]);
                } catch (IOException e) { return; }
            }
        }, "udp-reader");
        tcpReader.setDaemon(true);
        udpReader.setDaemon(true);
        tcpReader.start();
        udpReader.start();
    }

    @Override public void close() {
        closed = true;
        try { if (!socket.isClosed()) send(new Message(Type.LOGOUT)); } catch (IOException ignored) { }
        udp.close();
        try { socket.close(); } catch (IOException ignored) { }
    }
}
