package dev.soulbound;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Registry of all powers. */
public final class Powers {
    private static final Map<Character, Power> ALL = new LinkedHashMap<>();

    private Powers() {}

    public static void reg(Power p) { ALL.put(p.letter, p); }

    public static Power get(char c) { return ALL.get(Character.toUpperCase(c)); }

    public static Collection<Power> all() { return ALL.values(); }

    public static void init() {
        if (!ALL.isEmpty()) return;
        PowersAM.register();
        PowersNZ.register();
    }
}
