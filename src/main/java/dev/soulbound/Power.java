package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;

/** One of the 26 powers (A-Z). Ability 1 = normal, ability 2 = ultimate. */
public final class Power {
    @FunctionalInterface
    public interface Ability { void cast(Ctx c); }

    public final char letter;
    public final String name, hex;
    public final BossBar.Color barColor;
    public final String n1, d1, n2, d2;
    public final int cd1, cd2, ultSec;
    public final Ability a1, a2;

    public Power(char letter, String name, String hex, BossBar.Color barColor,
                 String n1, String d1, int cd1, Ability a1,
                 String n2, String d2, int cd2, int ultSec, Ability a2) {
        this.letter = letter; this.name = name; this.hex = hex; this.barColor = barColor;
        this.n1 = n1; this.d1 = d1; this.cd1 = cd1; this.a1 = a1;
        this.n2 = n2; this.d2 = d2; this.cd2 = cd2; this.ultSec = ultSec; this.a2 = a2;
    }

    public int rgb() { return Integer.parseInt(hex.substring(1), 16); }

    /** "The Aegis" -> "Aegis" (used for the blade name, e.g. "Aegis Blade"). */
    public String shortName() { return name.startsWith("The ") ? name.substring(4) : name; }

    public String key() { return String.valueOf(Character.toLowerCase(letter)); }
}
