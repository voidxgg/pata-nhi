package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.FluidCollisionMode;
import org.bukkit.util.RayTraceResult;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Bat;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.bukkit.World;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Powers A - M. Header lines are kept on one line each so tools/make_docs.py can parse them. */
final class PowersAM {
    private PowersAM() {}

    static final Vector UP = new Vector(0, 1, 0);
    static final Material[] ROCK = {Material.COBBLED_DEEPSLATE, Material.STONE, Material.DEEPSLATE, Material.TUFF};
    static final Material[] FIRE_DEBRIS = {Material.MAGMA_BLOCK, Material.ORANGE_CONCRETE, Material.BLACKSTONE};

    static void r(char l, String name, String hex, BossBar.Color bc,
                  String n1, String d1, int cd1, Power.Ability a1,
                  String n2, String d2, int cd2, int sec, Power.Ability a2) {
        Powers.reg(new Power(l, name, hex, bc, n1, d1, cd1, a1, n2, d2, cd2, sec, a2));
    }

    static double clamp(double v, double lo, double hi) { return Math.max(lo, Math.min(hi, v)); }

    static boolean inBox(Location l, Location cc, double half, double yMin, double yMax) {
        return Math.abs(l.getX() - cc.getX()) < half && Math.abs(l.getZ() - cc.getZ()) < half
                && l.getY() > yMin && l.getY() < yMax;
    }

    static void smoothAll(List<BlockDisplay> l, int t) {
        for (BlockDisplay d : l) V.smooth(d, t, t);
    }


    static ItemStack prot3(Material m) {
        ItemStack it = new ItemStack(m);
        it.addUnsafeEnchantment(Enchantment.PROTECTION, 3);
        return it;
    }

    /** Client-side ice floor (nothing in the world changes): sends fake ice blocks over the ground, restores them on end. */
    static void iceFloor(Ctx c, Location center, double R) {
        fakeFloor(c, center, R, new Material[]{Material.PACKED_ICE, Material.BLUE_ICE, Material.PACKED_ICE, Material.ICE});
    }

    /** Client-side retexture of the ground around {@code center} (nothing in the world changes). */
    static void fakeFloor(Ctx c, Location center, double R, Material[] mats) {
        final World w = center.getWorld();
        final List<Location> spots = new ArrayList<>();
        final List<BlockData> fake = new ArrayList<>();
        final Material[] ice = mats;
        final Random rnd = new Random();
        int cx = center.getBlockX(), cz = center.getBlockZ(), cy = center.getBlockY();
        int ri = (int) Math.ceil(R);
        for (int dx = -ri; dx <= ri; dx++) {
            for (int dz = -ri; dz <= ri; dz++) {
                if (dx * dx + dz * dz > R * R) continue;
                int x = cx + dx, z = cz + dz;
                if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
                for (int y = cy + 3; y >= cy - 6; y--) {
                    Block b = w.getBlockAt(x, y, z);
                    if (b.isPassable() || b.isLiquid()) continue;
                    if (b.getType().isInteractable()) break;
                    spots.add(b.getLocation());
                    fake.add(ice[rnd.nextInt(ice.length)].createBlockData());
                    break;
                }
            }
        }
        final Integer[] order = new Integer[spots.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        final Location cc = center.clone();
        Arrays_sort(order, spots, cc);
        final Set<UUID> sent = new HashSet<>();
        final int[] revealed = {0};
        final int ticks = 24;
        c.repeat(1, ticks, t -> {
            int upto = (int) Math.min(order.length, Math.ceil(order.length * (t + 1) / (double) ticks));
            for (Player v : w.getPlayers()) {
                if (v.getLocation().distanceSquared(cc) > (R + 96) * (R + 96)) continue;
                for (int k = revealed[0]; k < upto; k++) v.sendBlockChange(spots.get(order[k]), fake.get(order[k]));
            }
            revealed[0] = upto;
        });
        // players who arrive later (or come back into range) get the floor too
        c.during(40, i -> {
            if (revealed[0] < order.length) return;
            for (Player v : w.getPlayers()) {
                if (v.getLocation().distanceSquared(cc) > (R + 64) * (R + 64)) { sent.remove(v.getUniqueId()); continue; }
                if (!sent.add(v.getUniqueId())) continue;
                for (int k = 0; k < order.length; k++) v.sendBlockChange(spots.get(order[k]), fake.get(order[k]));
            }
        });
        c.onEnd(() -> {
            for (Player v : w.getPlayers()) {
                if (v.getLocation().distanceSquared(cc) > (R + 130) * (R + 130)) continue;
                for (Location l : spots) v.sendBlockChange(l, l.getBlock().getBlockData());
            }
        });
    }

    private static void Arrays_sort(Integer[] order, List<Location> spots, Location cc) {
        Arrays.sort(order, Comparator.comparingDouble(i -> spots.get(i).distanceSquared(cc)));
    }

    /** Hide armour + hands of {@code who} from everyone else (the potion alone leaves armour visible). */
    static void hideGear(Ctx c) {
        for (Player o : c.w().getPlayers()) {
            if (o.equals(c.p)) continue;
            for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                    EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
                o.sendEquipmentChange(c.p, sl, new ItemStack(Material.AIR));
            }
        }
    }

