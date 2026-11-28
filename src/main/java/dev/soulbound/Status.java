package dev.soulbound;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Tiny timed-flag system used by abilities (damage modifiers, immunity, etc). */
public final class Status {
    private final Map<UUID, Map<String, double[]>> map = new HashMap<>();

    public void set(UUID id, String key, int ticks, double value) {
        map.computeIfAbsent(id, k -> new HashMap<>())
           .put(key, new double[]{System.currentTimeMillis() + ticks * 50L, value});
    }

    public boolean has(UUID id, String key) {
        Map<String, double[]> m = map.get(id);
        if (m == null) return false;
        double[] v = m.get(key);
        if (v == null) return false;
        if (v[0] < System.currentTimeMillis()) { m.remove(key); return false; }
        return true;
    }

    public double get(UUID id, String key, double def) {
        return has(id, key) ? map.get(id).get(key)[1] : def;
    }

    public void remove(UUID id, String key) {
        Map<String, double[]> m = map.get(id);
        if (m != null) m.remove(key);
    }

    public void clear(UUID id) { map.remove(id); }
}
