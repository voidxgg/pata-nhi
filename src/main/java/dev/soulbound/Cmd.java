package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

/** /soulbound (admin + player subcommands), /awaken (admin) and /powers (everyone). */
public final class Cmd implements CommandExecutor, TabCompleter {
    private final Soulbound pl;

    public Cmd(Soulbound pl) { this.pl = pl; }

    private static Component msg(String s, NamedTextColor c) { return Component.text(s, c); }

    private boolean isAdmin(CommandSender s) { return s.isOp() || s.hasPermission("soulbound.admin"); }

    private boolean admin(CommandSender s) {
        if (isAdmin(s)) return true;
        s.sendMessage(msg("You are not an operator.", NamedTextColor.RED));
        return false;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase();
        if (name.equals("powers")) { powers(s, a); return true; }
        if (name.equals("awaken")) { awaken(s, a); return true; }

        if (a.length == 0 || a[0].equalsIgnoreCase("help")) { help(s); return true; }
        String sub = a[0].toLowerCase();

        // ---- subcommands everyone may use
        switch (sub) {
            case "keybind" -> { keybind(s, a); return true; }
            case "bind" -> { powers(s, new String[]{"bind"}); return true; }
            case "info" -> { powers(s, new String[0]); return true; }
            case "list" -> {
                if (a.length >= 2 && a[1].equalsIgnoreCase("blades")) {
                    if (!(s instanceof Player p)) { s.sendMessage("Players only."); return true; }
                    BladesGui.open(pl, p);
                    return true;
                }
                if (!isAdmin(s)) {
                    s.sendMessage(msg("Usage: /soulbound list blades", NamedTextColor.GRAY));
                    return true;
                }
                listPowers(s);
                return true;
            }
            default -> { }
        }

        // ---- admin only
        if (!admin(s)) return true;
        switch (sub) {
            case "reroll" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                pl.roll.start(t, null);
                s.sendMessage(msg("Rolling " + t.getName() + "...", NamedTextColor.GREEN));
            }
            case "awaken" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                if (pl.data(t).letter != 0) pl.releasePower(t);
                pl.roll.openGui(t);
            }
            case "set" -> {
                if (a.length < 3) { s.sendMessage(msg("/soulbound set <player> <A-Z>", NamedTextColor.RED)); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) { s.sendMessage(msg("Player not found.", NamedTextColor.RED)); return true; }
                char l = a[2].toUpperCase().charAt(0);
                if (Powers.get(l) == null) { s.sendMessage(msg("Unknown power letter.", NamedTextColor.RED)); return true; }
                if (!pl.assign(t, l)) { s.sendMessage(msg("Power " + l + " is already claimed by someone else (/soulbound remove <player> first).", NamedTextColor.RED)); return true; }
                s.sendMessage(msg(t.getName() + " now has power " + l + " — " + Powers.get(l).name, NamedTextColor.GREEN));
            }
            case "remove" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                pl.releasePower(t);
                s.sendMessage(msg(t.getName() + "'s power was removed.", NamedTextColor.YELLOW));
            }
            case "give" -> {
                if (a.length < 3) { s.sendMessage(msg("/soulbound give <player> <relic|blade|fragment> [A-Z]", NamedTextColor.RED)); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) { s.sendMessage(msg("Player not found.", NamedTextColor.RED)); return true; }
                String what = a[2].toLowerCase();
                if (what.equals("sigil")) what = "relic";
                if (what.equals("fragment")) {
                    t.getInventory().addItem(pl.items.fragment());
                    s.sendMessage(msg("Gave a Soul Fragment.", NamedTextColor.GREEN));
                    return true;
                }
                if (!what.equals("relic") && !what.equals("blade")) {
                    s.sendMessage(msg("/soulbound give <player> <relic|blade|fragment> [A-Z]", NamedTextColor.RED));
                    return true;
                }
                char l = a.length > 3 ? a[3].toUpperCase().charAt(0) : pl.data(t).letter;
                if (l == 0 || Powers.get(l) == null) { s.sendMessage(msg("Give a letter: /soulbound give <player> " + what + " <A-Z>", NamedTextColor.RED)); return true; }
                if (pl.data(t).letter != l && !pl.assign(t, l)) {
                    s.sendMessage(msg("Power " + l + " is claimed by someone else.", NamedTextColor.RED));
                    return true;
                }
                if (what.equals("blade")) {
                    pl.data(t).bound = true;
                    pl.save();
                }
                pl.ensureItems(t);
                s.sendMessage(msg("Gave " + t.getName() + " the " + what + " of " + l + ".", NamedTextColor.GREEN));
            }
            case "souls" -> {
                if (a.length < 3) { s.sendMessage(msg("/soulbound souls <player> <1-3, halves allowed e.g. 2.5>", NamedTextColor.RED)); return true; }
                Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) { s.sendMessage(msg("Player not found.", NamedTextColor.RED)); return true; }
                try {
                    double v = Double.parseDouble(a[2]);
                    int halves = (int) Math.round(v * 2);
                    pl.data(t).halves = Math.max(2, Math.min(6, halves));
                    pl.save();
                    s.sendMessage(msg(t.getName() + " now has " + pl.data(t).soulText() + " souls (Tier " + pl.data(t).tier() + ").", NamedTextColor.GREEN));
                } catch (NumberFormatException ex) { s.sendMessage(msg("Not a number.", NamedTextColor.RED)); }
            }
            case "cd" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                pl.abilities.clear(t.getUniqueId());
                s.sendMessage(msg("Cooldowns cleared for " + t.getName() + ".", NamedTextColor.GREEN));
            }
            case "nocd" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PData d = pl.data(t);
                d.nocd = !d.nocd;
                pl.save();
                s.sendMessage(msg("No-cooldown for " + t.getName() + ": " + (d.nocd ? "ON" : "OFF"), NamedTextColor.GREEN));
            }
            case "stopult" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                pl.ults.end(t.getUniqueId());
                s.sendMessage(msg("Ultimate stopped.", NamedTextColor.YELLOW));
            }
            case "status" -> {
                s.sendMessage(msg("Awakening is " + (pl.activated ? "ACTIVE" : "NOT started yet (use /awaken)"),
                        pl.activated ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            }
            case "reload" -> {
                pl.reloadConfig();
                s.sendMessage(msg("Config reloaded.", NamedTextColor.GREEN));
            }
            default -> help(s);
        }
        return true;
    }

    // ------------------------------------------------------------------ /awaken
    private void awaken(CommandSender s, String[] a) {
        if (!admin(s)) return;
        if (a.length > 0 && a[0].equalsIgnoreCase("off")) {
            pl.deactivate();
            s.sendMessage(msg("Awakening stopped. Nobody new will awaken until you run /awaken again.", NamedTextColor.YELLOW));
            return;
        }
        if (pl.activated) {
            s.sendMessage(msg("The Awakening is already active. (/awaken off to stop it)", NamedTextColor.YELLOW));
            return;
        }
        pl.activate();
        s.sendMessage(msg("The Awakening has begun! Everyone without a power gets the countdown now, and new joiners get it on join.", NamedTextColor.GREEN));
    }

    // ------------------------------------------------------------------ keybinds
    private static int parseKey(String raw) {
        String k = raw.toLowerCase().replace("+", "").replace("_", "").replace("-", "").replace(" ", "");
        if (k.startsWith("shift")) k = k.substring(5);
        return switch (k) {
            case "1", "f", "swap" -> PData.KEY_SHIFT_F;
            case "2", "rightclick", "right", "rc", "click" -> PData.KEY_SHIFT_RIGHT;
            case "3", "r", "drop", "q" -> PData.KEY_SHIFT_R;
            default -> 0;
        };
    }

    private void keybind(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return; }
        PData d = pl.data(p);
        if (a.length < 3) {
            p.sendMessage(Component.text("=== Ability keybinds ===", NamedTextColor.GOLD));
            p.sendMessage(Component.text("Normal ability:   ", NamedTextColor.GRAY).append(Component.text(PData.keyName(d.keyNormal), NamedTextColor.WHITE, TextDecoration.BOLD)));
            p.sendMessage(Component.text("Ultimate ability: ", NamedTextColor.GRAY).append(Component.text(PData.keyName(d.keyUltimate), NamedTextColor.WHITE, TextDecoration.BOLD)));
            p.sendMessage(Component.text("Change with: /soulbound keybind <normal|ultimate> <1|2|3>", NamedTextColor.GRAY));
            p.sendMessage(Component.text("  1 = Shift + F    2 = Shift + Right-Click    3 = Shift + R", NamedTextColor.DARK_GRAY));
            p.sendMessage(Component.text("  (Shift + R uses your Drop key: Q by default - rebind \"Drop Selected Item\" to R in Minecraft's controls.)", NamedTextColor.DARK_GRAY));
            return;
        }
        String which = a[1].toLowerCase();
        boolean normal = which.equals("normal") || which.equals("n");
        boolean ult = which.equals("ultimate") || which.equals("ult") || which.equals("u");
        if (!normal && !ult) { p.sendMessage(msg("Use /soulbound keybind <normal|ultimate> <1|2|3>", NamedTextColor.RED)); return; }
        int key = parseKey(a[2]);
        if (key == 0) { p.sendMessage(msg("Pick 1 (Shift + F), 2 (Shift + Right-Click) or 3 (Shift + R).", NamedTextColor.RED)); return; }
        if (normal) {
            if (key == d.keyUltimate) { p.sendMessage(msg(PData.keyName(key) + " is already your ULTIMATE key. Change that one first.", NamedTextColor.RED)); return; }
            d.keyNormal = key;
        } else {
            if (key == d.keyNormal) { p.sendMessage(msg(PData.keyName(key) + " is already your NORMAL key. Change that one first.", NamedTextColor.RED)); return; }
            d.keyUltimate = key;
        }
        pl.save();
        p.sendMessage(Component.text((normal ? "Normal" : "Ultimate") + " ability is now bound to ", NamedTextColor.GREEN)
                .append(Component.text(PData.keyName(key), NamedTextColor.WHITE, TextDecoration.BOLD)));
    }

    // ------------------------------------------------------------------ helpers
    private Player target(CommandSender s, String[] a, int idx) {
        if (a.length > idx) {
            Player t = Bukkit.getPlayerExact(a[idx]);
            if (t == null) s.sendMessage(msg("Player not found.", NamedTextColor.RED));
            return t;
        }
        if (s instanceof Player p) return p;
        s.sendMessage(msg("Specify a player.", NamedTextColor.RED));
        return null;
    }

    private void listPowers(CommandSender s) {
        s.sendMessage(msg("--- Powers ---", NamedTextColor.GOLD));
        for (Power pw : Powers.all()) {
            UUID o = pl.claimedBy(pw.letter);
            String owner = o == null ? "free" : (Bukkit.getOfflinePlayer(o).getName() == null ? o.toString() : Bukkit.getOfflinePlayer(o).getName());
            s.sendMessage(Component.text("[" + pw.letter + "] ", TextColor.color(pw.rgb()), TextDecoration.BOLD)
                    .append(Component.text(pw.name + " — " + pw.n1 + " / " + pw.n2 + "  ", NamedTextColor.GRAY))
                    .append(Component.text("(" + owner + ")", o == null ? NamedTextColor.GREEN : NamedTextColor.RED)));
        }
    }

    private void help(CommandSender s) {
        s.sendMessage(msg("=== Soulbound ===", NamedTextColor.GOLD));
        s.sendMessage(msg("/soulbound list blades           – browse all 26 blades", NamedTextColor.GRAY));
        s.sendMessage(msg("/soulbound keybind               – show / change your ability keys", NamedTextColor.GRAY));
        s.sendMessage(msg("/powers                          – your power  (/powers bind  to forge your blade)", NamedTextColor.GRAY));
        if (!isAdmin(s)) return;
        String[] lines = {
                "/awaken [off]                   – start (or stop) the server-wide Awakening",
                "/soulbound status               – is the Awakening active?",
                "/soulbound reroll [player]      – roll a new power (animated, unlimited for ops)",
                "/soulbound awaken [player]      – force-open the Awakening GUI",
                "/soulbound set <player> <A-Z>   – set a power instantly",
                "/soulbound remove [player]      – remove a power",
                "/soulbound give <player> <relic|blade|fragment> [A-Z]",
                "/soulbound souls <player> <1-3> – set soul level (halves allowed)",
                "/soulbound cd [player]          – clear cooldowns",
                "/soulbound nocd [player]        – toggle no-cooldown mode",
                "/soulbound stopult [player]     – end an active ultimate",
                "/soulbound list                 – show all 26 powers and owners",
                "/soulbound reload               – reload config.yml"
        };
        s.sendMessage(msg("--- admin ---", NamedTextColor.GOLD));
        for (String l : lines) s.sendMessage(msg(l, NamedTextColor.GRAY));
    }

    private void powers(CommandSender s, String[] a) {
        if (!(s instanceof Player p)) { s.sendMessage("Players only."); return; }
        PData d = pl.data(p);
        if (a.length > 0 && a[0].equalsIgnoreCase("bind")) {
            if (d.letter == 0) { p.sendMessage(msg("You have no power yet.", NamedTextColor.RED)); return; }
            if (d.bound) { p.sendMessage(msg("Your soul relic is already bound.", NamedTextColor.YELLOW)); return; }
            ItemStack hand = p.getInventory().getItemInMainHand();
            if (hand.getType() != Material.NETHERITE_SWORD || pl.items.type(hand) != null) {
                p.sendMessage(msg("Hold a plain Netherite Sword in your main hand, then run /powers bind.", NamedTextColor.RED));
                return;
            }
            boolean has = false;
            for (ItemStack it : p.getInventory().getContents()) if ("relic".equals(pl.items.type(it))) { has = true; break; }
            if (!has) { p.sendMessage(msg("You need your Soul Relic in your inventory.", NamedTextColor.RED)); return; }
            pl.finishBind(p, p.getInventory().getHeldItemSlot());
            pl.ensureItems(p);
            return;
        }
        if (d.letter == 0) {
            p.sendMessage(msg("You have not awakened a power yet.", NamedTextColor.GRAY));
            return;
        }
        Power pw = Powers.get(d.letter);
        TextColor tc = TextColor.color(pw.rgb());
        p.sendMessage(Component.text("[" + pw.letter + "] " + pw.name, tc, TextDecoration.BOLD)
                .append(Component.text("   Tier " + d.tier() + " · " + d.soulText() + " souls", NamedTextColor.GRAY)));
        p.sendMessage(Component.text("◆ " + pw.n1, tc).append(Component.text(" — " + pw.d1, NamedTextColor.GRAY)));
        p.sendMessage(Component.text("★ " + pw.n2, tc).append(Component.text(" — " + pw.d2 + (d.bound ? "" : "   (locked: bind your relic to a Netherite Sword)"), NamedTextColor.GRAY)));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        String name = cmd.getName().toLowerCase();
        if (name.equals("powers")) {
            if (a.length == 1) out.add("bind");
            return out;
        }
        if (name.equals("awaken")) {
            if (a.length == 1 && isAdmin(s)) out.add("off");
            return filter(out, a);
        }
        boolean adm = isAdmin(s);
        if (a.length == 1) {
            out.addAll(Arrays.asList("help", "list", "keybind", "bind", "info"));
            if (adm) out.addAll(Arrays.asList("reroll", "awaken", "set", "remove", "give", "souls", "cd", "nocd", "stopult", "status", "reload"));
            return filter(out, a);
        }
        String sub = a[0].toLowerCase();
        if (sub.equals("keybind")) {
            if (a.length == 2) out.addAll(Arrays.asList("normal", "ultimate"));
            else if (a.length == 3) out.addAll(Arrays.asList("1", "2", "3"));
            return filter(out, a);
        }
        if (sub.equals("list")) {
            if (a.length == 2) out.add("blades");
            return filter(out, a);
        }
        if (!adm) return out;
        if (a.length == 2) {
            for (Player p : Bukkit.getOnlinePlayers()) out.add(p.getName());
        } else if (a.length == 3 && sub.equals("give")) {
            out.addAll(Arrays.asList("relic", "blade", "fragment"));
        } else if (a.length == 3 && sub.equals("set")) {
            for (Power pw : Powers.all()) out.add(String.valueOf(pw.letter));
        } else if (a.length == 4 && sub.equals("give")) {
            for (Power pw : Powers.all()) out.add(String.valueOf(pw.letter));
        }
        return filter(out, a);
    }

    private static List<String> filter(List<String> out, String[] a) {
        String last = a[a.length - 1].toLowerCase();
        out.removeIf(x -> !x.toLowerCase().startsWith(last));
        return out;
    }
}
