package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.WeatherType;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tracks active ultimates: announcement, boss bars, sky/fog tint (mixed when several are active), cleanup. */
public final class Ultimates {

    public static final class Active {
        public final UUID owner;
        public final Player p;
        public final Power pw;
        public final int total;           // duration in ticks
        public int color;                 // rgb, may be changed by the power (X-Factor cycles it)
        public boolean ended = false;
        public int elapsed = 0;
        public final List<BukkitTask> tasks = new ArrayList<>();
        public final List<Runnable> ends = new ArrayList<>();
        public final List<Entity> ents = new ArrayList<>();
        /** Optional: runs when the owner right-clicks (not sneaking) while holding a soulbound item. */
        public Runnable onUse;
        /** Optional: runs when the owner left-clicks (swings) while holding a soulbound item. */
        public Runnable onLeft;
        /** Optional: runs when the owner lands a melee hit on a living entity. */
        public java.util.function.Consumer<org.bukkit.entity.LivingEntity> onHit;
        BossBar bar;
        BukkitTask timer;

        Active(Player p, Power pw, int total) {
            this.owner = p.getUniqueId(); this.p = p; this.pw = pw; this.total = total; this.color = pw.rgb();
        }
    }

    private final Soulbound pl;
    private final Map<UUID, Active> act = new HashMap<>();
    private final Set<UUID> skyOn = new HashSet<>();
    private BukkitTask skyTask;
    private long announceUntil = 0;

    public Ultimates(Soulbound pl) { this.pl = pl; }

    public boolean isActive(UUID id) { return act.containsKey(id); }

    public Active get(UUID id) { return act.get(id); }

    public boolean anyActive() { return !act.isEmpty(); }

    // ------------------------------------------------------------------ begin
    public void begin(Ctx c) {
        Player p = c.p;
        Power pw = c.pw;
        end(p.getUniqueId());
        int minT = pl.getConfig().getInt("ultimate-min-seconds", 60) * 20;
        int maxT = Math.max(minT, pl.getConfig().getInt("ultimate-max-seconds", 300) * 20);
        int total = (int) Math.max(minT, Math.min(maxT, Math.round(pw.ultSec * 20 * c.dur)));
        final Active a = new Active(p, pw, total);
        c.ult = a;
        act.put(p.getUniqueId(), a);

        TextColor tc = TextColor.color(pw.rgb());
        Component name = Component.text(p.getName(), tc, TextDecoration.BOLD)
                .append(Component.text(" » ", NamedTextColor.GRAY))
                .append(Component.text(pw.n2.toUpperCase(), tc, TextDecoration.BOLD));
        a.bar = BossBar.bossBar(name, 1f, pw.barColor, BossBar.Overlay.PROGRESS);
        for (Player o : Bukkit.getOnlinePlayers()) o.showBossBar(a.bar);

        announce(a);

        a.timer = new BukkitRunnable() {
            @Override public void run() {
                a.elapsed += 5;
                if (a.elapsed % 40 == 0) a.ents.removeIf(e -> !e.isValid());
                if (!p.isOnline() || p.isDead() || a.elapsed >= a.total) { end(a.owner); return; }
                a.bar.progress(Math.max(0f, 1f - a.elapsed / (float) a.total));
            }
        }.runTaskTimer(pl, 5L, 5L);

        startSky();

        try {
            pw.a2.cast(c);
        } catch (Throwable t) {
            pl.getLogger().warning("Ultimate error (" + pw.name + "): " + t);
            t.printStackTrace();
            end(a.owner);
        }
    }

