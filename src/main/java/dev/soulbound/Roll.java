package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.time.Duration;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** The Awakening: GUI with three "?" and the slot-machine roll (floating sigil + A-Z letter ring). */
public final class Roll {

    public static final class Holder implements InventoryHolder {
        public Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    public static final int[] PICK_SLOTS = {11, 13, 15};

    private final Soulbound pl;
    private final MiniMessage mm = MiniMessage.miniMessage();
    private final Set<UUID> pending = new HashSet<>();
    private final Set<UUID> rolling = new HashSet<>();

    public Roll(Soulbound pl) { this.pl = pl; }

    public boolean isRolling(UUID id) { return rolling.contains(id); }
    public boolean isPending(UUID id) { return pending.contains(id); }
    public void clearPending(UUID id) { pending.remove(id); }

    // ------------------------------------------------------------------ GUI
    public void openGui(Player p) {
        pending.add(p.getUniqueId());
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 27,
                mm.deserialize("<gradient:#b388ff:#00e5ff><bold>Awaken Your Powers...</bold></gradient>"));
        h.inv = inv;
        ItemStack black = pl.items.pane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack purple = pl.items.pane(Material.PURPLE_STAINED_GLASS_PANE);
        ItemStack cyan = pl.items.pane(Material.CYAN_STAINED_GLASS_PANE);
        for (int i = 0; i < 27; i++) {
            boolean edge = i < 9 || i >= 18 || i % 9 == 0 || i % 9 == 8;
            if (edge) inv.setItem(i, i % 2 == 0 ? purple : black);
            else inv.setItem(i, i % 2 == 0 ? cyan : black);
        }
        for (int s : PICK_SLOTS) inv.setItem(s, pl.items.question());
        p.openInventory(inv);
        p.playSound(p.getLocation(), "minecraft:block.portal.trigger", 0.6f, 1.6f);
    }

    public boolean isPickSlot(int slot) {
        for (int s : PICK_SLOTS) if (s == slot) return true;
        return false;
    }

    public void choose(Player p) {
        if (!pending.remove(p.getUniqueId())) return;
        p.closeInventory();
        start(p, null);
    }

    // ------------------------------------------------------------------ start
    public void start(Player p, Character forced) {
        final UUID id = p.getUniqueId();
        if (rolling.contains(id)) return;
        PData d = pl.data(p);
        if (d.letter != 0) pl.releasePower(p);

        Character pick;
        if (forced != null && pl.claimedBy(forced) == null) pick = Character.toUpperCase(forced);
        else pick = pl.pickFree();
        if (pick == null) {
            p.sendMessage(Component.text("Every power (A-Z) is already claimed. Wait for one to be released.", NamedTextColor.RED));
            return;
        }
        final char k = pick;
        d.letter = k;
        d.halves = 2;
        d.bound = false;
        pl.claim(k, id);
        pl.awaken.remove(id);
        pl.save();
        rolling.add(id);
        pl.status.set(id, "nodmg", 260, 1);
        animate(p, k);
    }

