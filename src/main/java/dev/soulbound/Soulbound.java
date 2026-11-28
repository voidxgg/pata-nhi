package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

public final class Soulbound extends JavaPlugin {

    /** A position/health snapshot (used by C - The Chrono for Rewind). */
    public static final class Snap {
        public final Location loc;
        public final double health;
        Snap(Location loc, double health) { this.loc = loc; this.health = health; }
    }

    public Items items;
    public final Status status = new Status();
    public Ultimates ults;
    public Roll roll;
    public Abilities abilities;
    public NamespacedKey ownerKey;
    /** true while an ability is damaging something (so the "owner hit" hook does not recurse) */
    public boolean abilityDmg = false;
    /** the Awakening has been started with /awaken (persisted) */
    public boolean activated = false;

    /** uuid -> time (ms) when the Awakening GUI opens */
    public final Map<UUID, Long> awaken = new HashMap<>();
    public final Map<UUID, Deque<Snap>> history = new HashMap<>();

    private final Map<UUID, PData> players = new HashMap<>();
    private final Map<Character, UUID> claims = new HashMap<>();
    private final Random rnd = new Random();
    private File dataFile;

    // ====================================================================== lifecycle
    @Override
    public void onEnable() {
        saveDefaultConfig();
        Powers.init();
        V.init(this);
        ownerKey = new NamespacedKey(this, "owner");
        Temp.init(this);
        items = new Items(this);
        ults = new Ultimates(this);
        roll = new Roll(this);
        abilities = new Abilities(this);
        migrateOldData();
        loadData();
        cleanupFx();

        Bukkit.getPluginManager().registerEvents(new Listeners(this), this);
        Cmd cmd = new Cmd(this);
        for (String name : new String[]{"soulbound", "awaken"}) {
            PluginCommand c0 = getCommand(name);
            if (c0 != null) { c0.setExecutor(cmd); c0.setTabCompleter(cmd); }
        }
        PluginCommand pc = getCommand("powers");
        if (pc != null) { pc.setExecutor(cmd); pc.setTabCompleter(cmd); }

        Bukkit.getScheduler().runTaskTimer(this, this::hud, 4L, 4L);
        Bukkit.getScheduler().runTaskTimer(this, this::keepers, 100L, 100L);
        Bukkit.getScheduler().runTaskTimer(this, this::record, 10L, 10L);

        for (Player p : Bukkit.getOnlinePlayers()) onJoin(p);
        getLogger().info("Soulbound enabled with " + Powers.all().size() + " powers.");
    }

    @Override
    public void onDisable() {
        if (ults != null) ults.endAll();
        for (Player op : Bukkit.getOnlinePlayers()) Temp.restoreAll(op);
        Temp.restoreAllScales();
        cleanupFx();
        save();
    }

