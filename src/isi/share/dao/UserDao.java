package isi.share.dao;

import isi.share.model.UserAccount;
import java.util.Optional;

public interface UserDao extends Repository<UserAccount, String> {
    Optional<UserAccount> findByUsername(String username);
}
