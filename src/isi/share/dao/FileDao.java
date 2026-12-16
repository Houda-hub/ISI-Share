package isi.share.dao;

import isi.share.model.FileInfo;
import java.util.Optional;

public interface FileDao extends Repository<FileInfo, String> {
    Optional<FileInfo> findByName(String name);
}
