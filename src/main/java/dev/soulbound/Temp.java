package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * Temporary, self-healing changes: armour turned to leather (Balance) and enlarged targets (Titan).
 * Everything is restored on a timer, on quit, on death, on join and when the plugin is disabled.
 */
final class Temp {
    private Temp() {}

    private static Soulbound pl;
    private static NamespacedKey swapKey;
    private static final Random RND = new Random();
    private static final Map<UUID, Double> scaleOrig = new HashMap<>();
    private static final EquipmentSlot[] ARMOUR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    static void init(Soulbound p) {
        pl = p;
        swapKey = new NamespacedKey(p, "armorswap");
    }

    // ------------------------------------------------------------ armour -> leather
    static boolean isSwapped(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(swapKey, PersistentDataType.BYTE_ARRAY);
    }

    /** Turns one random armour piece of {@code v} into leather for {@code ticks}; the real item is stored inside the leather one. */
    static void swapArmor(Player v, int ticks) {
        EntityEquipment eq = v.getEquipment();
        if (eq == null) return;
        List<EquipmentSlot> have = new ArrayList<>();
        for (EquipmentSlot s : ARMOUR) {
            ItemStack it = eq.getItem(s);
            if (it != null && !it.getType().isAir() && !isSwapped(it)) have.add(s);
        }
        if (have.isEmpty()) return;
        EquipmentSlot s = have.get(RND.nextInt(have.size()));
        ItemStack orig = eq.getItem(s);
        Material lm;
        switch (s) {
            case HEAD -> lm = Material.LEATHER_HELMET;
            case CHEST -> lm = Material.LEATHER_CHESTPLATE;
            case LEGS -> lm = Material.LEATHER_LEGGINGS;
            default -> lm = Material.LEATHER_BOOTS;
        }
        ItemStack lea = new ItemStack(lm);
        ItemMeta m = lea.getItemMeta();
        m.getPersistentDataContainer().set(swapKey, PersistentDataType.BYTE_ARRAY, orig.serializeAsBytes());
        m.displayName(Component.text("Stripped Armour", NamedTextColor.GRAY));
        lea.setItemMeta(m);
        eq.setItem(s, lea);
        v.getWorld().playSound(v.getLocation(), "minecraft:item.armor.equip_leather", 1f, 0.7f);
        Bukkit.getScheduler().runTaskLater(pl, () -> restoreAll(v), Math.max(1, ticks));
    }

    private static ItemStack original(ItemStack it) {
        try {
            byte[] b = it.getItemMeta().getPersistentDataContainer().get(swapKey, PersistentDataType.BYTE_ARRAY);
            if (b != null) return ItemStack.deserializeBytes(b);
        } catch (Throwable t) {
            if (pl != null) pl.getLogger().warning("Could not restore armour: " + t);
        }
        return null;
    }

    /** Gives every leathered piece (worn or carried) its real item back. */
    static void restoreAll(Player v) {
        if (v == null) return;
        EntityEquipment eq = v.getEquipment();
        if (eq != null) {
            for (EquipmentSlot s : ARMOUR) {
                ItemStack it = eq.getItem(s);
                if (isSwapped(it)) {
                    ItemStack o = original(it);
                    if (o != null) eq.setItem(s, o);
                }
            }
        }
        ItemStack[] inv = v.getInventory().getStorageContents();
        boolean changed = false;
        for (int i = 0; i < inv.length; i++) {
            if (isSwapped(inv[i])) {
                ItemStack o = original(inv[i]);
                if (o != null) { v.getInventory().setItem(i, o); changed = true; }
            }
        }
        if (changed) v.updateInventory();
    }

    /** Death drops: swap any leathered piece for the real one. */
    static void fixDrops(List<ItemStack> drops) {
        for (int i = 0; i < drops.size(); i++) {
            ItemStack it = drops.get(i);
            if (isSwapped(it)) {
                ItemStack o = original(it);
                if (o != null) drops.set(i, o);
            }
        }
    }

    // ------------------------------------------------------------ temporary growth
    static boolean isGrown(LivingEntity e) { return scaleOrig.containsKey(e.getUniqueId()); }

    /** Scale {@code e} by {@code mult} for {@code ticks}, then put it back. */
    static void grow(LivingEntity e, double mult, int ticks) {
        AttributeInstance a = e.getAttribute(Attribute.SCALE);
        if (a == null || isGrown(e)) return;
        scaleOrig.put(e.getUniqueId(), a.getBaseValue());
        a.setBaseValue(Math.min(16.0, a.getBaseValue() * mult));
        Bukkit.getScheduler().runTaskLater(pl, () -> restoreScale(e), Math.max(1, ticks));
    }

    static void restoreScale(LivingEntity e) {
        if (e == null) return;
        Double o = scaleOrig.remove(e.getUniqueId());
        if (o == null) return;
        AttributeInstance a = e.getAttribute(Attribute.SCALE);
        if (a != null) a.setBaseValue(o);
    }

    static void restoreAllScales() {
        if (scaleOrig.isEmpty()) return;
        for (World w : Bukkit.getWorlds()) {
            for (LivingEntity le : w.getLivingEntities()) restoreScale(le);
        }
        scaleOrig.clear();
    }
}
