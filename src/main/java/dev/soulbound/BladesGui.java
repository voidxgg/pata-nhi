package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/** Read-only catalogue of all 26 blades ("/soulbound list blades"). Every click in it is cancelled. */
public final class BladesGui {
    public static final class Holder implements InventoryHolder {
        public Inventory inv;
        @Override public Inventory getInventory() { return inv; }
    }

    private BladesGui() {}

    private static ItemStack deco(Soulbound pl, Material m, String name, List<String> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        MiniMessage mm = MiniMessage.miniMessage();
        meta.displayName(mm.deserialize(name).decoration(TextDecoration.ITALIC, false));
        if (lore != null) {
            List<Component> l = new ArrayList<>();
            for (String s : lore) l.add(mm.deserialize(s).decoration(TextDecoration.ITALIC, false));
            meta.lore(l);
        }
        meta.getPersistentDataContainer().set(pl.items.kType, PersistentDataType.STRING, "display");
        it.setItemMeta(meta);
        return it;
    }

    public static void open(Soulbound pl, Player p) {
        Holder h = new Holder();
        Inventory inv = Bukkit.createInventory(h, 54,
                MiniMessage.miniMessage().deserialize("<gradient:#b388ff:#00e5ff><bold>Soulbound Blades</bold></gradient>"));
        h.inv = inv;
        ItemStack black = deco(pl, Material.BLACK_STAINED_GLASS_PANE, " ", null);
        ItemStack purple = deco(pl, Material.PURPLE_STAINED_GLASS_PANE, " ", null);
        for (int i = 0; i < 54; i++) {
            boolean edge = i < 9 || i >= 45 || i % 9 == 0 || i % 9 == 8;
            inv.setItem(i, edge ? (i % 2 == 0 ? purple : black) : black);
        }
        int slot = 10;
        for (Power pw : Powers.all()) {
            while (slot % 9 == 0 || slot % 9 == 8) slot++;
            inv.setItem(slot, pl.items.bladeDisplay(pw.letter));
            slot++;
        }
        List<String> info = new ArrayList<>();
        info.add("<gray>26 blades, 26 powers - each one has a normal and an ultimate ability.</gray>");
        info.add("<gray>Awaken to receive your <light_purple>Soul Relic</light_purple>, then bind it to a</gray>");
        info.add("<gray>Netherite Sword to forge your blade and unlock the ultimate.</gray>");
        info.add("");
        info.add("<dark_gray>/soulbound keybind  -  change your ability keys</dark_gray>");
        inv.setItem(49, deco(pl, Material.NETHER_STAR, "<gradient:#7df9ff:#b388ff><bold>About the blades</bold></gradient>", info));
        p.openInventory(inv);
        p.playSound(p.getLocation(), "minecraft:block.enchantment_table.use", 0.7f, 1.3f);
    }
}
