package isi.share.rmi;

import java.io.Serializable;

/** État d'un compte vu par l'administrateur (transmis par RMI). */
public record AdminUserInfo(String name, boolean online, boolean banned) implements Serializable { }
