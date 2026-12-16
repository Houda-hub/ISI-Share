package isi.share.client;

import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Optional;

/** Découverte automatique du serveur par UDP (broadcast + localhost). */
public final class ServerDiscovery {
    private ServerDiscovery() { }

    /** @return adresse du serveur TCP (hôte, port) si un serveur répond. */
    public static Optional<InetSocketAddress> find(int udpPort, int timeoutMs) {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            s.setSoTimeout(timeoutMs);
            byte[] req = "ISI_DISCOVER".getBytes(StandardCharsets.UTF_8);
            for (String target : new String[]{"127.0.0.1", "255.255.255.255"}) {
                try { s.send(new DatagramPacket(req, req.length, InetAddress.getByName(target), udpPort)); }
                catch (Exception ignored) { }
            }
            byte[] buf = new byte[256];
            DatagramPacket p = new DatagramPacket(buf, buf.length);
            s.receive(p);
            String[] parts = new String(p.getData(), 0, p.getLength(), StandardCharsets.UTF_8).split(";");
            if (parts.length == 2 && parts[0].equals("ISI_SERVER"))
                return Optional.of(new InetSocketAddress(p.getAddress(), Integer.parseInt(parts[1])));
        } catch (Exception ignored) { }
        return Optional.empty();
    }
}
