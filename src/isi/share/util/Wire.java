package isi.share.util;

import java.io.ObjectInputFilter;
import java.io.ObjectInputStream;

/**
 * Protection contre la désérialisation malveillante (JEP 290) : seules les classes du protocole
 * sont acceptées sur le réseau, avec des limites de profondeur et de taille de tableau.
 */
public final class Wire {
    private static final String PATTERN = "maxdepth=20;maxrefs=200000;maxarray=262144;"
            + "isi.share.model.*;java.lang.Object;java.lang.Enum;java.lang.String;java.lang.Number;java.lang.Long;"
            + "java.lang.Integer;java.lang.Boolean;java.time.*;java.util.ArrayList;java.util.LinkedHashMap;"
            + "java.util.HashMap;!*";

    private Wire() { }

    public static ObjectInputFilter filter() { return ObjectInputFilter.Config.createFilter(PATTERN); }

    /** Applique la liste blanche à un flux d'objets. */
    public static <T extends ObjectInputStream> T protect(T in) {
        in.setObjectInputFilter(filter());
        return in;
    }
}