    private void announce(Active a) {
        TextColor tc = TextColor.color(a.pw.rgb());
        Title title = Title.title(
                Component.text(a.p.getName(), tc, TextDecoration.BOLD)
                        .append(Component.text(" has unleashed ultimate", NamedTextColor.WHITE, TextDecoration.BOLD)),
                Component.empty(),
                Title.Times.times(Duration.ofMillis(100), Duration.ofMillis(2800), Duration.ofMillis(600)));
        Component chat = Component.text("⚡ ", NamedTextColor.GOLD)
                .append(Component.text(a.p.getName(), tc, TextDecoration.BOLD))
                .append(Component.text(" unleashed ", NamedTextColor.GRAY))
                .append(Component.text(a.pw.n2, tc, TextDecoration.BOLD))
                .append(Component.text(" [" + a.pw.letter + "] " + a.pw.name, NamedTextColor.DARK_GRAY));
        announceUntil = System.currentTimeMillis() + 3700;
        for (Player o : Bukkit.getOnlinePlayers()) {
            o.showTitle(title);
            o.sendMessage(chat);
            // everyone hears the END portal opening
            o.playSound(o.getLocation(), "minecraft:block.end_portal.spawn", 1.0f, 1.0f);
            o.playSound(o.getLocation(), "minecraft:entity.lightning_bolt.thunder", 1.0f, 0.5f);
        }
        pl.sfx(a.p.getLocation(), "ultimate", "minecraft:entity.ender_dragon.growl", 2f, 0.8f);
    }

    // ------------------------------------------------------------------ end
    public void end(UUID id) {
        Active a = act.remove(id);
        if (a == null || a.ended) return;
        a.ended = true;
        if (a.timer != null) a.timer.cancel();
        for (BukkitTask t : a.tasks) t.cancel();
        for (Runnable r : a.ends) {
            try { r.run(); } catch (Throwable ex) { pl.getLogger().warning("Ultimate cleanup error: " + ex); }
        }
        for (Entity e : a.ents) Fx.rm(e);
        if (a.bar != null) for (Player o : Bukkit.getOnlinePlayers()) o.hideBossBar(a.bar);
        if (a.p.isOnline()) a.p.getWorld().playSound(a.p.getLocation(), "minecraft:block.beacon.deactivate", 1.5f, 0.6f);
        if (act.isEmpty()) stopSky();
    }

    public void endAll() {
        for (UUID id : new ArrayList<>(act.keySet())) end(id);
        stopSky();
    }

    /** Show the boss bars of ultimates already running to a player who just joined. */
    public void showTo(Player p) {
        for (Active a : act.values()) if (a.bar != null) p.showBossBar(a.bar);
    }

    // ------------------------------------------------------------------ sky / fog tint
    private void startSky() {
        if (skyTask != null) return;
        skyTask = new BukkitRunnable() {
            @Override public void run() { skyTick(); }
        }.runTaskTimer(pl, 0L, 10L);
    }

    private void stopSky() {
        if (skyTask != null) { skyTask.cancel(); skyTask = null; }
        for (UUID id : new ArrayList<>(skyOn)) {
            Player o = Bukkit.getPlayer(id);
            if (o != null) {
                o.resetPlayerWeather();
                o.clearTitle();
            }
        }
        skyOn.clear();
    }

    /** Average of all active ultimate colours: two ultimates at once = mixed sky. */
    public int mixedColor() {
        if (act.isEmpty()) return 0x000000;
        long r = 0, g = 0, b = 0;
        for (Active a : act.values()) {
            r += (a.color >> 16) & 255; g += (a.color >> 8) & 255; b += a.color & 255;
        }
        int n = act.size();
        return (int) (((r / n) << 16) | ((g / n) << 8) | (b / n));
    }

    private void skyTick() {
        if (act.isEmpty()) { stopSky(); return; }
        boolean skyOnCfg = pl.getConfig().getBoolean("sky.enabled", true);
        boolean rain = pl.getConfig().getBoolean("sky.rain", true);
        String strength = pl.getConfig().getString("sky.overlay-strength", "light").toLowerCase();
        boolean overlay = pl.getConfig().getBoolean("sky.overlay", true) && !strength.equals("off")
                && System.currentTimeMillis() > announceUntil;
        String glyph = strength.equals("strong") ? "\uE000" : strength.equals("medium") ? "\uE001" : "\uE002";
        int mix = mixedColor();
        Title tint = Title.title(
                Component.text(glyph).font(Key.key("soulbound", "overlay")).color(TextColor.color(mix)),
                Component.empty(),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ofMillis(300)));
        for (Player o : Bukkit.getOnlinePlayers()) {
            if (skyOnCfg && skyOn.add(o.getUniqueId())) {
                if (rain) o.setPlayerWeather(WeatherType.DOWNFALL);
            }
            if (overlay) o.showTitle(tint);
        }
    }
}