    // ------------------------------------------------------------------ animation
    private void animate(final Player p, final char k) {
        final UUID id = p.getUniqueId();
        final World w = p.getWorld();
        final Location base = p.getLocation().clone();
        final Location center = base.clone().add(0, 1.3, 0);
        final double yaw = Math.toRadians(base.getYaw());
        final double fx = -Math.sin(yaw), fz = Math.cos(yaw);   // forward
        final double lx = Math.cos(yaw), lz = Math.sin(yaw);    // left
        final int N = 26;
        final double step = Math.PI * 2 / N;
        final int kIdx = k - 'A';
        final int T = 150;
        final double S = 9 * Math.PI;
        final double R = 3.2;
        final Power finalPower = Powers.get(k);

        final TextDisplay[] letters = new TextDisplay[N];
        for (int i = 0; i < N; i++) {
            final char ch = (char) ('A' + i);
            final Power lp = Powers.get(ch);
            letters[i] = w.spawn(center, TextDisplay.class, td -> {
                td.text(Component.text(String.valueOf(ch), TextColor.color(lp.rgb()), TextDecoration.BOLD));
                td.setBillboard(Display.Billboard.CENTER);
                td.setBrightness(new Display.Brightness(15, 15));
                td.setBackgroundColor(Color.fromARGB(0, 0, 0, 0));
                td.setDefaultBackground(false);
                td.setShadowed(true);
                td.setSeeThrough(false);
                td.setPersistent(false);
                td.addScoreboardTag(Fx.TAG);
                td.setViewRange(1.5f);
            });
        }
        final ItemDisplay head = Fx.item(center.clone().add(0, 1.4, 0), pl.items.relicModel('A'), 1.6f);

        new BukkitRunnable() {
            int t = 0;
            int lastIdx = -1;
            int lastSound = -10;
            float spin = 0f;

            private void cleanup() {
                for (TextDisplay td : letters) Fx.rm(td);
                Fx.rm(head);
                rolling.remove(id);
                cancel();
            }

            @Override public void run() {
                if (!p.isOnline() || p.isDead()) { cleanup(); return; }

                if (t < T) {
                    double u = t / (double) T;
                    double off = S * Math.pow(1 - u, 3);
                    for (int i = 0; i < N; i++) {
                        double a = (i - kIdx) * step + off;
                        double x = center.getX() + R * (fx * Math.cos(a) + lx * Math.sin(a));
                        double z = center.getZ() + R * (fz * Math.cos(a) + lz * Math.sin(a));
                        double y = center.getY() + 0.25 * Math.sin(a * 2 + t * 0.15);
                        TextDisplay td = letters[i];
                        td.teleport(new Location(w, x, y, z));
                        double cs = Math.max(0, Math.cos(a));
                        float sc = (float) (1.2 + 2.2 * cs * cs * cs);
                        td.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                                new Vector3f(sc, sc, sc), new Quaternionf()));
                    }
                    int idx = (int) (((kIdx - Math.round(off / step)) % N + N) % N);
                    spin += 6f + 44f * (float) ((1 - u) * (1 - u));
                    Location hl = center.clone().add(0, 1.4 + 0.08 * Math.sin(t * 0.3), 0);
                    hl.setYaw(spin % 360f);
                    head.teleport(hl);
                    if (idx != lastIdx) {
                        lastIdx = idx;
                        head.setItemStack(pl.items.relicModel((char) ('A' + idx)));
                        if (t - lastSound >= 2) {
                            lastSound = t;
                            pl.sfx(p.getLocation(), "roll_tick", "minecraft:block.note_block.chime", 0.8f, 0.7f + (float) u * 1.3f);
                        }
                    }
                    Color cc = Color.fromRGB(Powers.get((char) ('A' + idx)).rgb());
                    if (t % 2 == 0) Fx.ring(base.clone().add(0, 0.15, 0), 1.6, 26, cc, 1.5f);
                    if (t % 4 == 0) Fx.helix(base.clone().add(0, 0.0, 0), 1.0, 2.8, 2, 28, cc);
                } else if (t == T) {
                    for (int i = 0; i < N; i++) if (i != kIdx) Fx.rm(letters[i]);
                    TextDisplay win = letters[kIdx];
                    win.teleport(center.clone().add(fx * R, 0.3, fz * R));
                    win.setInterpolationDelay(0);
                    win.setInterpolationDuration(10);
                    win.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                            new Vector3f(5f, 5f, 5f), new Quaternionf()));
                    head.setItemStack(pl.items.relicModel(k));
                    Color fc = Color.fromRGB(finalPower.rgb());
                    Fx.burst(center, fc, 120, 1.5);
                    w.spawnParticle(Particle.TOTEM_OF_UNDYING, center, 80, 1, 1, 1, 0.4);
                    w.spawnParticle(Particle.FIREWORK, center, 60, 1.2, 1.2, 1.2, 0.2);
                    w.playSound(center, "minecraft:ui.toast.challenge_complete", 1.2f, 1.0f);
                    w.playSound(center, "minecraft:entity.player.levelup", 1.2f, 0.8f);
                    pl.sfx(center, "awaken", "minecraft:block.beacon.activate", 1.2f, 1.4f);
                    TextColor tc = TextColor.color(finalPower.rgb());
                    p.showTitle(Title.title(
                            Component.text("[" + k + "] " + finalPower.name, tc, TextDecoration.BOLD),
                            Component.text(finalPower.n1 + "  &  " + finalPower.n2, NamedTextColor.GRAY),
                            Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(3000), Duration.ofMillis(800))));
                    Bukkit.broadcast(Component.text("✦ ", NamedTextColor.GOLD)
                            .append(Component.text(p.getName(), NamedTextColor.WHITE, TextDecoration.BOLD))
                            .append(Component.text(" awakened ", NamedTextColor.GRAY))
                            .append(Component.text("[" + k + "] " + finalPower.name, tc, TextDecoration.BOLD)));
                } else if (t < T + 60) {
                    Location hl = center.clone().add(0, 1.4 + 0.15 * Math.sin(t * 0.25), 0);
                    hl.setYaw((spin + (t - T) * 8f) % 360f);
                    head.teleport(hl);
                    if (t % 4 == 0) Fx.ring(base.clone().add(0, 0.15, 0), 1.6 + (t - T) * 0.03, 30,
                            Color.fromRGB(finalPower.rgb()), 1.5f);
                } else {
                    cleanup();
                    pl.ensureItems(p);
                    pl.save();
                    return;
                }
                t++;
            }
        }.runTaskTimer(pl, 1L, 1L);
    }
}
