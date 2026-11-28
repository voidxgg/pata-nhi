package dev.soulbound;

/** Persistent per-player data. */
public final class PData {
    public static final int KEY_SHIFT_F = 1, KEY_SHIFT_RIGHT = 2, KEY_SHIFT_R = 3;

    public char letter = 0;       // 0 = no power
    public int halves = 2;        // soul in half-units: 2 = 1 soul (tier 1) ... 6 = 3 souls (tier 3)
    public boolean bound = false; // relic bound into a netherite sword (unlocks ultimate)
    public boolean nocd = false;  // admin: no cooldowns
    public String name = "";
    public int keyNormal = KEY_SHIFT_RIGHT;
    public int keyUltimate = KEY_SHIFT_F;

    public int tier() { return Math.max(1, Math.min(3, halves / 2)); }

    public double souls() { return halves / 2.0; }

    public String soulText() {
        return (halves % 2 == 0) ? String.valueOf(halves / 2) : (halves / 2) + ".5";
    }

    public static String keyName(int k) {
        return switch (k) {
            case KEY_SHIFT_F -> "Shift + F";
            case KEY_SHIFT_RIGHT -> "Shift + Right-Click";
            case KEY_SHIFT_R -> "Shift + R";
            default -> "?";
        };
    }
}
