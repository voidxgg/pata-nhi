package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Cooldown handling + casting of ability 1 (normal) and 2 (ultimate). */
public final class Abilities {
    private final Soulbound pl;
    private final Map<UUID, long[]> cd = new HashMap<>();
    private final Map<UUID, Long> debounce = new HashMap<>();

    public Abilities(Soulbound pl) { this.pl = pl; }

    public double cdMult(int tier) {
        int i = Math.max(1, Math.min(3, tier)) - 1;
        java.util.List<Double> l = pl.getConfig().getDoubleList("tier-cooldown-multipliers");
        if (l.size() == 3) return l.get(i);
        return new double[]{1.0, 0.9, 0.8}[i];
    }

    /** milliseconds remaining for slot 1 or 2 */
    public long remaining(UUID id, int slot) {
        long[] a = cd.get(id);
        if (a == null) return 0;
        return Math.max(0, a[slot - 1] - System.currentTimeMillis());
    }

    public void clear(UUID id) { cd.remove(id); }

    public boolean cast(Player p, int slot) {
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        Long last = debounce.get(id);
        if (last != null && now - last < 250) return false;
        debounce.put(id, now);

        PData d = pl.data(p);
        if (d.letter == 0 || pl.roll.isRolling(id)) return false;
        Power pw = Powers.get(d.letter);
        if (pw == null) return false;

        if (slot == 2 && !d.bound) {
            p.sendActionBar(Component.text("Ability II is locked — bind your soul relic to a Netherite Sword.", NamedTextColor.RED));
            return false;
        }
        if (slot == 2 && pl.ults.isActive(id)) return false;

        long rem = remaining(id, slot);
        if (!d.nocd && rem > 0) {
            p.sendActionBar(Component.text("On cooldown: " + (rem / 1000 + 1) + "s", NamedTextColor.RED));
            return false;
        }

        Ctx c = new Ctx(pl, p, pw, d.tier());
        if (!d.nocd) {
            double global = pl.getConfig().getDouble(slot == 1 ? "cooldown-multiplier" : "ultimate-cooldown-multiplier", 1.0);
            long base = (slot == 1 ? pw.cd1 : pw.cd2) * 1000L;
            long ms = (long) (base * cdMult(d.tier()) * global);
            long[] a = cd.computeIfAbsent(id, k -> new long[2]);
            a[slot - 1] = now + ms;
        }
        try {
            if (slot == 1) {
                pw.a1.cast(c);
                if (c.failed) {
                    long[] arr = cd.get(id);
                    if (arr != null) arr[0] = 0;
                } else {
                    pl.sfx(p.getLocation(), "ability", "minecraft:entity.player.attack.sweep", 1f, 0.8f);
                }
            } else {
                pl.ults.begin(c);
            }
        } catch (Throwable t) {
            pl.getLogger().warning("Ability error (" + pw.name + " slot " + slot + "): " + t);
            t.printStackTrace();
        }
        return true;
    }
}
