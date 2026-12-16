package isi.share.dao;

import isi.share.model.*;
import java.util.*;
import java.util.concurrent.*;

/** Implémentations en mémoire (collections thread-safe) : repli si aucun pilote JDBC n'est présent, et tests. */
public final class MemoryDaos {
    private MemoryDaos() { }

    public static class Users implements UserDao {
        private final Map<String, UserAccount> map = new ConcurrentHashMap<>();
        @Override public void save(UserAccount u) { map.put(u.getUsername(), u); }
        @Override public Optional<UserAccount> findByUsername(String n) { return Optional.ofNullable(map.get(n)); }
        @Override public List<UserAccount> findAll() { return new ArrayList<>(map.values()); }
        @Override public int count() { return map.size(); }
    }

    public static class Messages implements MessageDao {
        private final List<Message> list = new CopyOnWriteArrayList<>();
        @Override public void save(Message m) { list.add(m); }
        @Override public List<Message> findAll() { return new ArrayList<>(list); }
        @Override public int count() { return list.size(); }
    }

    public static class Files implements FileDao {
        private final Map<String, FileInfo> map = new ConcurrentHashMap<>();
        @Override public void save(FileInfo f) { map.put(f.getName(), f); }
        @Override public Optional<FileInfo> findByName(String n) { return Optional.ofNullable(map.get(n)); }
        @Override public List<FileInfo> findAll() { return new ArrayList<>(map.values()); }
        @Override public int count() { return map.size(); }
    }
}
