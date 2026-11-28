package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetLivingEntityEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCreativeEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Listeners implements Listener {
    private final Soulbound pl;
    private final Map<String, Long> lastKill = new HashMap<>();
    private boolean reflecting = false;

    public Listeners(Soulbound pl) { this.pl = pl; }

    // ====================================================================== join / quit
    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> { if (p.isOnline()) pl.onJoin(p); }, 20L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { pl.onQuit(e.getPlayer()); }

    // ====================================================================== freeze while rolling / rooted
    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        boolean rolling = pl.roll.isRolling(id);
        boolean rooted = !rolling && pl.status.has(id, "rooted");
        if (!rolling && !rooted) return;
        Location f = e.getFrom(), t = e.getTo();
        if (t == null) return;
        if (rolling) {
            if (f.getX() != t.getX() || f.getY() != t.getY() || f.getZ() != t.getZ()) {
                Location n = f.clone();
                n.setYaw(t.getYaw());
                n.setPitch(t.getPitch());
                e.setTo(n);
            }
        } else if (f.getX() != t.getX() || f.getZ() != t.getZ() || t.getY() > f.getY()) {
            Location n = t.clone();
            n.setX(f.getX());
            n.setZ(f.getZ());
            if (t.getY() > f.getY()) n.setY(f.getY());
            e.setTo(n);
        }
    }

    // ====================================================================== ability input
    /** A keybind was pressed while holding one of the player's own soulbound items. */
    private void trigger(Player p, int key, ItemStack held) {
        PData d = pl.data(p);
        if (d.letter == 0 || pl.items.letter(held) != d.letter) return;
        if (key == d.keyNormal) pl.abilities.cast(p, 1);
        else if (key == d.keyUltimate) pl.abilities.cast(p, 2);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        ItemStack it = e.getItem();
        if (it == null) return;
        String type = pl.items.type(it);
        if (type == null) return;
        Player p = e.getPlayer();
        Action a = e.getAction();
        boolean right = a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK;

        if (type.equals("fragment")) {
            if (right) { e.setCancelled(true); pl.useFragment(p); }
            return;
        }
        if (type.equals("question") || type.equals("fx") || type.equals("display")) { e.setCancelled(true); return; }
        if (!type.equals("relic") && !type.equals("blade")) return;

        PData d = pl.data(p);
        if (pl.items.letter(it) != d.letter) {
            if (right) p.sendActionBar(Component.text("This item does not belong to your soul.", NamedTextColor.RED));
            return;
        }
        if (!right) {
            if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
                Ultimates.Active la = pl.ults.get(p.getUniqueId());
                if (la != null && la.onLeft != null) la.onLeft.run();
            }
            return;
        }
        if (p.isSneaking()) {
            e.setCancelled(true);
            trigger(p, PData.KEY_SHIFT_RIGHT, it);
        } else {
            Ultimates.Active act = pl.ults.get(p.getUniqueId());
            if (act != null && act.onUse != null) {
                e.setCancelled(true);
                act.onUse.run();
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        ItemStack held = e.getOffHandItem(); // item that was in the main hand
        ItemStack coming = e.getMainHandItem();
        boolean heldBound = pl.items.soulbound(held);
        if (!heldBound && !pl.items.soulbound(coming)) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (heldBound && p.isSneaking()) trigger(p, PData.KEY_SHIFT_F, held);
    }

    // ====================================================================== soulbound protection
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        ItemStack st = e.getItemDrop().getItemStack();
        if (!pl.items.soulbound(st)) return;
        e.setCancelled(true);
        // "Shift + R": Shift + the Drop key (Q by default - rebind it to R in Minecraft's controls)
        if (e.getPlayer().isSneaking()) trigger(e.getPlayer(), PData.KEY_SHIFT_R, st);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityInteract(PlayerInteractEntityEvent e) {
        ItemStack it = e.getPlayer().getInventory().getItem(e.getHand());
        if (pl.items.soulbound(it)) {
            EntityType t = e.getRightClicked().getType();
            if (t == EntityType.ITEM_FRAME || t == EntityType.GLOW_ITEM_FRAME || t == EntityType.ARMOR_STAND) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        // read-only blade catalogue: nothing can ever be picked up, not even for a moment
        if (top.getHolder() instanceof BladesGui.Holder) { e.setCancelled(true); return; }
        // Awakening GUI
        if (top.getHolder() instanceof Roll.Holder) {
            e.setCancelled(true);
            if (e.getClickedInventory() != null && e.getClickedInventory().equals(top)
                    && pl.roll.isPickSlot(e.getRawSlot()) && e.getWhoClicked() instanceof Player p) {
                pl.roll.choose(p);
            }
            return;
        }
        if (!(e.getWhoClicked() instanceof Player p)) return;
        ItemStack cur = e.getCurrentItem();
        ItemStack cursor = e.getCursor();
        Inventory clicked = e.getClickedInventory();

        // bind: drop the relic (cursor) onto a plain netherite sword in your inventory
        if (cursor != null && "relic".equals(pl.items.type(cursor)) && cur != null
                && cur.getType() == Material.NETHERITE_SWORD && pl.items.type(cur) == null
                && clicked != null && clicked.equals(p.getInventory())) {
            PData d = pl.data(p);
            if (pl.items.letter(cursor) == d.letter && !d.bound) {
                e.setCancelled(true);
                final int slot = e.getSlot();
                Bukkit.getScheduler().runTask(pl, () -> {
                    p.setItemOnCursor(null);
                    pl.finishBind(p, slot);
                    p.updateInventory();
                });
                return;
            }
        }

        // temporarily-leathered armour (Balance) cannot be moved around
        if (Temp.isSwapped(cur) || Temp.isSwapped(cursor)) { e.setCancelled(true); return; }

        // keep soulbound items inside the player's own inventory
        boolean curBound = pl.items.soulbound(cur);
        boolean cursorBound = pl.items.soulbound(cursor);
        boolean hotbarBound = false;
        if (e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() >= 0) {
            hotbarBound = pl.items.soulbound(p.getInventory().getItem(e.getHotbarButton()));
        }
        boolean offhandBound = e.getClick() == ClickType.SWAP_OFFHAND && pl.items.soulbound(p.getInventory().getItemInOffHand());

        if (e.getSlotType() == InventoryType.SlotType.OUTSIDE && cursorBound) { e.setCancelled(true); return; }
        if ((e.getClick() == ClickType.DROP || e.getClick() == ClickType.CONTROL_DROP) && curBound) { e.setCancelled(true); return; }
        if (clicked != null && clicked.equals(top) && top.getType() != InventoryType.PLAYER) {
            if (cursorBound || hotbarBound || offhandBound) { e.setCancelled(true); return; }
        }
        if (e.isShiftClick() && curBound && top.getType() != InventoryType.CRAFTING) { e.setCancelled(true); }
    }

    @EventHandler
    public void onCreative(InventoryCreativeEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof BladesGui.Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onGriefByMinion(EntityChangeBlockEvent e) {
        if (pl.minionOwner(e.getEntity()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getView().getTopInventory().getHolder() instanceof BladesGui.Holder) { e.setCancelled(true); return; }
        if (e.getView().getTopInventory().getHolder() instanceof Roll.Holder) { e.setCancelled(true); return; }
        if (!pl.items.soulbound(e.getOldCursor())) return;
        int topSize = e.getView().getTopInventory().getSize();
        for (int raw : e.getRawSlots()) {
            if (raw < topSize) { e.setCancelled(true); return; }
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Roll.Holder)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        UUID id = p.getUniqueId();
        if (!pl.roll.isPending(id)) return;
        if (!pl.getConfig().getBoolean("force-reopen-gui", true)) { pl.roll.clearPending(id); return; }
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (p.isOnline() && pl.roll.isPending(id) && !pl.roll.isRolling(id)) pl.roll.openGui(p);
        }, 5L);
    }

    // ====================================================================== death / souls
    private Player killerOf(Player victim) {
        EntityDamageEvent last = victim.getLastDamageCause();
        if (!(last instanceof EntityDamageByEntityEvent ev)) return null;
        Entity d = ev.getDamager();
        if (d instanceof Player pk) return pk;
        if (d instanceof Projectile pr && pr.getShooter() instanceof Player ps) return ps;
        return null;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent e) {
        Player v = e.getEntity();
        UUID vid = v.getUniqueId();

        // armour that was temporarily turned to leather (Balance) always drops as the real piece
        Temp.fixDrops(e.getDrops());
        Temp.restoreAll(v);

        // soulbound items always come back
        List<ItemStack> drops = new ArrayList<>(e.getDrops());
        for (ItemStack it : drops) {
            if (pl.items.soulbound(it)) {
                e.getDrops().remove(it);
                if (!e.getKeepInventory()) e.getItemsToKeep().add(it);
            }
        }

        pl.ults.end(vid);
        pl.status.clear(vid);

        Player k = killerOf(v);
        PData vd = pl.data(v);
        boolean needPower = pl.getConfig().getBoolean("fragments.require-victim-power", true);
        if (k != null && !k.equals(v) && (!needPower || vd.letter != 0)) {
            long now = System.currentTimeMillis();
            String key = k.getUniqueId() + ">" + vid;
            long cdMs = pl.getConfig().getLong("fragments.same-victim-cooldown-seconds", 300L) * 1000L;
            Long last = lastKill.get(key);
            if (last == null || now - last > cdMs) {
                lastKill.put(key, now);
                // victim loses half a soul (never below 1 soul)
                if (vd.letter != 0 && vd.halves > 2) {
                    vd.halves--;
                    v.sendMessage(Component.text("You lost ½ soul. (" + vd.soulText() + " souls left)", NamedTextColor.RED));
                }
                // killer gets a fragment
                ItemStack frag = pl.items.fragment();
                Map<Integer, ItemStack> left = k.getInventory().addItem(frag);
                for (ItemStack l : left.values()) k.getWorld().dropItemNaturally(k.getLocation(), l);
                k.sendMessage(Component.text("A ", NamedTextColor.GRAY)
                        .append(Component.text("Soul Fragment", NamedTextColor.AQUA, TextDecoration.BOLD))
                        .append(Component.text(" was torn from " + v.getName() + ". Right-click it to absorb.", NamedTextColor.GRAY)));
                k.getWorld().spawnParticle(Particle.SOUL, v.getLocation().add(0, 1, 0), 30, 0.4, 0.6, 0.4, 0.05);
                pl.save();
            }
        }
        Bukkit.getScheduler().runTaskLater(pl, () -> { if (v.isOnline()) pl.ensureItems(v); }, 40L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(pl, () -> { if (p.isOnline()) pl.ensureItems(p); }, 5L);
    }

    @EventHandler
    public void onMobDeath(EntityDeathEvent e) {
        if (pl.minionOwner(e.getEntity()) != null) {
            e.getDrops().clear();
            e.setDroppedExp(0);
        }
    }

    // ====================================================================== combat modifiers
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        UUID id = e.getEntity().getUniqueId();
        if (pl.status.has(id, "nodmg") || pl.roll.isRolling(id)) { e.setCancelled(true); return; }
        if (e.getEntity() instanceof Player p) {
            if (pl.status.has(id, "undying") && p.getHealth() - e.getFinalDamage() <= 0) {
                e.setCancelled(true);
                pl.status.remove(id, "undying");
                AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
                double max = a != null ? a.getValue() : 20.0;
                p.setHealth(Math.max(1.0, max * 0.4));
                p.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 200, 1));
                p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 60, 0.5, 1, 0.5, 0.3);
                p.getWorld().playSound(p.getLocation(), "minecraft:item.totem.use", 1f, 1f);
                return;
            }
        }
        double in = pl.status.get(id, "dmgin", 1.0);
        if (in != 1.0) e.setDamage(e.getDamage() * in);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamageBy(EntityDamageByEntityEvent e) {
        LivingEntity att = null;
        Entity dmg = e.getDamager();
        if (dmg instanceof LivingEntity le) att = le;
        else if (dmg instanceof Projectile pr && pr.getShooter() instanceof LivingEntity sh) att = sh;
        if (att == null) return;

        UUID aid = att.getUniqueId();
        UUID vid = e.getEntity().getUniqueId();

        UUID own = pl.minionOwner(att);
        if (own != null && (own.equals(vid) || own.equals(pl.minionOwner(e.getEntity())))) { e.setCancelled(true); return; }

        if (pl.status.has(aid, "frozen")) { e.setCancelled(true); return; }
        double out = pl.status.get(aid, "dmgout", 1.0);
        if (out != 1.0) e.setDamage(e.getDamage() * out);

        double dodge = pl.status.get(vid, "dodge", 0.0);
        if (dodge > 0 && Math.random() < dodge) {
            e.setCancelled(true);
            Location l = e.getEntity().getLocation().add(0, 1, 0);
            l.getWorld().spawnParticle(Particle.CLOUD, l, 12, 0.3, 0.5, 0.3, 0.05);
            l.getWorld().playSound(l, "minecraft:entity.enderman.teleport", 0.6f, 1.6f);
            return;
        }

        if (!pl.abilityDmg && att instanceof Player ap2 && dmg instanceof Player && e.getEntity() instanceof LivingEntity victim) {
            Ultimates.Active act = pl.ults.get(ap2.getUniqueId());
            if (act != null && act.onHit != null) act.onHit.accept(victim);
        }

        double ls = pl.status.get(aid, "lifesteal", 0.0);
        if (ls > 0 && att instanceof Player ap) pl.heal(ap, e.getFinalDamage() * ls);

        double rf = pl.status.get(vid, "reflect", 0.0);
        if (rf > 0 && !reflecting && !att.getUniqueId().equals(vid)) {
            reflecting = true;
            try { att.damage(Math.max(0.5, e.getFinalDamage() * rf)); } finally { reflecting = false; }
        }
    }

    @EventHandler
    public void onTarget(EntityTargetLivingEntityEvent e) {
        UUID own = pl.minionOwner(e.getEntity());
        if (own == null || e.getTarget() == null) return;
        UUID t = e.getTarget().getUniqueId();
        if (t.equals(own) || own.equals(pl.minionOwner(e.getTarget()))) e.setCancelled(true);
    }
}
