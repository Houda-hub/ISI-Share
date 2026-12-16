package isi.share.dao;

import java.util.List;

/** Contrat générique de persistance. */
public interface Repository<T, ID> {
    void save(T entity);
    List<T> findAll();
    int count();
}
