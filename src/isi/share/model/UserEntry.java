package isi.share.model;

import java.io.Serializable;

/** Un compte et son état de présence, tel qu'envoyé aux clients dans USER_LIST. */
public record UserEntry(String name, boolean online) implements Serializable { }
