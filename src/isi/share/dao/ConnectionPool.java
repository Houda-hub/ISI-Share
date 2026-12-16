package isi.share.dao;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Pool de connexions JDBC borné et thread-safe.
 * Un {@link Semaphore} limite le nombre de connexions simultanées, une {@link BlockingQueue} garde les
 * connexions libres. La connexion rendue à l'appelant est un proxy : {@code close()} la remet dans le pool.
 */
final class ConnectionPool {
    @FunctionalInterface
    interface Factory { Connection create() throws SQLException; }

    private final Factory factory;
    private final BlockingQueue<Connection> idle = new LinkedBlockingQueue<>();
    private final Semaphore permits;
    private final long timeoutMs;
    private final AtomicInteger created = new AtomicInteger();
    private volatile boolean closed;

    ConnectionPool(Factory factory, int size, long timeoutMs) {
        this.factory = factory;
        this.permits = new Semaphore(Math.max(1, size), true);
        this.timeoutMs = timeoutMs;
    }

    Connection borrow() throws SQLException {
        if (closed) throw new SQLException("Pool de connexions fermé");
        try {
            if (!permits.tryAcquire(timeoutMs, TimeUnit.MILLISECONDS))
                throw new SQLException("Aucune connexion disponible (pool épuisé)");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SQLException("Attente de connexion interrompue", e);
        }
        try {
            Connection physical = idle.poll();
            while (physical != null && !usable(physical)) {
                closeQuietly(physical);
                physical = idle.poll();
            }
            if (physical == null) {
                physical = factory.create();
                created.incrementAndGet();
            }
            return wrap(physical);
        } catch (SQLException | RuntimeException e) {
            permits.release();
            throw e;
        }
    }

    /** Nombre de connexions physiques ouvertes depuis la création du pool. */
    int createdCount() { return created.get(); }

    void close() {
        closed = true;
        Connection c;
        while ((c = idle.poll()) != null) closeQuietly(c);
    }

    private static boolean usable(Connection c) {
        try { return !c.isClosed() && c.isValid(2); }
        catch (SQLException e) { return false; }
    }

    private static void closeQuietly(Connection c) {
        try { c.close(); } catch (SQLException ignored) { }
    }

    private Connection wrap(Connection physical) {
        AtomicBoolean returned = new AtomicBoolean();
        return (Connection) Proxy.newProxyInstance(Connection.class.getClassLoader(), new Class<?>[]{Connection.class},
            (proxy, method, args) -> {
                switch (method.getName()) {
                    case "close":
                        if (returned.compareAndSet(false, true)) giveBack(physical);
                        return null;
                    case "isClosed":
                        return returned.get() || physical.isClosed();
                    case "equals":
                        return proxy == args[0];
                    case "hashCode":
                        return System.identityHashCode(proxy);
                    case "toString":
                        return "ConnexionDuPool[" + physical + "]";
                    default:
                        if (returned.get()) throw new SQLException("Connexion déjà rendue au pool");
                        try { return method.invoke(physical, args); }
                        catch (InvocationTargetException e) { throw e.getCause(); }
                }
            });
    }

    private void giveBack(Connection physical) {
        try {
            if (!physical.getAutoCommit()) {      // transaction oubliée : on annule et on remet l'état par défaut
                physical.rollback();
                physical.setAutoCommit(true);
            }
            if (closed) closeQuietly(physical); else idle.offer(physical);
        } catch (SQLException e) {
            closeQuietly(physical);
        } finally {
            permits.release();
        }
    }
}
