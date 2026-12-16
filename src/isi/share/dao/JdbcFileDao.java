package isi.share.dao;

import isi.share.model.FileInfo;
import java.sql.*;
import java.time.*;
import java.util.*;

public class JdbcFileDao implements FileDao {
    private final Database db;
    public JdbcFileDao(Database db) { this.db = db; }

    @Override public void save(FileInfo f) {
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement(
                "INSERT INTO fichier(nom, proprietaire, taille, cree_le) VALUES (?,?,?,?)")) {
            ps.setString(1, f.getName()); ps.setString(2, f.getOwner()); ps.setLong(3, f.getSize());
            ps.setLong(4, f.getCreatedAt().atZone(ZoneId.systemDefault()).toInstant().toEpochMilli());
            ps.executeUpdate();
        } catch (SQLException e) { throw new DaoException(e); }
    }

    @Override public Optional<FileInfo> findByName(String name) {
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement("SELECT * FROM fichier WHERE nom=?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(map(rs)) : Optional.empty(); }
        } catch (SQLException e) { throw new DaoException(e); }
    }

    @Override public List<FileInfo> findAll() {
        List<FileInfo> l = new ArrayList<>();
        try (Connection c = db.open(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM fichier ORDER BY cree_le")) {
            while (rs.next()) l.add(map(rs));
        } catch (SQLException e) { throw new DaoException(e); }
        return l;
    }

    @Override public int count() {
        try (Connection c = db.open(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM fichier")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) { throw new DaoException(e); }
    }

    private FileInfo map(ResultSet rs) throws SQLException {
        return new FileInfo(rs.getString("nom"), rs.getString("proprietaire"), rs.getLong("taille"),
                LocalDateTime.ofInstant(Instant.ofEpochMilli(rs.getLong("cree_le")), ZoneId.systemDefault()));
    }
}