    static void showGear(Ctx c) {
        EntityEquipment eq = c.p.getEquipment();
        if (eq == null) return;
        for (Player o : c.w().getPlayers()) {
            if (o.equals(c.p)) continue;
            for (EquipmentSlot sl : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS,
                    EquipmentSlot.FEET, EquipmentSlot.HAND, EquipmentSlot.OFF_HAND}) {
                ItemStack real = eq.getItem(sl);
                o.sendEquipmentChange(c.p, sl, real == null ? new ItemStack(Material.AIR) : real);
            }
        }
    }

    // ------------------------------------------------------------------ shared VFX blocks
    /** Flaming meteor streaking from start to target, then explosion. */
    static void meteor(Ctx c, Location start, Location target, Material core, Material shell, double rad, double dmg, Material[] debris) {
        final Location tgt = target.clone();
        final Vector d = tgt.toVector().subtract(start.toVector());
        final double len = d.length();
        if (len < 1) return;
        final Vector dir = d.clone().multiply(1.0 / len);
        final int ticks = 8;
        final BlockDisplay sh = c.keep(V.rod(start, start.clone().add(dir), 1.5f, shell), ticks + 12);
        final BlockDisplay co = c.keep(V.rod(start, start.clone().add(dir), 0.7f, core), ticks + 12);
        start.getWorld().playSound(start, "minecraft:entity.blaze.shoot", 1f, 0.5f);
        c.repeat(1, ticks, i -> {
            double u = (i + 1) / (double) ticks;
            Location head = start.clone().add(dir.clone().multiply(len * u));
            Location tail = start.clone().add(dir.clone().multiply(Math.max(0, len * u - 7)));
            V.setRod(sh, tail, head, 1.5f);
            V.setRod(co, tail, head, 0.7f);
            head.getWorld().spawnParticle(Particle.FLAME, head, 6, 0.4, 0.4, 0.4, 0.02);
            if (i == ticks - 1) {
                V.shrinkRod(sh, 2);
                V.shrinkRod(co, 2);
                c.boom(tgt, rad, dmg);
                V.impact(c, tgt, rad, core, debris);
            }
        });
    }

    static void strikeFrom(Ctx c, Location from, Location at, double dmg, double rad) {
        at.getWorld().strikeLightningEffect(at);
        V.bolt(c, from, at, Material.WHITE_CONCRETE, Material.YELLOW_STAINED_GLASS, 6);
        V.shock(c, at, rad + 1.5, 6, Material.YELLOW_CONCRETE, 0.25f);
        Fx.p(at, Particle.ELECTRIC_SPARK, 40, 0.6, 0.4);
        for (LivingEntity e : c.foes(at, rad)) {
            c.hurt(e, dmg);
            c.eff(e, PotionEffectType.SLOWNESS, 30, 1);
            c.push(e, new Vector(0, 0.5, 0));
        }
    }

    static void strike(Ctx c, Location at, double dmg, double rad) {
        strikeFrom(c, at.clone().add((Math.random() - 0.5) * 5, 24, (Math.random() - 0.5) * 5), at, dmg, rad);
    }

    /** A vertical clock face (ring, tick marks, two hands). */
    static void clock(Ctx c, Location center, Vector fwd, double r, int times, double spin, int life) {
        Vector f = fwd.clone();
        f.setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        final Vector side = new Vector(-f.getZ(), 0, f.getX());
        final Location cc = center.clone();
        V.ringStatic(c, cc, f, r, 24, 0.16f, Material.GOLD_BLOCK, life);
        V.ringStatic(c, cc, f, r * 0.9, 24, 0.08f, Material.WHITE_CONCRETE, life);
        for (int k = 0; k < 12; k++) {
            double a = Math.PI * 2 * k / 12;
            Location p0 = cc.clone().add(side.clone().multiply(Math.cos(a) * r * 0.78)).add(0, Math.sin(a) * r * 0.78, 0);
            Location p1 = cc.clone().add(side.clone().multiply(Math.cos(a) * r * 0.92)).add(0, Math.sin(a) * r * 0.92, 0);
            c.keep(V.rod(p0, p1, k % 3 == 0 ? 0.2f : 0.1f, Material.WHITE_CONCRETE), life);
        }
        final BlockDisplay h1 = c.keep(V.rod(cc, cc.clone().add(0, 1, 0), 0.22f, Material.WHITE_CONCRETE), life);
        final BlockDisplay h2 = c.keep(V.rod(cc, cc.clone().add(0, 1, 0), 0.14f, Material.GOLD_BLOCK), life);
        c.repeat(2, times, i -> {
            double a1 = spin * i, a2 = spin * i * 12;
            V.setRod(h1, cc, cc.clone().add(side.clone().multiply(Math.cos(a1) * r * 0.5)).add(0, Math.sin(a1) * r * 0.5, 0), 0.22f);
            V.setRod(h2, cc, cc.clone().add(side.clone().multiply(Math.cos(a2) * r * 0.8)).add(0, Math.sin(a2) * r * 0.8, 0), 0.14f);
        });
    }

    /** Vertical swirling portal ring. */
    static void portal(Ctx c, Location at, Vector fwd, double r, int life, Material m) {
        Vector f = fwd.clone();
        f.setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        final Vector fv = f;
        final Location cc = at.clone().add(0, r + 0.1, 0);
        final List<BlockDisplay> a = V.ringStatic(c, cc, fv, r, 20, 0.16f, m, life + 8);
        final List<BlockDisplay> b = V.ringStatic(c, cc, fv, r * 0.72, 16, 0.1f, Material.WHITE_CONCRETE, life + 8);
        c.repeat(2, Math.max(1, life / 2), i ->
                V.placeRing(b, cc, new Vector(fv.getX(), Math.sin(i * 0.5), fv.getZ()), r * 0.72, 0.1f));
        Fx.p(cc, Particle.REVERSE_PORTAL, 30, r * 0.5, 0.1);
        V.later(life, () -> {
            for (BlockDisplay d : a) V.shrinkRod(d, 3);
            for (BlockDisplay d : b) V.shrinkRod(d, 3);
        });
    }

    /** Static helix made of rods (roots, vines, ice). */
    static void helixRods(Ctx c, Location base, double r, double h, double turns, int segs, Material m, float t, int life) {
        Location prev = null;
        for (int i = 0; i <= segs; i++) {
            double u = i / (double) segs;
            double a = u * turns * Math.PI * 2;
            Location p = base.clone().add(Math.cos(a) * r, u * h, Math.sin(a) * r);
            if (prev != null) V.line(c, prev, p, t, m, life);
            prev = p;
        }
    }

    // ================================================================== powers
    static void register() {
        // ================================================================= A
        r('A', "The Aegis", "#FFB300", BossBar.Color.YELLOW,
          "Aegis Ward", "Six golden shield plates spin around you, then blast outward: you gain absorption and resistance and foes are shoved away.", 45, c -> {
              Location l = c.loc();
              c.self(PotionEffectType.ABSORPTION, c.tk(8), 1);
              c.self(PotionEffectType.RESISTANCE, c.tk(4), 0);
              c.sfx(l, "minecraft:block.beacon.activate", 1f, 1.6f);
              Material gl = c.glass();
              final int n = 6;
              final BlockDisplay[] plates = new BlockDisplay[n];
              for (int k = 0; k < n; k++) {
                  plates[k] = c.keep(Fx.block(l, gl, 1.6f, 2.0f, 0.12f), 44);
                  plates[k].setGlowing(true);
                  plates[k].setGlowColorOverride(c.col);
                  V.smooth(plates[k], 1, 1);
              }
              c.repeat(1, 24, t -> {
                  double rad = 1.9 + (t > 14 ? (t - 14) * 0.8 : 0);
                  Location base = c.loc();
                  for (int k = 0; k < n; k++) {
                      double a = t * 0.35 + k * Math.PI * 2 / n;
                      plates[k].teleport(Fx.flat(base.clone().add(Math.cos(a) * rad, 1.0, Math.sin(a) * rad)));
                      Fx.setYawBlock(plates[k], 1.6f, 2.0f, 0.12f, Math.PI / 2 - a);
                  }
                  if (t == 14) {
                      Location o = c.loc();
                      V.shock(c, o, c.r(7), 9, Material.GOLD_BLOCK, 0.4f);
                      V.shock(c, o, c.r(5), 7, Material.WHITE_CONCRETE, 0.2f);
                      c.sfx(o, "minecraft:entity.generic.explode", 0.8f, 1.6f);
                      for (LivingEntity e : c.foes(o, c.r(6.5))) {
                          c.hurt(e, c.dmg(2.5));
                          c.push(e, Fx.away(o, e.getLocation()).multiply(1.1).setY(0.45));
                      }
                  }
              });
          },
          "Aegis Dominion", "Eight golden aegis plates orbit you for the whole ultimate: you take far less damage, projectiles aimed at you are blocked and every 8 seconds the plates blast outward, shoving foes away. No dome - nobody is locked in or out.", 960, 90, c -> {
              int tot = c.ult.total;
              c.selfStatus("dmgin", tot, 0.6);
              c.self(PotionEffectType.ABSORPTION, tot, 1);
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              c.sfx(c.loc(), "minecraft:block.beacon.power_select", 2f, 0.6f);
              V.shock(c, c.loc(), c.r(10), 12, Material.GOLD_BLOCK, 0.45f);
              V.shock(c, c.loc(), c.r(7), 9, Material.WHITE_CONCRETE, 0.25f);
              final int np = 8;
              final BlockDisplay[] plates = new BlockDisplay[np];
              for (int k = 0; k < np; k++) {
                  plates[k] = c.keep(Fx.block(c.loc(), c.glass(), 1.8f, 2.2f, 0.14f), 0);
                  plates[k].setGlowing(true);
                  plates[k].setGlowColorOverride(c.col);
                  V.smooth(plates[k], 2, 2);
              }
              c.during(2, i -> {
                  Location base = c.loc();
                  for (int k = 0; k < np; k++) {
                      double a = i * 0.12 + k * Math.PI * 2 / np;
                      plates[k].teleport(Fx.flat(base.clone().add(Math.cos(a) * 2.4, 1.1, Math.sin(a) * 2.4)));
                      Fx.setYawBlock(plates[k], 1.8f, 2.2f, 0.14f, Math.PI / 2 - a);
                  }
                  for (Entity en : base.getWorld().getNearbyEntities(base, 6, 6, 6)) {
                      if (en instanceof Projectile pr && !c.p.equals(pr.getShooter()) && pr.getLocation().distanceSquared(base) < 36) {
                          Fx.p(pr.getLocation(), Particle.END_ROD, 10, 0.2, 0.05);
                          pr.remove();
                      }
                  }
                  if (i % 80 == 40) {   // every 8 seconds the plates blast outward
                      V.shock(c, base, c.r(9), 9, Material.GOLD_BLOCK, 0.4f);
                      V.shock(c, base, c.r(6), 7, Material.WHITE_CONCRETE, 0.2f);
                      c.sfx(base, "minecraft:entity.generic.explode", 0.9f, 1.5f);
                      for (LivingEntity e : c.foes(base, c.r(8))) {
                          c.hurt(e, c.dmg(2.5));
                          c.push(e, Fx.away(base, e.getLocation()).multiply(1.1).setY(0.45));
                      }
                  }
              });
          });

        // ================================================================= B
        r('B', "The Balance", "#CFD8DC", BossBar.Color.WHITE,
          "Scales of Motion", "Shift the balance of speed: you surge forward while foes in the area are slowed, struck by lines of force and one random piece of their armour turns to leather for 2-3 seconds.", 45, c -> {
              Location l = c.loc();
              c.self(PotionEffectType.SPEED, c.tk(5), 1);
              c.sfx(l, "minecraft:block.amethyst_block.chime", 1f, 0.6f);
              V.shock(c, l, c.r(8), 9, Material.LIGHT_GRAY_CONCRETE, 0.3f);
              V.shock(c, l, c.r(6), 7, Material.WHITE_CONCRETE, 0.15f);
              for (LivingEntity e : c.foes(l, c.r(8))) {
                  c.eff(e, PotionEffectType.SLOWNESS, c.tk(4), 1);
                  c.hurt(e, c.dmg(2));
                  V.line(c, l.clone().add(0, 1, 0), e.getEyeLocation(), 0.09f, Material.WHITE_CONCRETE, 8);
                  if (e instanceof Player vp) Temp.swapArmor(vp, 40 + new Random().nextInt(21));
              }
          },
          "Equilibrium", "Hang giant golden scales of judgement overhead. Half of all damage you take is reflected, nearby foes are weakened and slowed, and the scales pass judgement on one foe at a time.", 900, 120, c -> {
              int tot = c.ult.total;
              c.selfStatus("reflect", tot, 0.5);
              c.selfStatus("dmgin", tot, 0.8);
              c.sfx(c.loc(), "minecraft:block.anvil.land", 1f, 0.5f);
              final double R = c.r(14);
              V.shock(c, c.loc(), R, 12, Material.LIGHT_GRAY_CONCRETE, 0.4f);
              V.ringStatic(c, c.loc().add(0, 0.1, 0), UP, R, 48, 0.22f, Material.GOLD_BLOCK, 0);
              V.ringStatic(c, c.loc().add(0, 0.1, 0), UP, R * 0.93, 44, 0.1f, Material.WHITE_CONCRETE, 0);
              Vector f = c.flat();
              final Vector side = new Vector(-f.getZ(), 0, f.getX());
              Location o = c.loc();
              Location o1 = o.clone().add(0, 1, 0);
              final BlockDisplay beam = c.keep(V.rod(o, o1, 0.26f, Material.GOLD_BLOCK), 0);
              final BlockDisplay beamCore = c.keep(V.rod(o, o1, 0.12f, Material.WHITE_CONCRETE), 0);
              final BlockDisplay post = c.keep(V.rod(o, o1, 0.42f, Material.GOLD_BLOCK), 0);
              final BlockDisplay postCore = c.keep(V.rod(o, o1, 0.2f, Material.WHITE_CONCRETE), 0);
              final BlockDisplay finial = c.keep(Fx.block(o, Material.GOLD_BLOCK, 0.7f, 0.7f, 0.7f), 0);
              final BlockDisplay capL = c.keep(Fx.block(o, Material.GOLD_BLOCK, 0.5f, 0.5f, 0.5f), 0);
              final BlockDisplay capR = c.keep(Fx.block(o, Material.GOLD_BLOCK, 0.5f, 0.5f, 0.5f), 0);
              final BlockDisplay[] chain = new BlockDisplay[6];
              for (int k = 0; k < 6; k++) chain[k] = c.keep(V.rod(o, o1, 0.05f, Material.IRON_BLOCK), 0);
              final List<BlockDisplay> ringL = V.ringStatic(c, o, UP, 1.5, 16, 0.12f, Material.GOLD_BLOCK, 0);
              final List<BlockDisplay> ringR = V.ringStatic(c, o, UP, 1.5, 16, 0.12f, Material.GOLD_BLOCK, 0);
              final BlockDisplay discL = c.keep(Fx.block(o, Material.QUARTZ_BLOCK, 2.1f, 0.14f, 2.1f), 0);
              final BlockDisplay discR = c.keep(Fx.block(o, Material.BLACK_CONCRETE, 2.1f, 0.14f, 2.1f), 0);
              final BlockDisplay orbL = c.keep(Fx.block(o, Material.SEA_LANTERN, 0.7f, 0.7f, 0.7f), 0);
              final BlockDisplay orbR = c.keep(Fx.block(o, Material.PURPLE_CONCRETE, 0.7f, 0.7f, 0.7f), 0);
              orbL.setGlowing(true);
              orbL.setGlowColorOverride(Color.WHITE);
              orbR.setGlowing(true);
              orbR.setGlowColorOverride(Color.fromRGB(170, 70, 255));
              Fx.setYawBlock(finial, 0.7f, 0.7f, 0.7f, Math.PI / 4);
              for (BlockDisplay d : new BlockDisplay[]{beam, beamCore, post, postCore, finial, capL, capR, discL, discR, orbL, orbR}) V.smooth(d, 2, 2);
              for (BlockDisplay d : chain) V.smooth(d, 2, 2);
              smoothAll(ringL, 2);
              smoothAll(ringR, 2);
              final Map<UUID, Integer> judged = new HashMap<>();
              final double[] kick = {0};
              c.during(2, i -> {
                  Location pv = c.loc().add(0, 7.0, 0);
                  double phi = Math.sin(i * 0.05) * 0.28 + kick[0];
                  kick[0] *= 0.9;
                  double cs = Math.cos(phi) * 3.8, sn = Math.sin(phi) * 3.8;
                  Location eL = pv.clone().add(side.clone().multiply(-cs)).add(0, -sn, 0);
                  Location eR = pv.clone().add(side.clone().multiply(cs)).add(0, sn, 0);
                  V.setRod(beam, eL, eR, 0.26f);
                  V.setRod(beamCore, eL, eR, 0.12f);
                  V.setRod(post, pv.clone().add(0, -3.0, 0), pv.clone().add(0, 1.0, 0), 0.42f);
                  V.setRod(postCore, pv.clone().add(0, -3.0, 0), pv.clone().add(0, 1.0, 0), 0.2f);
                  Fx.mv(finial, pv.clone().add(0, 1.5, 0));
                  Fx.mv(capL, eL);
                  Fx.mv(capR, eR);
                  Location pL = eL.clone().add(0, -3.4, 0), pR = eR.clone().add(0, -3.4, 0);
                  for (int k = 0; k < 3; k++) {
                      double a = k * Math.PI * 2 / 3;
                      V.setRod(chain[k], eL, pL.clone().add(Math.cos(a) * 1.5, 0.05, Math.sin(a) * 1.5), 0.05f);
                      V.setRod(chain[k + 3], eR, pR.clone().add(Math.cos(a) * 1.5, 0.05, Math.sin(a) * 1.5), 0.05f);
                  }
                  V.placeRing(ringL, pL, UP, 1.5, 0.12f);
                  V.placeRing(ringR, pR, UP, 1.5, 0.12f);
                  Fx.mv(discL, pL.clone().add(0, -0.02, 0));
                  Fx.mv(discR, pR.clone().add(0, -0.02, 0));
                  Fx.mv(orbL, pL.clone().add(0, 0.55, 0));
                  Fx.mv(orbR, pR.clone().add(0, 0.55, 0));
                  if (i % 20 == 0) {
                      for (LivingEntity e : c.foes(c.loc(), R)) {
                          c.eff(e, PotionEffectType.WEAKNESS, 60, 0);
                          c.eff(e, PotionEffectType.SLOWNESS, 60, 0);
                      }
                  }
                  // judgement: ONE foe every 2 seconds, and nobody more than once per 6 seconds
                  if (i % 20 == 10) {
                      LivingEntity pick = null;
                      int best = Integer.MAX_VALUE;
                      for (LivingEntity e : c.foes(c.loc(), R)) {
                          int last = judged.getOrDefault(e.getUniqueId(), -9999);
                          if (i - last >= 60 && last < best) { best = last; pick = e; }
                      }
                      if (pick != null) {
                          judged.put(pick.getUniqueId(), i);
                          kick[0] = kick[0] > 0 ? -0.35 : 0.35;
                          V.line(c, kick[0] > 0 ? pR : pL, pick.getEyeLocation(), 0.1f, Material.WHITE_CONCRETE, 8);
                          V.line(c, pv.clone().add(0, 1.5, 0), pick.getEyeLocation(), 0.2f, Material.YELLOW_STAINED_GLASS, 8);
                          V.shock(c, pick.getLocation(), 2.0, 6, Material.GOLD_BLOCK, 0.15f);
                          c.hurt(pick, c.dmg(2.0));
                          c.sfx(pick.getLocation(), "minecraft:block.amethyst_block.chime", 1f, 0.7f);
                      }
                  }
              });
          });

        // ================================================================= C
        r('C', "The Chrono", "#5CE1E6", BossBar.Color.BLUE,
          "Rewind", "Spin a clock backwards and snap back to where you stood a few seconds ago, recovering the health you had then.", 60, c -> {
              Deque<Soulbound.Snap> h = c.pl.history.get(c.id());
              if (h == null || h.isEmpty()) { c.fail("Not enough time has passed to rewind."); return; }
              Soulbound.Snap s = h.peekFirst();
              Location from = c.loc();
              V.shock(c, from, 3.5, 8, c.conc(), 0.2f);
              clock(c, from.clone().add(0, 1.6, 0), c.flat(), 1.3, 10, -0.5, 24);
              c.p.teleport(s.loc);
              c.p.setFallDistance(0f);
              c.heal(Math.max(0, s.health - c.p.getHealth()));
              V.shock(c, c.loc(), 3.5, 8, c.conc(), 0.2f);
              V.line(c, from.clone().add(0, 1, 0), c.loc().add(0, 1, 0), 0.12f, c.glass(), 10);
              Fx.p(c.loc().add(0, 1, 0), Particle.REVERSE_PORTAL, 40, 0.5, 0.2);
              c.sfx(c.loc(), "minecraft:block.respawn_anchor.charge", 1f, 1.5f);
          },
          "Za Warudo", "Time slows to a crawl. A giant golden clock appears and every foe nearby is dragged into slow motion while you move and strike freely.", 1200, 75, c -> {
              Location center = c.loc();
              double R = c.r(32);
              int tot = c.ult.total;
              Set<UUID> seen = new HashSet<>();
              c.self(PotionEffectType.SPEED, tot, 1);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.selfStatus("dmgout", tot, 1.2);
              c.sfx(center, "minecraft:entity.warden.sonic_boom", 2f, 0.7f);
              V.shock(c, center, R, 20, Material.GOLD_BLOCK, 0.5f);
              V.shock(c, center, R * 0.6, 14, Material.WHITE_CONCRETE, 0.3f);
              clock(c, center.clone().add(0, 11, 0), c.flat(), 6.0, Math.max(1, tot / 2), 0.1, 0);
              Runnable scan = () -> {
                  for (LivingEntity e : c.foes(center, R)) {
                      // slow, NOT frozen: they can still move and fight, just in slow motion
                      c.eff(e, PotionEffectType.SLOWNESS, 50, 3);
                      if (seen.add(e.getUniqueId())) V.shock(c, e.getLocation(), 1.6, 6, Material.GOLD_BLOCK, 0.12f);
                  }
              };
              scan.run();
              c.during(10, i -> {
                  scan.run();
                  if (i % 4 == 0) V.shock(c, c.loc(), 6, 10, c.conc(), 0.12f);
              });
          });

        // ================================================================= D
        r('D', "The Decay", "#6B8E23", BossBar.Color.GREEN,
          "Withering Spike", "Hurl a green thorn spike at the foe under your crosshair: it sticks into their body for 3-4 seconds, hurting them every half second. No target under your crosshair = no throw.", 45, c -> {
              final LivingEntity t = c.aim(24);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              final Location from = c.eye().add(c.dir().multiply(0.8)).add(0, -0.3, 0);
              c.sfx(from, "minecraft:entity.wither.shoot", 0.8f, 1.6f);
              final BlockDisplay shaft = c.keep(V.rod(from, from.clone().add(0, 0.5, 0), 0.22f, Material.GREEN_CONCRETE), 140);
              final BlockDisplay tip = c.keep(V.rod(from, from.clone().add(0, 0.5, 0), 0.1f, Material.LIME_CONCRETE), 140);
              final int flight = 6;
              c.repeat(1, flight, i -> {
                  double u = (i + 1) / (double) flight;
                  Location b = t.isValid() ? t.getLocation().add(0, 1.0, 0) : from.clone().add(c.dir().multiply(10));
                  Vector dv = b.toVector().subtract(from.toVector());
                  final Vector dn = dv.lengthSquared() > 1e-4 ? dv.clone().normalize() : c.dir();
                  Location head = from.clone().add(dv.clone().multiply(u));
                  V.setRod(shaft, head.clone().subtract(dn.clone().multiply(1.3)), head, 0.22f);
                  V.setRod(tip, head.clone().subtract(dn.clone().multiply(0.4)), head.clone().add(dn.clone().multiply(0.35)), 0.1f);
                  Fx.dust(head, c.col, 1.2f, 3, 0.05);
                  if (i == flight - 1) {
                      c.hurt(t, c.dmg(2.5));
                      c.sfx(t.getLocation(), "minecraft:entity.arrow.hit", 1f, 0.6f);
                      Fx.burst(head, c.col, 25, 0.3);
                      // the spike stays stuck in the body for 3.5 seconds
                      c.repeat(2, 35, q -> {
                          if (!t.isValid() || t.isDead()) { Fx.rm(shaft); Fx.rm(tip); return; }
                          Location body = t.getLocation().add(0, 1.1, 0);
                          V.setRod(shaft, body.clone().subtract(dn.clone().multiply(1.1)), body.clone().add(dn.clone().multiply(0.1)), 0.22f);
                          V.setRod(tip, body.clone().subtract(dn.clone().multiply(0.2)), body.clone().add(dn.clone().multiply(0.45)), 0.1f);
                          if (q % 5 == 4) {
                              c.hurtStill(t, c.dmg(0.8));
                              Fx.dust(body, c.col, 1.4f, 6, 0.3);
                          }
                          if (q == 34) { V.shrinkRod(shaft, 3); V.shrinkRod(tip, 3); }
                      });
                  }
              });
          },
          "Rot Dominion", "A huge domain of decay blooms and the ground turns green: foes wither, starve and weaken inside it, bone spikes erupt under them every few seconds and the thorny ground hurts them a little whenever they walk.", 1020, 90, c -> {
              Location center = c.loc();
              double R = c.r(26);
              int tot = c.ult.total;
              Random rnd = new Random();
              c.sfx(center, "minecraft:entity.wither.spawn", 1f, 0.6f);
              c.selfStatus("dmgin", tot, 0.8);
              c.self(PotionEffectType.REGENERATION, tot, 0);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              V.shock(c, center, R, 16, c.conc(), 0.4f);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, R, 48, 0.25f, Material.MOSS_BLOCK, 0);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, R * 0.55, 32, 0.2f, c.conc(), 0);
              // the domain floor turns green (client-side only, restored when the ultimate ends)
              fakeFloor(c, center, R, new Material[]{Material.MOSS_BLOCK, Material.GREEN_CONCRETE, Material.GREEN_TERRACOTTA, Material.MOSS_BLOCK, Material.LIME_TERRACOTTA, Material.GREEN_CONCRETE_POWDER});
              // thorns in the ground: walking inside the domain hurts (about 1 heart per 2 seconds of walking, ignores armour)
              final Map<UUID, double[]> walk = new HashMap<>();
              c.during(4, i -> {
                  for (LivingEntity e : c.foes(center, R)) {
                      Location wl = e.getLocation();
                      double[] w = walk.computeIfAbsent(e.getUniqueId(), k -> new double[]{wl.getX(), wl.getZ(), 0});
                      double mv = Math.hypot(wl.getX() - w[0], wl.getZ() - w[1]);
                      w[0] = wl.getX();
                      w[1] = wl.getZ();
                      if (mv > 0.12 && mv < 3.0 && e.isOnGround()) w[2] += 4;
                      if (w[2] >= 10) {
                          w[2] -= 10;
                          c.drain(e, 0.5 * c.dm);
                          V.earthPillar(c, wl, 0.45f, 1.5f, Material.GREEN_CONCRETE, Material.LIME_CONCRETE, 2, 4, 4);
                          e.getWorld().playSound(wl, "minecraft:block.sweet_berry_bush.pick_berries", 0.8f, 0.7f);
                      }
                  }
              });
              for (int k = 0; k < 10; k++) {
                  double a = rnd.nextDouble() * Math.PI * 2;
                  double rr = Math.sqrt(rnd.nextDouble()) * R;
                  final float size = 2.5f + rnd.nextFloat() * 3f;
                  final BlockDisplay patch = c.keep(Fx.blockBase(center.clone().add(Math.cos(a) * rr, 0.02, Math.sin(a) * rr), Material.MOSS_BLOCK, 0.5f, 0.08f, 0.5f), 0);
                  V.later(2 + k * 3, () -> Fx.resizeBase(patch, size, 0.08f, size, 12));
              }
              c.during(10, i -> {
                  List<LivingEntity> fs = c.foes(center, R);
                  for (LivingEntity e : fs) {
                      c.eff(e, PotionEffectType.HUNGER, 40, 3);
                      c.eff(e, PotionEffectType.WEAKNESS, 40, 1);
                      c.eff(e, PotionEffectType.SLOWNESS, 40, 0);
                      if (i % 30 == 0) c.eff(e, PotionEffectType.WITHER, 60, 0);
                  }
                  // bone spikes: a couple of foes every 4 seconds, with a short warning before they hit
                  if (i % 20 == 0 && !fs.isEmpty()) {
                      for (int k = 0; k < Math.min(2, fs.size()); k++) {
                          final Location at = fs.get(rnd.nextInt(fs.size())).getLocation();
                          V.ring(c, at, 1.8, 0.7, 12, Material.WHITE_CONCRETE, 0.1f);
                          c.later(12, () -> {
                              V.earthPillar(c, at, 0.9f, 4.5f, Material.BONE_BLOCK, Material.WHITE_CONCRETE, 3, 8, 8);
                              at.getWorld().playSound(at, "minecraft:entity.skeleton.hurt", 1f, 0.6f);
                              for (LivingEntity e : c.foes(at, 1.8)) {
                                  c.hurt(e, c.dmg(3));
                                  c.push(e, new Vector(0, 0.6, 0));
                              }
                          });
                      }
                  }
                  for (int k = 0; k < 20; k++) {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = Math.sqrt(rnd.nextDouble()) * R;
                      Location pt = center.clone().add(Math.cos(a) * rr, 0.3 + rnd.nextDouble() * 0.6, Math.sin(a) * rr);
                      Fx.dust(pt, c.col, 1.8f, 1, 0);
                      Fx.p(pt, Particle.SOUL, 1, 0.1, 0.02);
                  }
              });
          });

        // ================================================================= E
        r('E', "The Explosion", "#FF9100", BossBar.Color.YELLOW,
          "Detonate", "Mark the foe under your crosshair with a collapsing rune; after a heartbeat it detonates (no block damage) with heavy damage and knockback. Only that foe is hurt, even if others stand nearby. No target = no detonation.", 90, c -> {
              final LivingEntity t = c.aim(22);
              if (t == null) { c.fail("No target detected."); return; }
              final Location at = t.getLocation();
              c.sfx(c.loc(), "minecraft:entity.blaze.shoot", 1f, 0.8f);
              V.ring(c, at, 3.4, 0.6, 24, c.conc(), 0.2f);
              V.ring(c, at, 2.2, 0.4, 24, Material.WHITE_CONCRETE, 0.12f);
              c.repeat(1, 24, i -> {
                  Location pos = t.isValid() ? t.getLocation() : at;
                  Fx.p(pos.clone().add(0, 1, 0), Particle.FLAME, 3, 0.4, 0.02);
                  if (i == 23) {
                      pos.getWorld().spawnParticle(Particle.EXPLOSION, pos, 1, 0, 0, 0, 0);
                      Fx.burst(pos, c.col, 40, 0.5);
                      pos.getWorld().playSound(pos, "minecraft:entity.generic.explode", 1.2f, 0.9f);
                      V.impact(c, pos, c.r(4.5), Material.ORANGE_CONCRETE, FIRE_DEBRIS);
                      if (t.isValid()) {
                          c.hurt(t, c.dmg(7));
                          c.push(t, Fx.away(c.loc(), t.getLocation()).multiply(0.9).setY(0.55));
                      }
                  }
              });
          },
          "Mass Detonation", "Meteors fall from the sky at random. Every impact is marked by a red warning ring a moment before it lands, so you can run. You are fire-proof and resistant.", 1080, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.FIRE_RESISTANCE, tot, 0);
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              Random rnd = new Random();
              final int[] wait = {6};
              c.sfx(c.loc(), "minecraft:entity.ender_dragon.growl", 2f, 1.2f);
              c.during(5, i -> {
                  if (--wait[0] > 0) return;
                  wait[0] = 6 + rnd.nextInt(6);   // a meteor every 1.5 - 2.75 seconds
                  Location base = c.loc();
                  List<LivingEntity> fs = c.foes(base, c.r(24));
                  Location at;
                  if (!fs.isEmpty() && rnd.nextInt(3) != 0) {
                      Location fl = fs.get(rnd.nextInt(fs.size())).getLocation();
                      at = fl.clone().add((rnd.nextDouble() - 0.5) * 5, 0, (rnd.nextDouble() - 0.5) * 5);
                  } else {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = 4 + rnd.nextDouble() * c.r(18);
                      at = base.clone().add(Math.cos(a) * rr, 0, Math.sin(a) * rr);
                  }
                  final Location tgt = at.clone();
                  tgt.setY(Ctx.groundY(at));
                  V.ring(c, tgt, 5.5, 1.2, 24, Material.RED_CONCRETE, 0.18f);
                  V.ringStatic(c, tgt.clone().add(0, 0.05, 0), UP, c.r(4.5), 24, 0.12f, Material.RED_CONCRETE, 26);
                  tgt.getWorld().playSound(tgt, "minecraft:block.note_block.bell", 1.2f, 0.6f);
                  c.later(24, () -> meteor(c, tgt.clone().add(8, 26, 5), tgt, Material.MAGMA_BLOCK, Material.ORANGE_STAINED_GLASS, c.r(4.5), c.dmg(5), FIRE_DEBRIS));
              });
          });

        // ================================================================= F
        r('F', "The Flame", "#DD2C00", BossBar.Color.RED,
          "Flame Burst", "Erupt in a ring of fire with pillars of flame: you gain fire resistance, nearby foes burn and are thrown back.", 60, c -> {
              Location l = c.loc();
              c.self(PotionEffectType.FIRE_RESISTANCE, c.tk(10), 0);
              c.sfx(l, "minecraft:entity.blaze.shoot", 1.2f, 0.7f);
              V.shock(c, l, c.r(7), 9, Material.ORANGE_CONCRETE, 0.4f);
              V.shock(c, l, c.r(5), 7, Material.YELLOW_CONCRETE, 0.25f);
              for (int k = 0; k < 10; k++) {
                  double a = Math.PI * 2 * k / 10;
                  Location p = l.clone().add(Math.cos(a) * c.r(5.5), 0, Math.sin(a) * c.r(5.5));
                  V.pillar(c, p, 0.8f, 3.5f + (k % 3), Material.YELLOW_CONCRETE, Material.ORANGE_STAINED_GLASS, 3, 7);
              }
              for (LivingEntity e : c.foes(l, c.r(6.5))) {
                  e.setFireTicks(c.tk(4));
                  c.hurt(e, c.dmg(3));
                  c.push(e, Fx.away(l, e.getLocation()).multiply(0.8).setY(0.35));
              }
          },
          "Sun Sovereign", "A burning sun with spinning rings and flares rises above you. Every few seconds it charges and fires a solar beam at one foe. You are the god of flame.", 1200, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.FIRE_RESISTANCE, tot, 0);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.selfStatus("dmgout", tot, 1.2);
              c.sfx(c.loc(), "minecraft:entity.ender_dragon.growl", 2f, 0.7f);
              V.shock(c, c.loc(), c.r(22), 16, Material.ORANGE_CONCRETE, 0.45f);
              Location topBase = c.loc().add(0, 15, 0);
              final BlockDisplay core = c.keep(Fx.block(topBase, Material.MAGMA_BLOCK, 4.5f, 4.5f, 4.5f), 0);
              final BlockDisplay shell = c.keep(Fx.block(topBase, Material.ORANGE_STAINED_GLASS, 6.4f, 6.4f, 6.4f), 0);
              V.smooth(core, 4, 4);
              V.smooth(shell, 4, 4);
              final List<BlockDisplay> g1 = V.ringStatic(c, topBase, new Vector(1, 0, 0), 5.5, 16, 0.22f, Material.YELLOW_CONCRETE, 0);
              final List<BlockDisplay> g2 = V.ringStatic(c, topBase, new Vector(0, 0, 1), 5.5, 16, 0.22f, Material.ORANGE_CONCRETE, 0);
              final List<BlockDisplay> g3 = V.ringStatic(c, topBase, new Vector(0, 1, 0), 5.5, 16, 0.22f, Material.RED_CONCRETE, 0);
              final List<BlockDisplay> flares = V.rays(c, topBase, 14, Material.ORANGE_CONCRETE, 0.3f, 0);
              smoothAll(g1, 4);
              smoothAll(g2, 4);
              smoothAll(g3, 4);
              smoothAll(flares, 4);
              final Random rnd = new Random();
              final int[] wait = {10};
              final Map<UUID, Integer> last = new HashMap<>();
              c.during(4, i -> {
                  final Location top = c.loc().add(0, 15, 0);
                  Fx.mv(core, top);
                  Fx.mv(shell, top);
                  double a = i * 0.09;
                  V.placeRing(g1, top, new Vector(Math.cos(a), Math.sin(a), 0.1), 5.6, 0.22f);
                  V.placeRing(g2, top, new Vector(0.1, Math.cos(a * 1.3), Math.sin(a * 1.3)), 5.6, 0.22f);
                  V.placeRing(g3, top, new Vector(Math.sin(a), 0.4, Math.cos(a)), 5.6, 0.22f);
                  for (int k = 0; k < flares.size(); k++) {
                      double aa = k * Math.PI * 2 / flares.size() + i * 0.05;
                      double el = Math.sin(k * 1.7 + i * 0.2) * 0.9;
                      double len = 6.5 + Math.sin(i * 0.4 + k) * 1.8;
                      Vector dir = new Vector(Math.cos(aa) * Math.cos(el), Math.sin(el), Math.sin(aa) * Math.cos(el));
                      V.setRod(flares.get(k), top.clone().add(dir.clone().multiply(3.3)), top.clone().add(dir.clone().multiply(3.3 + len * 0.5)), 0.3f);
                  }
                  // one solar beam every 2-3 seconds, one foe at a time, nobody twice within 8 seconds
                  if (--wait[0] > 0) return;
                  LivingEntity pick = null;
                  int best = Integer.MAX_VALUE;
                  for (LivingEntity e : c.foes(c.loc(), c.r(22))) {
                      int l = last.getOrDefault(e.getUniqueId(), -9999);
                      if (i - l >= 40 && l < best) { best = l; pick = e; }
                  }
                  if (pick == null) { wait[0] = 5; return; }
                  wait[0] = 10 + rnd.nextInt(6);
                  last.put(pick.getUniqueId(), i);
                  final LivingEntity tgt = pick;
                  V.ring(c, tgt.getLocation(), 3.4, 0.8, 20, Material.ORANGE_CONCRETE, 0.16f);
                  c.sfx(top, "minecraft:block.respawn_anchor.charge", 1.5f, 0.8f);
                  c.repeat(2, 10, q -> {
                      if (!tgt.isValid()) return;
                      V.line(c, top, tgt.getLocation().add(0, 1, 0), 0.05f + 0.01f * q, Material.YELLOW_CONCRETE, 2);
                  });
                  c.later(22, () -> {
                      if (!tgt.isValid()) return;
                      Location at = tgt.getLocation();
                      V.line(c, top, at.clone().add(0, 1, 0), 0.9f, Material.ORANGE_STAINED_GLASS, 6);
                      V.line(c, top, at.clone().add(0, 1, 0), 0.35f, Material.WHITE_CONCRETE, 6);
                      V.impact(c, at, 3.5, Material.ORANGE_CONCRETE, FIRE_DEBRIS);
                      c.sfx(at, "minecraft:entity.generic.explode", 1.2f, 0.8f);
                      for (LivingEntity e : c.foes(at, 2.5)) {
                          c.hurt(e, c.dmg(4.5));
                          e.setFireTicks(80);
                      }
                  });
              });
          });

        // ================================================================= G
        r('G', "The Gale", "#1DE9B6", BossBar.Color.GREEN,
          "Gale Slash", "Dash in the direction you are looking - forward, or straight up if you look up - leaving a trail of wind that launches everything you pass through.", 60, c -> {
              final Vector d = c.dir();
              c.sfx(c.loc(), "minecraft:entity.player.attack.sweep", 1.2f, 0.7f);
              Vector vel = d.clone().multiply(2.0);
              if (vel.getY() < 0.1) vel.setY(0.1);
              c.p.setVelocity(vel);
              V.shock(c, c.loc(), 4, 7, c.conc(), 0.25f);
              Set<UUID> hit = new HashSet<>();
              c.repeat(1, 10, i -> {
                  Location here = c.loc().add(0, 1, 0);
                  Fx.disc(here, d, 1.6, 24, c.col, 1.4f);
                  Fx.p(here, Particle.CLOUD, 4, 0.3, 0.02);
                  for (LivingEntity e : c.foes(here, 2.6)) {
                      if (!hit.add(e.getUniqueId())) continue;
                      c.hurt(e, c.dmg(4));
                      c.push(e, new Vector(0, 0.7, 0).add(d.clone().multiply(0.5)));
                      c.eff(e, PotionEffectType.SLOWNESS, 30, 1);
                  }
              });
          },
          "Tempest Sovereign", "Your blade rides a 3-hit wind cycle. Hit 1: the foe is marked by a spinning cyan wind sigil, a wind icon and an outline. Hit 2: a sharp wind slash follows the blow and tames knockback so they stay in the fight. Hit 3: a crescent wind slash bursts from the blade for bonus damage with no extra knockback.", 1020, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.SPEED, tot, 1);
              c.sfx(c.loc(), "minecraft:entity.ender_dragon.flap", 2f, 0.6f);
              V.shock(c, c.loc(), c.r(10), 12, c.conc(), 0.4f);
              final int[] step = {0};
              final int[] markedAt = {0};
              final LivingEntity[] marked = {null};
              final ItemDisplay[] icon = {null};
              final List<BlockDisplay> ring = new ArrayList<>();
              final BlockDisplay[] spokes = new BlockDisplay[3];
              final int[] now = {0};
              final Runnable clear = () -> {
                  for (BlockDisplay d : ring) Fx.rm(d);
                  ring.clear();
                  for (int k = 0; k < 3; k++) { Fx.rm(spokes[k]); spokes[k] = null; }
                  Fx.rm(icon[0]);
                  icon[0] = null;
                  marked[0] = null;
                  step[0] = 0;
              };
              c.onEnd(clear);
              c.ult.onHit = victim -> {
                  if (!victim.isValid()) return;
                  if (marked[0] != null && !victim.equals(marked[0])) clear.run();   // a new foe restarts the cycle
                  int s = step[0] + 1;
                  if (s == 1) {
                      marked[0] = victim;
                      c.eff(victim, PotionEffectType.GLOWING, 120, 0);
                      Location g = victim.getLocation().add(0, 0.1, 0);
                      ring.addAll(V.ringStatic(c, g, UP, 1.3, 16, 0.1f, c.conc(), 0));
                      for (int k = 0; k < 3; k++) spokes[k] = c.keep(V.rod(g, g.clone().add(0, 0.1, 0), 0.1f, Material.WHITE_CONCRETE), 0);
                      icon[0] = c.keep(Fx.item(victim.getLocation().add(0, victim.getHeight() + 0.7, 0), c.pl.items.wind(), 0.6f), 0);
                      icon[0].setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                      V.smooth(icon[0], 2, 2);
                      c.sfx(g, "minecraft:entity.phantom.flap", 1.2f, 1.6f);
                  } else if (s == 2) {
                      Location o = c.eye().add(c.dir().multiply(1.6)).add(0, -0.3, 0);
                      V.slash(c, o, c.dir(), 2.8, 25, c.conc(), 0.22f, 6);
                      c.sfx(o, "minecraft:entity.player.attack.sweep", 1.2f, 1.5f);
                      AttributeInstance kb = victim.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
                      if (kb != null) {
                          final double old = kb.getBaseValue();
                          kb.setBaseValue(Math.max(old, 0.6));   // slightly less knockback: they stay within the fight
                          Bukkit.getScheduler().runTask(c.pl, () -> {
                              AttributeInstance k2 = victim.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
                              if (k2 != null) k2.setBaseValue(old);
                          });
                      }
                      c.later(1, () -> c.hurtStill(victim, c.dmg(1.5)));
                  } else {
                      Location o = c.eye().add(c.dir().multiply(1.8)).add(0, -0.3, 0);
                      V.slash(c, o, c.dir(), 3.6, 0, c.conc(), 0.5f, 8);
                      V.slash(c, o, c.dir(), 3.0, 0, Material.WHITE_CONCRETE, 0.2f, 8);
                      c.sfx(o, "minecraft:entity.player.attack.crit", 1.2f, 1.3f);
                      Fx.p(victim.getLocation().add(0, 1, 0), Particle.CLOUD, 20, 0.4, 0.1);
                      c.later(1, () -> c.hurtStill(victim, c.dmg(4)));   // bonus damage, no extra knockback
                      clear.run();
                      return;
                  }
                  step[0] = s;
                  markedAt[0] = now[0];
              };
              c.during(2, i -> {
                  now[0] = i;
                  LivingEntity m = marked[0];
                  if (m == null) return;
                  if (!m.isValid() || m.isDead() || i - markedAt[0] > 60) { clear.run(); return; }
                  Location g = m.getLocation().add(0, 0.1, 0);
                  V.placeRing(ring, g, UP, 1.3, 0.1f);
                  double a = i * 0.35;
                  for (int k = 0; k < 3; k++) {
                      double ang = a + k * 2.094;
                      V.setRod(spokes[k], g, g.clone().add(Math.cos(ang) * 1.3, 0, Math.sin(ang) * 1.3), 0.1f);
                  }
                  Fx.mv(icon[0], m.getLocation().add(0, m.getHeight() + 0.7, 0));
                  Fx.dust(g.clone().add(Math.cos(a) * 1.3, 0.2, Math.sin(a) * 1.3), c.col, 1.3f, 2, 0.05);
              });
          });

        // ================================================================= H
        r('H', "The Hunt", "#B71C1C", BossBar.Color.RED,
          "Mark the Prey", "Aim at a foe and a beam of red particles curls from you to them and brands them with a red skull: they glow and slow, and you strike harder and faster against them. No target under your crosshair = no mark.", 60, c -> {
              final LivingEntity t = c.aim(30);
              if (t == null) { c.fail("Aim your crosshair at a target to mark it."); return; }
              c.eff(t, PotionEffectType.GLOWING, c.tk(8), 0);
              c.eff(t, PotionEffectType.SLOWNESS, c.tk(4), 0);
              c.self(PotionEffectType.SPEED, c.tk(8), 1);
              c.selfStatus("dmgout", c.tk(8), 1.3);
              c.sfx(c.loc(), "minecraft:entity.wolf.growl", 1.2f, 0.7f);
              // a curved beam of particles from the user to the target
              final Location a = c.eye().add(0, -0.35, 0);
              Vector sd = c.dir().crossProduct(new Vector(0, 1, 0));
              if (sd.lengthSquared() < 1e-4) sd = new Vector(1, 0, 0);
              final Vector side = sd.normalize();
              final int steps = 14;
              final int life = c.tk(8);
              c.repeat(1, steps, i -> {
                  Location b = t.isValid() ? t.getEyeLocation() : a.clone().add(c.dir().multiply(10));
                  double dist = a.distance(b);
                  Location ctrl = a.clone().add(b).multiply(0.5).add(side.clone().multiply(dist * 0.35)).add(0, dist * 0.15, 0);
                  double u = (i + 1) / (double) steps;
                  for (double s = Math.max(0, u - 0.25); s <= u; s += 0.025) {
                      double k = 1 - s;
                      Vector pv = a.toVector().multiply(k * k).add(ctrl.toVector().multiply(2 * k * s)).add(b.toVector().multiply(s * s));
                      Location p = pv.toLocation(c.w());
                      Fx.dust(p, Color.fromRGB(210, 15, 15), 1.2f, 2, 0.03);
                      if (s > u - 0.05) Fx.p(p, Particle.SOUL_FIRE_FLAME, 1, 0.05, 0.01);
                  }
                  if (i == steps - 1) {
                      // flat 2D red skull floating above the marked foe
                      final ItemDisplay skull = c.keep(Fx.item(t.getLocation().add(0, t.getHeight() + 0.6, 0), c.pl.items.skull(), 0.75f), life + 10);
                      skull.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
                      V.smooth(skull, 2, 2);
                      c.sfx(t.getLocation(), "minecraft:entity.wither.ambient", 0.8f, 1.4f);
                      c.repeat(2, Math.max(1, life / 2), q -> {
                          if (!t.isValid()) { Fx.rm(skull); return; }
                          Fx.mv(skull, t.getLocation().add(0, t.getHeight() + 0.6 + Math.sin(q * 0.4) * 0.06, 0));
                      });
                      c.later(life, () -> Fx.rm(skull));
                  }
              });
          },
          "Wild Hunt", "Draw a blood pentagram and summon 5 wither skeletons in diamond armour (Protection III) that hunt every foe down; you gain speed and strength.", 1080, 120, c -> {
              int n = 5;
              int tot = c.ult.total;
              Location center = c.loc();
              Random rnd = new Random();
              double rr = c.r(6);
              V.shock(c, center, rr * 1.8, 12, Material.RED_CONCRETE, 0.4f);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, rr, 36, 0.2f, Material.RED_CONCRETE, 0);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, rr * 1.1, 40, 0.1f, Material.WHITE_CONCRETE, 0);
              Location[] star = new Location[5];
              for (int k = 0; k < 5; k++) {
                  double a = Math.PI * 2 * k / 5 - Math.PI / 2;
                  star[k] = center.clone().add(Math.cos(a) * rr, 0.12, Math.sin(a) * rr);
              }
              for (int k = 0; k < 5; k++) c.keep(V.rod(star[k], star[(k + 2) % 5], 0.16f, Material.RED_CONCRETE), 0);
              List<WitherSkeleton> pack = new ArrayList<>();
              for (int i = 0; i < n; i++) {
                  double a = Math.PI * 2 * i / n;
                  Location sp = center.clone().add(Math.cos(a) * 2.5, 0, Math.sin(a) * 2.5);
                  WitherSkeleton ws = c.minion(WitherSkeleton.class, sp, "Hunter of the Hunt", tot, m -> {
                      EntityEquipment eq = m.getEquipment();
                      if (eq != null) {
                          eq.setHelmet(prot3(Material.DIAMOND_HELMET));
                          eq.setChestplate(prot3(Material.DIAMOND_CHESTPLATE));
                          eq.setLeggings(prot3(Material.DIAMOND_LEGGINGS));
                          eq.setBoots(prot3(Material.DIAMOND_BOOTS));
                          eq.setItemInMainHand(new ItemStack(Material.STONE_SWORD));
                          eq.setHelmetDropChance(0f);
                          eq.setChestplateDropChance(0f);
                          eq.setLeggingsDropChance(0f);
                          eq.setBootsDropChance(0f);
                          eq.setItemInMainHandDropChance(0f);
                      }
                      m.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, tot, 0));
                  });
                  pack.add(ws);
                  V.pillar(c, sp, 0.7f, 7f, Material.WHITE_CONCRETE, Material.RED_STAINED_GLASS, 5, 18);
                  Fx.p(sp.clone().add(0, 1, 0), Particle.SOUL_FIRE_FLAME, 20, 0.3, 0.05);
              }
              c.self(PotionEffectType.SPEED, tot, 1);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.sfx(center, "minecraft:entity.wolf.howl", 2f, 0.6f);
              c.during(20, i -> {
                  c.hunt(pack, 32);
                  List<LivingEntity> fs = c.foes(c.loc(), c.r(30));
                  for (LivingEntity e : fs) c.eff(e, PotionEffectType.GLOWING, 40, 0);
                  if (i % 3 == 0 && !fs.isEmpty()) {
                      LivingEntity e = fs.get(rnd.nextInt(fs.size()));
                      V.slash(c, e.getLocation().add(0, 1, 0), e.getLocation().getDirection(), 2.5, rnd.nextInt(90) - 45, Material.RED_CONCRETE, 0.4f, 6);
                  }
              });
          });

        // ================================================================= I
        r('I', "The Ice", "#4FC3F7", BossBar.Color.BLUE,
          "Frost Nova", "Flash-freeze everything around you: a shockwave of frost and a ring of ice crystals erupt, and foes struck by the ice are rooted in place and cannot be knocked back.", 60, c -> {
              Location l = c.loc();
              double R = c.r(6.5);
              c.sfx(l, "minecraft:block.glass.break", 1f, 0.6f);
              c.sfx(l, "minecraft:entity.player.hurt_freeze", 1f, 0.8f);
              V.shock(c, l, R, 9, c.conc(), 0.35f);
              V.shock(c, l, R * 0.7, 7, Material.WHITE_CONCRETE, 0.2f);
              for (int k = 0; k < 10; k++) {
                  double a = Math.PI * 2 * k / 10;
                  Location b = l.clone().add(Math.cos(a) * R * 0.7, 0, Math.sin(a) * R * 0.7);
                  Location tip = b.clone().add(Math.cos(a) * 0.8, 3.2 + (k % 3) * 0.6, Math.sin(a) * 0.8);
                  V.line(c, b, tip, 0.55f, Material.BLUE_ICE, 28);
                  V.line(c, b.clone().add(0.3, 0, 0.3), tip.clone().add(-0.4, -0.9, 0), 0.3f, Material.PACKED_ICE, 28);
              }
              for (LivingEntity e : c.foes(l, R)) {
                  e.setFreezeTicks(e.getMaxFreezeTicks() + 20);
                  c.root(e, c.tk(3));
                  c.hurtStill(e, c.dmg(2.5));
                  Location g = e.getLocation();
                  V.line(c, g, g.clone().add(0.5, 2.4, 0.3), 0.45f, Material.BLUE_ICE, 36);
                  V.line(c, g, g.clone().add(-0.5, 2.0, -0.3), 0.4f, Material.BLUE_ICE, 36);
                  V.line(c, g, g.clone().add(0.1, 2.8, -0.5), 0.4f, Material.PACKED_ICE, 36);
              }
          },
          "Glacial Era", "Bring down an ice age: the ground turns to ice, a wall of colossal ice spikes erupts around the edge of the domain, and every 5 seconds foes are frozen solid in place for 2 seconds.", 1080, 90, c -> {
              Location center = c.loc();
              double R = c.r(22);
              int tot = c.ult.total;
              Random rnd = new Random();
              c.self(PotionEffectType.SPEED, tot, 1);
              c.selfStatus("dmgin", tot, 0.8);
              c.sfx(center, "minecraft:entity.player.hurt_freeze", 2f, 0.5f);
              V.shock(c, center, R, 16, c.conc(), 0.45f);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, R, 56, 0.3f, Material.LIGHT_BLUE_CONCRETE, 0);
              iceFloor(c, center, R);
              final int ns = 40;
              final BlockDisplay[] sp = new BlockDisplay[ns];
              final Location[] bs = new Location[ns];
              final double[] lx = new double[ns], lz = new double[ns], hs = new double[ns];
              final float[] th = new float[ns];
              for (int k = 0; k < ns; k++) {
                  double a = Math.PI * 2 * k / ns + (rnd.nextDouble() - 0.5) * 0.12;
                  double rr = R - 0.4 - rnd.nextDouble() * 1.2;   // right at the edge of the domain
                  bs[k] = center.clone().add(Math.cos(a) * rr, 0, Math.sin(a) * rr);
                  bs[k].setY(Ctx.groundY(bs[k]));
                  lx[k] = -Math.cos(a) * 3;
                  lz[k] = -Math.sin(a) * 3;
                  hs[k] = 6 + rnd.nextInt(10);
                  th[k] = 0.9f + rnd.nextFloat() * 1.0f;
                  sp[k] = c.keep(V.rod(bs[k], bs[k].clone().add(0, 0.3, 0), th[k], k % 3 == 0 ? Material.PACKED_ICE : Material.BLUE_ICE), 0);
              }
              c.repeat(1, 22, t -> {
                  double u = (t + 1) / 22.0;
                  double e = 1 - (1 - u) * (1 - u);
                  for (int k = 0; k < ns; k++) {
                      Location tip = bs[k].clone().add(lx[k] * e, hs[k] * e, lz[k] * e);
                      V.setRod(sp[k], bs[k], tip, th[k] * (float) (0.4 + 0.6 * e));
                  }
              });
              c.during(10, i -> {
                  for (int k = 0; k < 30; k++) {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = Math.sqrt(rnd.nextDouble()) * R;
                      Fx.p(center.clone().add(Math.cos(a) * rr, 4 + rnd.nextDouble() * 6, Math.sin(a) * rr), Particle.SNOWFLAKE, 1, 0.2, 0.01);
                  }
                  for (LivingEntity e : c.foes(center, R)) {
                      e.setFreezeTicks(e.getMaxFreezeTicks() + 40);
                      c.eff(e, PotionEffectType.SLOWNESS, 40, 1);
                      if (i % 4 == 0) c.hurtStill(e, c.dmg(1.0));
                      if (i % 10 == 9) {   // every 5 seconds: frozen solid for 2 seconds
                          c.freeze(e, 40);
                          c.keep(Fx.block(e.getLocation().add(0, 1, 0), Material.LIGHT_BLUE_STAINED_GLASS, 1.5f, 2.4f, 1.5f), 40);
                          V.shock(c, e.getLocation(), 1.8, 6, Material.WHITE_CONCRETE, 0.12f);
                          e.getWorld().playSound(e.getLocation(), "minecraft:block.glass.place", 1f, 0.6f);
                      }
                  }
              });
          });

        // ================================================================= J
        r('J', "The Jail", "#1E88E5", BossBar.Color.BLUE,
          "Cage", "Lock the foe under your crosshair inside a glowing blue prison cube; they cannot move or attack until it shatters.", 75, c -> {
              LivingEntity t = c.aim(22);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              int ticks = c.tk(3);
              Location at = t.getLocation().add(0, 1, 0);
              for (Entity en : Fx.cage(at, 1.7f, 2.6f, 0.12f, true)) c.keep(en, ticks);
              V.shock(c, t.getLocation(), 3, 8, Material.BLUE_CONCRETE, 0.25f);
              c.eff(t, PotionEffectType.SLOWNESS, ticks, 7);
              c.eff(t, PotionEffectType.JUMP_BOOST, ticks, 128);
              c.status(t, "frozen", ticks, 1);
              c.sfx(at, "minecraft:block.beacon.activate", 1f, 1.8f);
              Location lock = t.getLocation();
              c.repeat(2, Math.max(1, ticks / 2), i -> {
                  if (!t.isValid()) return;
                  Location tl = t.getLocation();
                  if (tl.distanceSquared(lock) > 1.2) {
                      lock.setYaw(tl.getYaw());
                      lock.setPitch(tl.getPitch());
                      t.teleport(lock);
                  }
              });
              c.later(ticks, () -> {
                  c.sfx(at, "minecraft:block.glass.break", 1.2f, 0.8f);
                  Fx.burst(at, c.col, 60, 0.8);
                  V.debris(at, 14, new Material[]{Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_CONCRETE, Material.WHITE_CONCRETE}, 0.9, 0.35f);
                  if (t.isValid()) c.hurt(t, c.dmg(3));
              });
          },
          "Judgement Prison", "Slam a gigantic prison cube down around you. While you stand inside, nobody in it can leave and nobody else can enter, and no projectile can cross its walls.", 1140, 90, c -> {
              Location cp = c.loc();
              int tot = c.ult.total;
              float W = (float) (c.r(13) * 2);
              double half = W / 2.0;
              double yMin = cp.getY() - 2;
              double yMax = cp.getY() - 2 + W;
              Location cc = new Location(cp.getWorld(), cp.getX(), cp.getY() - 2 + W / 2.0, cp.getZ());
              for (Entity en : Fx.cage(cc, W, W, 0.5f, true)) c.keep(en, 0);
              V.shock(c, cp, half * 1.4, 14, Material.BLUE_CONCRETE, 0.45f);
              Set<UUID> trapped = new HashSet<>();
              for (LivingEntity e : c.foes(cc, half * 1.5)) {
                  if (inBox(e.getLocation(), cc, half, yMin, yMax)) trapped.add(e.getUniqueId());
              }
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.self(PotionEffectType.SPEED, tot, 1);
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              c.selfStatus("dmgout", tot, 1.25);
              c.sfx(cp, "minecraft:block.anvil.land", 2f, 0.5f);
              c.sfx(cp, "minecraft:block.beacon.power_select", 2f, 0.7f);
              // projectiles: anything that crosses the walls (in or out) is destroyed
              final Map<UUID, Boolean> side = new HashMap<>();
              c.during(1, i -> {
                  Set<UUID> seen = new HashSet<>();
                  for (Entity en : cc.getWorld().getNearbyEntities(cc, half + 24, half + 24, half + 24)) {
                      if (!(en instanceof Projectile pr)) continue;
                      boolean in = inBox(pr.getLocation(), cc, half, yMin, yMax);
                      seen.add(pr.getUniqueId());
                      Boolean was = side.put(pr.getUniqueId(), in);
                      if (was != null && was != in) {
                          Fx.p(pr.getLocation(), Particle.END_ROD, 10, 0.2, 0.05);
                          pr.remove();
                      }
                  }
                  side.keySet().retainAll(seen);
              });
              // people: while the owner is inside, nobody leaves and nobody else enters
              c.during(2, i -> {
                  if (!inBox(c.loc(), cc, half, yMin, yMax)) return;
                  for (LivingEntity e : c.foes(cc, half * 1.8 + 6)) {
                      Location l = e.getLocation();
                      boolean in = inBox(l, cc, half, yMin, yMax);
                      if (trapped.contains(e.getUniqueId())) {
                          double mx = half - 0.8;
                          double nx = clamp(l.getX(), cc.getX() - mx, cc.getX() + mx);
                          double nz = clamp(l.getZ(), cc.getZ() - mx, cc.getZ() + mx);
                          double ny = clamp(l.getY(), yMin, yMax - 3);
                          if (nx != l.getX() || nz != l.getZ() || ny != l.getY()) {
                              Location to = new Location(l.getWorld(), nx, ny, nz, l.getYaw(), l.getPitch());
                              e.teleport(to);
                              e.setVelocity(new Vector(0, 0, 0));
                              Fx.burst(to.clone().add(0, 1, 0), c.col, 12, 0.3);
                          }
                          if (i % 25 == 0) {
                              c.eff(e, PotionEffectType.WEAKNESS, 60, 0);
                              c.eff(e, PotionEffectType.GLOWING, 60, 0);
                          }
                      } else if (in) {
                          double dxp = cc.getX() + half - l.getX();
                          double dxn = l.getX() - (cc.getX() - half);
                          double dzp = cc.getZ() + half - l.getZ();
                          double dzn = l.getZ() - (cc.getZ() - half);
                          double mn = Math.min(Math.min(dxp, dxn), Math.min(dzp, dzn));
                          Location to = l.clone();
                          if (mn == dxp) to.setX(cc.getX() + half + 2);
                          else if (mn == dxn) to.setX(cc.getX() - half - 2);
                          else if (mn == dzp) to.setZ(cc.getZ() + half + 2);
                          else to.setZ(cc.getZ() - half - 2);
                          e.teleport(to);
                      }
                  }
              });
              c.onEnd(() -> {
                  c.sfx(cc, "minecraft:block.glass.break", 2f, 0.5f);
                  Fx.burst(cc, c.col, 150, half * 0.5);
                  V.debris(cp.clone().add(0, 2, 0), 24, new Material[]{Material.LIGHT_BLUE_STAINED_GLASS, Material.BLUE_CONCRETE, Material.WHITE_CONCRETE}, 1.6, 0.6f);
              });
          });

        // ================================================================= K
        r('K', "The Kraken", "#00838F", BossBar.Color.BLUE,
          "Tidal Lash", "Crack a whip of living water at the foe under your crosshair: it yanks them to your feet and smashes them.", 60, c -> {
              final LivingEntity t = c.aim(20);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              c.sfx(c.loc(), "minecraft:entity.dolphin.splash", 1.2f, 0.7f);
              c.hurt(t, c.dmg(3.5));
              Vector pull = c.loc().toVector().subtract(t.getLocation().toVector());
              if (pull.lengthSquared() > 0.04) c.push(t, pull.normalize().multiply(1.3).setY(0.35));
              c.eff(t, PotionEffectType.SLOWNESS, c.tk(2), 1);
              V.shock(c, t.getLocation(), 3.5, 8, c.conc(), 0.3f);
              final int J = 10;
              final BlockDisplay[] seg = new BlockDisplay[J - 1];
              for (int k = 0; k < J - 1; k++) {
                  seg[k] = c.keep(V.rod(c.loc(), c.loc().add(0, 1, 0), 0.3f, k % 2 == 0 ? Material.PRISMARINE : Material.DARK_PRISMARINE), 30);
                  V.smooth(seg[k], 1, 1);
              }
              c.repeat(1, 14, i -> {
                  Location a = c.eye().add(0, -0.4, 0);
                  Location b = t.isValid() ? t.getEyeLocation() : a.clone().add(c.dir().multiply(6));
                  Vector dv = b.toVector().subtract(a.toVector());
                  Vector perp = new Vector(-dv.getZ(), 0, dv.getX());
                  if (perp.lengthSquared() < 1e-4) perp = new Vector(1, 0, 0);
                  perp.normalize();
                  Location[] pts = new Location[J];
                  for (int k = 0; k < J; k++) {
                      double u = k / (double) (J - 1);
                      double env = Math.sin(u * Math.PI);
                      pts[k] = a.clone().add(dv.clone().multiply(u))
                              .add(perp.clone().multiply(Math.sin(u * Math.PI * 2 + i * 0.9) * 0.8 * env))
                              .add(0, Math.sin(u * Math.PI * 3 + i) * 0.35 * env, 0);
                  }
                  for (int k = 0; k < J - 1; k++) V.setRod(seg[k], pts[k], pts[k + 1], (float) (0.36 * (1 - 0.5 * k / (double) J)));
                  Fx.p(pts[J - 1], Particle.SPLASH, 6, 0.3, 0.1);
              });
          },
          "Kraken's Wrath", "Four kraken tentacles sprout from your back. RIGHT-CLICK to seize the foe under your crosshair in a tentacle, LEFT-CLICK to hurl them. Whenever you hit someone, your tentacles lash out at them too.", 1080, 90, c -> {
              int tot = c.ult.total;
              final int n = 4, J = 8;
              final BlockDisplay[][] tr = new BlockDisplay[n][J - 1];
              for (int k = 0; k < n; k++) {
                  for (int j = 0; j < J - 1; j++) {
                      tr[k][j] = c.keep(V.rod(c.loc(), c.loc().add(0, 1, 0), 0.3f, j % 2 == 0 ? Material.DARK_PRISMARINE : Material.PRISMARINE_BRICKS), 0);
                      V.smooth(tr[k][j], 2, 2);
                  }
              }
              c.self(PotionEffectType.DOLPHINS_GRACE, tot, 2);
              c.self(PotionEffectType.WATER_BREATHING, tot, 0);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              c.sfx(c.loc(), "minecraft:entity.elder_guardian.curse", 1.5f, 0.6f);
              V.shock(c, c.loc(), c.r(10), 12, c.conc(), 0.4f);
              final LivingEntity[] held = {null};
              final LivingEntity[] lashT = {null};
              final int[] now = {0};
              final int[] grabAt = {-1000};
              final int[] lashUntil = {-1};
              final int[] lastLash = {-1000};

              // LEFT-CLICK (or hitting the held foe): hurl the grabbed foe
              final Runnable hurl = () -> {
                  final LivingEntity h = held[0];
                  if (h == null) return;
                  held[0] = null;
                  if (!h.isValid()) return;
                  Vector dir = c.dir();
                  c.push(h, dir.clone().multiply(2.1).setY(Math.max(0.35, dir.getY() * 2.1 + 0.25)));
                  c.sfx(h.getLocation(), "minecraft:entity.dolphin.jump", 1.5f, 0.5f);
                  c.sfx(h.getLocation(), "minecraft:entity.generic.splash", 1.5f, 0.7f);
                  final boolean[] done = {false};
                  c.repeat(1, 30, q -> {
                      if (done[0] || !h.isValid()) return;
                      Fx.p(h.getLocation().add(0, 1, 0), Particle.SPLASH, 6, 0.3, 0.1);
                      Vector vv = h.getVelocity();
                      if (q >= 4 && (h.isOnGround() || Math.hypot(vv.getX(), vv.getZ()) < 0.08)) {
                          done[0] = true;
                          Location at = h.getLocation();
                          V.shock(c, at, 4, 8, c.conc(), 0.3f);
                          Fx.p(at, Particle.SPLASH, 40, 1.0, 0.2);
                          c.sfx(at, "minecraft:entity.generic.explode", 1f, 0.8f);
                          c.hurt(h, c.dmg(6));
                          for (LivingEntity e : c.foes(at, 3.2)) {
                              if (e.equals(h)) continue;
                              c.hurt(e, c.dmg(3));
                              c.push(e, Fx.away(at, e.getLocation()).multiply(0.7).setY(0.4));
                          }
                      }
                  });
              };
              c.ult.onLeft = hurl;

              // RIGHT-CLICK: seize the foe under the crosshair
              c.ult.onUse = () -> {
                  if (held[0] != null) return;
                  LivingEntity t = c.aim(14);
                  if (t == null) { c.p.sendActionBar(Component.text("Aim at a foe to seize it.")); return; }
                  held[0] = t;
                  grabAt[0] = now[0];
                  c.sfx(t.getLocation(), "minecraft:entity.elder_guardian.curse", 1f, 1.4f);
                  V.shock(c, t.getLocation(), 3, 7, c.conc(), 0.25f);
              };

              // hitting someone: the tentacles lash at them too
              c.ult.onHit = victim -> {
                  if (victim.equals(held[0])) { c.later(1, hurl); return; }
                  if (now[0] - lastLash[0] < 16) return;
                  lastLash[0] = now[0];
                  lashT[0] = victim;
                  lashUntil[0] = now[0] + 14;
                  c.later(5, () -> {
                      if (!victim.isValid()) return;
                      c.hurt(victim, c.dmg(2.5));
                      Fx.p(victim.getLocation().add(0, 1, 0), Particle.SPLASH, 25, 0.5, 0.2);
                      c.sfx(victim.getLocation(), "minecraft:entity.generic.splash", 1f, 0.8f);
                  });
              };

              // the held foe is dragged to a spot in front of you and cannot fight back
              c.during(1, i -> {
                  now[0] = i;
                  LivingEntity h = held[0];
                  if (h == null) return;
                  if (!h.isValid() || h.isDead() || i - grabAt[0] > 200) { held[0] = null; return; }
                  Location hold = c.eye().add(c.dir().multiply(2.6)).add(0, -1.1, 0);
                  Vector v = hold.toVector().subtract(h.getLocation().toVector());
                  c.push(h, v.multiply(0.4));
                  h.setFallDistance(0f);
                  c.status(h, "frozen", 6, 1);
                  if (i % 5 == 0) c.eff(h, PotionEffectType.SLOWNESS, 8, 4);
              });

              // tentacle animation: they grow out of your back, one holds the grabbed foe, the others lash
              c.during(2, i -> {
                  Location base = c.loc();
                  Vector f = c.flat();
                  Vector side = new Vector(-f.getZ(), 0, f.getX());
                  boolean lashing = lashT[0] != null && lashT[0].isValid() && now[0] <= lashUntil[0];
                  for (int k = 0; k < n; k++) {
                      double off = (k - 1.5) * 0.4;
                      Location root = base.clone().add(0, 1.2 + (k % 2) * 0.25, 0).subtract(f.clone().multiply(0.35)).add(side.clone().multiply(off));
                      Location tip;
                      double arch = 1.0;
                      if (k == 0 && held[0] != null) {
                          tip = held[0].getLocation().add(0, 1.0, 0);
                          arch = 0.5;
                      } else if (lashing && k > 0) {
                          tip = lashT[0].getLocation().add(0, 1.0, 0);
                          arch = 0.6;
                      } else {
                          double sw = Math.sin(i * 0.12 + k * 1.7);
                          tip = root.clone().subtract(f.clone().multiply(1.5)).add(side.clone().multiply(sw * 1.3 * (k % 2 == 0 ? 1 : -1))).add(0, 0.9 + 0.4 * Math.cos(i * 0.1 + k), 0);
                      }
                      Vector span = tip.toVector().subtract(root.toVector());
                      for (int j = 0; j < J - 1; j++) {
                          double u0 = j / (double) (J - 1), u1 = (j + 1) / (double) (J - 1);
                          Location p0 = root.clone().add(span.clone().multiply(u0)).add(0, Math.sin(Math.PI * u0) * arch, 0).add(side.clone().multiply(Math.sin(u0 * 6 + i * 0.3 + k) * 0.18 * Math.sin(Math.PI * u0)));
                          Location p1 = root.clone().add(span.clone().multiply(u1)).add(0, Math.sin(Math.PI * u1) * arch, 0).add(side.clone().multiply(Math.sin(u1 * 6 + i * 0.3 + k) * 0.18 * Math.sin(Math.PI * u1)));
                          V.setRod(tr[k][j], p0, p1, (float) (0.42 * (1 - 0.6 * u0)));
                      }
                  }
              });
          });

        // ================================================================= L
        r('L', "The Lightning", "#FFEB3B", BossBar.Color.YELLOW,
          "Thunderbolt", "Call a thick bolt of lightning (no fire) on the foe under your crosshair. No target under your crosshair = no bolt.", 75, c -> {
              LivingEntity t = c.aim(26);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              strike(c, t.getLocation(), c.dmg(6.5), c.r(3));
          },
          "Raijin Descent", "Summon a thundercloud above you and become a living storm: you are lightning-fast and strong while bolts strike every foe.", 960, 90, c -> {
              int tot = c.ult.total;
              Random rnd = new Random();
              c.self(PotionEffectType.SPEED, tot, 2);
              c.self(PotionEffectType.HASTE, tot, 1);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.selfStatus("dmgout", tot, 1.2);
              c.sfx(c.loc(), "minecraft:item.trident.thunder", 2f, 0.7f);
              V.shock(c, c.loc(), c.r(20), 14, Material.YELLOW_CONCRETE, 0.4f);
              final Material[] cm = {Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE, Material.BLACK_CONCRETE, Material.GRAY_CONCRETE};
              final int np = 8;
              final BlockDisplay[] puffs = new BlockDisplay[np];
              final Vector[] po = new Vector[np];
              Location cb0 = c.loc().add(0, 24, 0);
              for (int k = 0; k < np; k++) {
                  po[k] = new Vector(rnd.nextGaussian() * 5, rnd.nextGaussian() * 1.0, rnd.nextGaussian() * 5);
                  float s = 7f + rnd.nextFloat() * 4f;
                  puffs[k] = c.keep(Fx.block(cb0.clone().add(po[k]), cm[k % 4], s, 2.6f, s), 0);
                  V.smooth(puffs[k], 2, 2);
              }
              c.during(2, i -> {
                  Location cb = c.loc().add(0, 24, 0);
                  for (int k = 0; k < np; k++) Fx.mv(puffs[k], cb.clone().add(po[k]));
                  Location me = c.loc();
                  if (i % 4 == 0) {
                      Location from = me.clone().add(0, 1, 0);
                      Location to = from.clone().add((rnd.nextDouble() - 0.5) * 6, (rnd.nextDouble() - 0.5) * 3, (rnd.nextDouble() - 0.5) * 6);
                      V.bolt(c, from, to, Material.WHITE_CONCRETE, Material.YELLOW_STAINED_GLASS, 3);
                  }
                  if (i % 17 == 0) {
                      List<LivingEntity> fs = c.foes(me, c.r(24));
                      if (!fs.isEmpty()) {
                          Location at = fs.get(rnd.nextInt(fs.size())).getLocation();
                          strikeFrom(c, cb.clone().add(po[rnd.nextInt(np)]), at, c.dmg(4.5), c.r(2.5));
                      }
                  }
                  if (i % 6 == 0) Fx.p(cb, Particle.ELECTRIC_SPARK, 20, 5, 0.1);
              });
          });

        // ================================================================= M
        r('M', "The Mirage", "#B388FF", BossBar.Color.PURPLE,
          "Veil Step", "Vanish behind a veil of mirrors that shatter outward: you turn completely invisible (armour and held items too), gain speed and bonus damage, and nearby mobs lose track of you.", 60, c -> {
              c.self(PotionEffectType.INVISIBILITY, c.tk(6), 0);
              hideGear(c);
              c.repeat(2, Math.max(1, c.tk(6) / 2), q -> hideGear(c));
              c.later(c.tk(6), () -> showGear(c));
              c.self(PotionEffectType.SPEED, c.tk(6), 1);
              c.selfStatus("dmgout", c.tk(6), 1.25);
              Location l = c.loc();
              c.sfx(l, "minecraft:entity.illusioner.mirror_move", 1f, 1.2f);
              for (LivingEntity e : l.getWorld().getNearbyLivingEntities(l, 20)) {
                  if (e instanceof Mob m && c.p.equals(m.getTarget())) m.setTarget(null);
              }
              final int n = 6;
              final BlockDisplay[] pl = new BlockDisplay[n];
              for (int k = 0; k < n; k++) {
                  pl[k] = c.keep(Fx.block(l, Material.LIGHT_BLUE_STAINED_GLASS, 1.4f, 2.4f, 0.08f), 30);
                  pl[k].setGlowing(true);
                  pl[k].setGlowColorOverride(c.col);
                  V.smooth(pl[k], 1, 1);
              }
              c.repeat(1, 12, t -> {
                  double rad = 1.5 + t * 0.12;
                  Location base = c.loc();
                  for (int k = 0; k < n; k++) {
                      double a = t * 0.3 + k * Math.PI * 2 / n;
                      pl[k].teleport(Fx.flat(base.clone().add(Math.cos(a) * rad, 1.2, Math.sin(a) * rad)));
                      Fx.setYawBlock(pl[k], 1.4f, 2.4f, 0.08f, Math.PI / 2 - a);
                  }
                  if (t == 11) {
                      for (BlockDisplay d : pl) Fx.rm(d);
                      V.debris(c.loc().add(0, 1.2, 0), 16, new Material[]{Material.LIGHT_BLUE_STAINED_GLASS, Material.WHITE_STAINED_GLASS, c.glass()}, 1.1, 0.3f);
                      V.shock(c, c.loc(), 4, 6, c.conc(), 0.2f);
                  }
              });
          },
          "Grand Mirage", "Bend reality: a ring of giant mirrors surrounds you. You turn completely invisible (armour and held items too), dodge many hits and hit harder, while foes in the domain get dizzy with nausea for 2 seconds every 5 seconds.", 1080, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.INVISIBILITY, tot, 0);
              c.self(PotionEffectType.SPEED, tot, 2);
              c.selfStatus("dmgout", tot, 1.3);
              c.selfStatus("dodge", tot, 0.35);
              c.sfx(c.loc(), "minecraft:entity.evoker.prepare_summon", 2f, 0.8f);
              V.shock(c, c.loc(), c.r(22), 14, c.conc(), 0.4f);
              final int np = 8;
              final double rp = 9;
              final BlockDisplay[] panes = new BlockDisplay[np];
              for (int k = 0; k < np; k++) {
                  panes[k] = c.keep(Fx.block(c.loc(), Material.LIGHT_BLUE_STAINED_GLASS, 3.4f, 4.6f, 0.12f), 0);
                  panes[k].setGlowing(true);
                  panes[k].setGlowColorOverride(c.col);
                  V.smooth(panes[k], 2, 2);
              }
              hideGear(c);
              c.during(2, i -> hideGear(c));
              c.onEnd(() -> showGear(c));
              c.during(2, i -> {
                  Location base = c.loc();
                  for (int k = 0; k < np; k++) {
                      double a = i * 0.04 + k * Math.PI * 2 / np;
                      panes[k].teleport(Fx.flat(base.clone().add(Math.cos(a) * rp, 2.4, Math.sin(a) * rp)));
                      Fx.setYawBlock(panes[k], 3.4f, 4.6f, 0.12f, Math.PI / 2 - a);
                  }
                  if (i % 50 == 0) {   // every 5 seconds: 2 seconds of nausea
                      for (LivingEntity e : c.foes(base, c.r(22))) {
                          c.eff(e, PotionEffectType.NAUSEA, 40, 0);
                          c.eff(e, PotionEffectType.SLOWNESS, 40, 0);
                          V.shock(c, e.getLocation(), 1.6, 6, Material.LIGHT_BLUE_CONCRETE, 0.1f);
                          c.hurt(e, c.dmg(1.5));
                      }
                  }
              });
          });
    }
}