    private void cleanupFx() {
        for (World w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntities()) {
                if (e.getScoreboardTags().contains(Fx.TAG)
                        || e.getPersistentDataContainer().has(ownerKey, PersistentDataType.STRING)) {
                    e.remove();
                }
            }
        }
    }

    // ====================================================================== data
    public PData data(UUID id) { return players.computeIfAbsent(id, k -> new PData()); }
    public PData data(Player p) { return data(p.getUniqueId()); }

    public UUID claimedBy(char l) { return claims.get(Character.toUpperCase(l)); }
    public void claim(char l, UUID id) { claims.put(Character.toUpperCase(l), id); }

    public Character pickFree() {
        List<Character> free = new ArrayList<>();
        for (Power pw : Powers.all()) if (!claims.containsKey(pw.letter)) free.add(pw.letter);
        if (free.isEmpty()) return null;
        return free.get(rnd.nextInt(free.size()));
    }

    public Map<Character, UUID> claimsView() { return claims; }

    private void loadData() {
        getDataFolder().mkdirs();
        dataFile = new File(getDataFolder(), "data.yml");
        if (!dataFile.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(dataFile);
        activated = y.getBoolean("activated", false);
        ConfigurationSection sec = y.getConfigurationSection("players");
        if (sec == null) return;
        for (String k : sec.getKeys(false)) {
            try {
                UUID id = UUID.fromString(k);
                PData d = new PData();
                String l = sec.getString(k + ".letter", "");
                d.letter = l.isEmpty() ? 0 : Character.toUpperCase(l.charAt(0));
                d.halves = Math.max(2, Math.min(6, sec.getInt(k + ".halves", 2)));
                d.bound = sec.getBoolean(k + ".bound", false);
                d.nocd = sec.getBoolean(k + ".nocd", false);
                d.name = sec.getString(k + ".name", "");
                d.keyNormal = sec.getInt(k + ".key-normal", PData.KEY_SHIFT_RIGHT);
                d.keyUltimate = sec.getInt(k + ".key-ultimate", PData.KEY_SHIFT_F);
                if (d.keyNormal < 1 || d.keyNormal > 3) d.keyNormal = PData.KEY_SHIFT_RIGHT;
                if (d.keyUltimate < 1 || d.keyUltimate > 3 || d.keyUltimate == d.keyNormal) d.keyUltimate = d.keyNormal == PData.KEY_SHIFT_F ? PData.KEY_SHIFT_RIGHT : PData.KEY_SHIFT_F;
                if (d.letter != 0 && Powers.get(d.letter) == null) d.letter = 0;
                players.put(id, d);
                if (d.letter != 0) claims.put(d.letter, id);
            } catch (IllegalArgumentException ignored) {
                // bad uuid key
            }
        }
    }

    public void save() {
        if (dataFile == null) return;
        YamlConfiguration y = new YamlConfiguration();
        y.set("activated", activated);
        for (Map.Entry<UUID, PData> e : players.entrySet()) {
            PData d = e.getValue();
            String k = "players." + e.getKey();
            y.set(k + ".letter", d.letter == 0 ? "" : String.valueOf(d.letter));
            y.set(k + ".halves", d.halves);
            y.set(k + ".bound", d.bound);
            y.set(k + ".nocd", d.nocd);
            y.set(k + ".name", d.name);
            y.set(k + ".key-normal", d.keyNormal);
            y.set(k + ".key-ultimate", d.keyUltimate);
        }
        try { y.save(dataFile); } catch (IOException ex) { getLogger().warning("Could not save data.yml: " + ex); }
    }

    /** Copies data.yml from the old "Sternritter" plugin folder the first time Soulbound starts. */
    private void migrateOldData() {
        try {
            File mine = new File(getDataFolder(), "data.yml");
            File old = new File(getDataFolder().getParentFile(), "Sternritter/data.yml");
            if (!mine.exists() && old.exists()) {
                getDataFolder().mkdirs();
                java.nio.file.Files.copy(old.toPath(), mine.toPath());
                getLogger().info("Imported player data from plugins/Sternritter/data.yml");
            }
        } catch (Exception ex) {
            getLogger().warning("Could not import old data: " + ex);
        }
    }

    /** /awaken : start the Awakening for the whole server. */
    public void activate() {
        activated = true;
        save();
        long at = System.currentTimeMillis() + getConfig().getInt("awaken-delay-seconds", 60) * 1000L;
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (data(p).letter == 0 && !roll.isPending(id) && !roll.isRolling(id)) awaken.put(id, at);
            p.showTitle(net.kyori.adventure.title.Title.title(
                    Component.text("THE AWAKENING HAS BEGUN", NamedTextColor.LIGHT_PURPLE, TextDecoration.BOLD),
                    Component.text("Your soul will choose its power...", NamedTextColor.GRAY),
                    net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(300), java.time.Duration.ofMillis(3500), java.time.Duration.ofMillis(800))));
            p.playSound(p.getLocation(), "minecraft:block.end_portal.spawn", 1f, 0.8f);
            p.playSound(p.getLocation(), "minecraft:entity.wither.spawn", 0.6f, 1.4f);
        }
    }

    /** /awaken off : stop auto-awakening (existing powers keep working). */
    public void deactivate() {
        activated = false;
        awaken.clear();
        save();
    }

    // ====================================================================== helpers
    public UUID minionOwner(Entity e) {
        if (e == null) return null;
        String s = e.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (s == null) return null;
        try { return UUID.fromString(s); } catch (IllegalArgumentException ex) { return null; }
    }

    /** Play a resource-pack sound (soulbound:key) or the vanilla fallback, depending on config. */
    public void sfx(Location l, String custom, String vanilla, float vol, float pitch) {
        if (getConfig().getBoolean("custom-sounds", true)) l.getWorld().playSound(l, "soulbound:" + custom, vol, pitch);
        else l.getWorld().playSound(l, vanilla, vol, pitch);
    }

    public void heal(Player p, double amt) {
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        double max = a != null ? a.getValue() : 20.0;
        p.setHealth(Math.min(max, p.getHealth() + amt));
    }

    private static String roman(int t) { return t == 1 ? "I" : t == 2 ? "II" : "III"; }

    // ====================================================================== join / quit
    public void onJoin(Player p) {
        UUID id = p.getUniqueId();
        PData d = data(p);
        d.name = p.getName();
        Temp.restoreAll(p);
        ults.showTo(p);

        String url = getConfig().getString("resource-pack.url", "");
        String sha = getConfig().getString("resource-pack.sha1", "");
        if (url != null && !url.isEmpty()) {
            try { p.setResourcePack(url, sha == null ? "" : sha); } catch (Throwable t) { getLogger().warning("Resource pack send failed: " + t); }
        }

        if (d.letter == 0) {
            if (activated && !roll.isPending(id) && !roll.isRolling(id)) {
                awaken.put(id, System.currentTimeMillis() + getConfig().getInt("awaken-delay-seconds", 60) * 1000L);
            }
        } else {
            Bukkit.getScheduler().runTaskLater(this, () -> ensureItems(p), 10L);
        }
    }

    public void onQuit(Player p) {
        UUID id = p.getUniqueId();
        awaken.remove(id);
        roll.clearPending(id);
        Temp.restoreAll(p);
        Temp.restoreScale(p);
        ults.end(id);
        status.clear(id);
        history.remove(id);
        save();
    }

    // ====================================================================== power management
    public boolean assign(Player p, char letter) {
        char l = Character.toUpperCase(letter);
        if (Powers.get(l) == null) return false;
        UUID id = p.getUniqueId();
        UUID cur = claims.get(l);
        if (cur != null && !cur.equals(id)) return false;
        PData d = data(p);
        if (d.letter != 0 && d.letter != l) releasePower(p);
        d.letter = l;
        d.bound = false;
        d.halves = Math.max(2, d.halves);
        claims.put(l, id);
        awaken.remove(id);
        roll.clearPending(id);
        ensureItems(p);
        save();
        return true;
    }

    public void releasePower(Player p) {
        UUID id = p.getUniqueId();
        PData d = data(p);
        if (d.letter != 0) claims.remove(d.letter, id);
        d.letter = 0;
        d.bound = false;
        ults.end(id);
        status.clear(id);
        ItemStack[] inv = p.getInventory().getContents();
        for (int i = 0; i < inv.length; i++) {
            if (items.soulbound(inv[i])) p.getInventory().setItem(i, null);
        }
        save();
    }

    private void give(Player p, ItemStack it) {
        Map<Integer, ItemStack> left = p.getInventory().addItem(it);
        for (ItemStack l : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), l);
    }

    /** Make sure the player holds exactly the right soulbound item(s) for their power. */
    public void ensureItems(Player p) {
        PData d = data(p);
        if (d.letter == 0 || roll.isRolling(p.getUniqueId())) return;
        boolean hasSigil = false, hasBlade = false;
        ItemStack[] inv = p.getInventory().getContents();
        for (int i = 0; i < inv.length; i++) {
            ItemStack it = inv[i];
            if (!items.soulbound(it)) continue;
            String t = items.type(it);
            char l = items.letter(it);
            boolean sigil = "relic".equals(t);
            boolean stale = l != d.letter || (sigil && d.bound);
            boolean dup = sigil ? hasSigil : hasBlade;
            if (stale || dup) { p.getInventory().setItem(i, null); continue; }
            if (sigil) hasSigil = true; else hasBlade = true;
        }
        if (d.bound && !hasBlade) give(p, items.blade(d.letter));
        if (!d.bound && !hasSigil) give(p, items.relic(d.letter));
    }

    /** Turn the plain netherite sword in {@code slot} into the bound blade. */
    public void finishBind(Player p, int slot) {
        PData d = data(p);
        d.bound = true;
        p.getInventory().setItem(slot, items.blade(d.letter));
        Location l = p.getLocation().add(0, 1, 0);
        Power pw = Powers.get(d.letter);
        Fx.burst(l, Fx.rgb(pw.rgb()), 100, 1.0);
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, l, 60, 0.6, 0.8, 0.6, 0.3);
        p.getWorld().playSound(l, "minecraft:block.anvil.use", 1f, 1.4f);
        sfx(l, "bind", "minecraft:item.totem.use", 1f, 1.2f);
        p.sendMessage(Component.text("Your soul relic fused with the blade — ", NamedTextColor.GRAY)
                .append(Component.text(pw.n2, TextColor.color(pw.rgb()), TextDecoration.BOLD))
                .append(Component.text(" is unlocked!", NamedTextColor.GRAY)));
        save();
    }

    public void useFragment(Player p) {
        PData d = data(p);
        if (d.letter == 0) {
            p.sendActionBar(Component.text("Awaken a power first.", NamedTextColor.RED));
            return;
        }
        if (d.halves >= 6) {
            p.sendActionBar(Component.text("Your soul is already at its maximum (3 souls).", NamedTextColor.RED));
            return;
        }
        ItemStack hand = p.getInventory().getItemInMainHand();
        hand.setAmount(hand.getAmount() - 1);
        p.getInventory().setItemInMainHand(hand.getAmount() <= 0 ? null : hand);
        int before = d.tier();
        d.halves++;
        Location l = p.getLocation().add(0, 1, 0);
        p.getWorld().spawnParticle(Particle.SOUL, l, 25, 0.4, 0.6, 0.4, 0.05);
        sfx(l, "fragment", "minecraft:entity.experience_orb.pickup", 1f, 0.6f);
        if (d.tier() > before) {
            p.sendMessage(Component.text("Your soul ascends to ", NamedTextColor.GRAY)
                    .append(Component.text("Tier " + roman(d.tier()), NamedTextColor.GOLD, TextDecoration.BOLD)));
            p.getWorld().playSound(l, "minecraft:entity.player.levelup", 1f, 1f);
        }
        p.sendActionBar(Component.text("+½ Soul  (" + d.soulText() + " / 3)", NamedTextColor.AQUA));
        save();
    }

    // ====================================================================== periodic tasks
    private void keepers() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PData d = players.get(p.getUniqueId());
            if (d != null && d.letter != 0) ensureItems(p);
        }
    }

    private void record() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PData d = players.get(p.getUniqueId());
            if (d == null || d.letter != 'C') continue;
            Deque<Snap> h = history.computeIfAbsent(p.getUniqueId(), k -> new ArrayDeque<>());
            h.addLast(new Snap(p.getLocation().clone(), p.getHealth()));
            while (h.size() > 8) h.pollFirst();
        }
    }

    private void hud() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID id = p.getUniqueId();
            if (roll.isRolling(id)) continue;
            Long at = awaken.get(id);
            if (at != null) {
                long left = at - now;
                if (left <= 0) {
                    awaken.remove(id);
                    roll.openGui(p);
                    continue;
                }
                long s = left / 1000;
                p.sendActionBar(Component.text("⏳ Awakening in ", NamedTextColor.GRAY)
                        .append(Component.text(String.format("%02d:%02d", s / 60, s % 60), NamedTextColor.YELLOW, TextDecoration.BOLD)));
                continue;
            }
            PData d = players.get(id);
            if (d == null || d.letter == 0) continue;
            p.sendActionBar(hudBar(p, d));
        }
    }

    private static final TextColor DIM = TextColor.color(0x555555);
    private static final TextColor LOCKED = TextColor.color(0x3a3a3a);

    private Component slotText(Player p, PData d, Power pw, int slot) {
        int idx = pw.letter - 'A';
        String icon = String.valueOf((char) ((slot == 1 ? 0xE200 : 0xE300) + idx));
        TextColor iconColor = NamedTextColor.WHITE;
        Component label;
        if (slot == 2 && !d.bound) {
            iconColor = LOCKED;
            label = Component.text(" LOCKED", NamedTextColor.DARK_GRAY);
        } else if (slot == 2 && ults.isActive(p.getUniqueId())) {
            Ultimates.Active a = ults.get(p.getUniqueId());
            int left = a == null ? 0 : Math.max(0, (a.total - a.elapsed) / 20);
            label = Component.text(" " + (left >= 60 ? (left / 60) + ":" + String.format("%02d", left % 60) : left + "s"), NamedTextColor.GOLD, TextDecoration.BOLD);
        } else {
            long rem = d.nocd ? 0 : abilities.remaining(p.getUniqueId(), slot);
            if (rem <= 0) {
                label = Component.text(" READY", NamedTextColor.GREEN, TextDecoration.BOLD);
            } else {
                long s = rem / 1000 + 1;
                String t = s >= 60 ? (s / 60) + ":" + String.format("%02d", s % 60) : s + "s";
                iconColor = DIM;
                label = Component.text(" " + t, NamedTextColor.RED);
            }
        }
        return Component.text()
                .append(Component.text(icon).font(Key.key("soulbound", "icons")).color(iconColor))
                .append(label)
                .build();
    }

    private Component hudBar(Player p, PData d) {
        Power pw = Powers.get(d.letter);
        Component badge = getConfig().getBoolean("hud.soul-bar", true)
                ? badge(d, pw).append(Component.text("   \u2502   ", DIM))
                : Component.empty();
        return Component.text()
                .append(badge)
                .append(slotText(p, d, pw, 1))
                .append(Component.text("      ", NamedTextColor.GRAY))
                .append(slotText(p, d, pw, 2))
                .build();
    }

    /** Small tier + soul badge shown in front of the ability icons (replaces the old boss bar). */
    private Component badge(PData d, Power pw) {
        TextColor pc = TextColor.color(pw.rgb());
        StringBuilder full = new StringBuilder(), empty = new StringBuilder();
        String half = "";
        for (int i = 0; i < 3; i++) {
            if (d.halves >= (i + 1) * 2) full.append('\u25C6');
            else if (d.halves == i * 2 + 1) half = "\u25C8";
            else empty.append('\u25C7');
        }
        return Component.text("\u2726 ", pc)
                .append(Component.text("TIER " + roman(d.tier()), pc, TextDecoration.BOLD))
                .append(Component.text("  ", NamedTextColor.GRAY))
                .append(Component.text(full.toString(), NamedTextColor.AQUA))
                .append(Component.text(half, NamedTextColor.DARK_AQUA))
                .append(Component.text(empty.toString(), NamedTextColor.DARK_GRAY));
    }
}
