package isi.share.dao;

import isi.share.model.UserAccount;
import java.sql.*;
import java.util.*;

public class JdbcUserDao implements UserDao {
    private final Database db;
    public JdbcUserDao(Database db) { this.db = db; }

    @Override public void save(UserAccount u) {
        try (Connection c = db.open()) {
            try (PreparedStatement ps = c.prepareStatement("UPDATE utilisateur SET mot_de_passe=?, sel=?, banni=? WHERE nom=?")) {
                ps.setString(1, u.getPasswordHash()); ps.setString(2, u.getSalt());
                ps.setInt(3, u.isBanned() ? 1 : 0); ps.setString(4, u.getUsername());
                if (ps.executeUpdate() > 0) return;
            }
            try (PreparedStatement ps = c.prepareStatement("INSERT INTO utilisateur(nom, mot_de_passe, sel, banni) VALUES (?,?,?,?)")) {
                ps.setString(1, u.getUsername()); ps.setString(2, u.getPasswordHash());
                ps.setString(3, u.getSalt()); ps.setInt(4, u.isBanned() ? 1 : 0);
                ps.executeUpdate();
            }
        } catch (SQLException e) { throw new DaoException(e); }
    }

    @Override public Optional<UserAccount> findByUsername(String name) {
        try (Connection c = db.open(); PreparedStatement ps = c.prepareStatement("SELECT * FROM utilisateur WHERE nom=?")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) { return rs.next() ? Optional.of(map(rs)) : Optional.empty(); }
        } catch (SQLException e) { throw new DaoException(e); }
    }

    @Override public List<UserAccount> findAll() {
        List<UserAccount> l = new ArrayList<>();
        try (Connection c = db.open(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT * FROM utilisateur")) {
            while (rs.next()) l.add(map(rs));
        } catch (SQLException e) { throw new DaoException(e); }
        return l;
    }

    @Override public int count() {
        try (Connection c = db.open(); Statement s = c.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*) FROM utilisateur")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) { throw new DaoException(e); }
    }

    private UserAccount map(ResultSet rs) throws SQLException {
        return new UserAccount(rs.getString("nom"), rs.getString("mot_de_passe"), rs.getString("sel"), rs.getInt("banni") != 0);
    }
}
