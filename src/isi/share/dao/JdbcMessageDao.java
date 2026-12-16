package isi.share.dao;

import isi.share.model.Message;
import java.sql.*;
import java.time.*;
import java.util.*;

public class JdbcMessageDao implements MessageDao {
    private final Database db;
    public JdbcMessageDao(Database db) { this.db = db; }

    @Override public void save(Message m) {
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO message(expediteur, destinataire, contenu, type, cree_le) VALUES (?,?,?,?,?)")) {
            ps.setString(1, m.getSender()); ps.setString(2, m.getRecipient());
            ps.setString(3, m.getContent()); ps.setString(4, m.getType().name());
            ps.setLong(5, m.getTimestamp().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
            ps.executeUpdate();
        } catch (SQLException e) { throw new DaoException(e); }
    }

    @Override public List<Message> findAll() {
        List<Message> l = new ArrayList<>();
        try (Connection c = db.open(); Statement s = c.createStatement();
             ResultSet rs = s.executeQuery("SELECT * FROM message ORDER BY cree_le")) {
            while (rs.next()) {
                l.add(Message.of(Message.Type.valueOf(rs.getString("type")), rs.getString("expediteur"),
                        rs.getString("destinataire"), rs.getString("contenu"))
                        .timestamp(LocalDateTime.ofInstant(Instant.ofEpochMilli(rs.getLong("cree_le")), ZoneId.systemDefault())));
            }
        } catch (SQLException e) { throw new DaoException(e); }
        return l;
    }

    @Override public int count() {
        try (Connection c = db.open(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM message")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) { throw new DaoException(e); }
    }
}
