package isi.share.model;

import java.io.Serializable;
import java.time.LocalDateTime;

/** Métadonnées d'un fichier partagé. */
public class FileInfo implements Serializable {
    private static final long serialVersionUID = 1L;
    private final String name, owner;
    private final long size;
    private final LocalDateTime createdAt;

    public FileInfo(String name, String owner, long size, LocalDateTime createdAt) {
        this.name = name; this.owner = owner; this.size = size; this.createdAt = createdAt;
    }
    public String getName() { return name; }
    public String getOwner() { return owner; }
    public long getSize() { return size; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    @Override public String toString() {
        return name + " (" + (size < 1024 ? size + " o" : size / 1024 + " Ko") + ") - " + owner;
    }
}
