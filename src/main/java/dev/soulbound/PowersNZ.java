package dev.soulbound;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Bat;
import org.bukkit.entity.Warden;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Ravager;
import org.bukkit.entity.Vex;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** Powers N - Z. Header lines are kept on one line each so tools/make_docs.py can parse them. */
final class PowersNZ {
    private PowersNZ() {}

    static final Vector UP = PowersAM.UP;
    static final Material[] VOID_DEBRIS = {Material.BLACK_CONCRETE, Material.OBSIDIAN, Material.CRYING_OBSIDIAN};

    static void r(char l, String name, String hex, BossBar.Color bc,
                  String n1, String d1, int cd1, Power.Ability a1,
                  String n2, String d2, int cd2, int sec, Power.Ability a2) {
        Powers.reg(new Power(l, name, hex, bc, n1, d1, cd1, a1, n2, d2, cd2, sec, a2));
    }

    static double ease(double u) {
        u = Math.max(0, Math.min(1, u));
        return u * u * (3 - 2 * u);
    }

    static LivingEntity nearest(Ctx c, Location from, double range) {
        LivingEntity best = null;
        double bd = range * range;
        for (LivingEntity e : c.foes(from, range)) {
            double d = e.getLocation().distanceSquared(from);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    static void infect(Ctx c, LivingEntity e) {
        c.eff(e, PotionEffectType.POISON, 60 + (c.tier - 1) * 20, 0);   // 3 / 4 / 5 seconds by tier
        c.eff(e, PotionEffectType.NAUSEA, 60, 0);
        c.hurt(e, c.dmg(1));
        V.bubbles(c, e.getLocation(), 8, Material.LIME_STAINED_GLASS, 0.3f, 24);
    }


    /** A spot in front of the caster whose centre AND neighbours are air, so the rift never sits inside a block. */
    static Location airSpot(Ctx c, double dist) {
        Location eye = c.eye();
        Vector d = c.dir();
        RayTraceResult rt = c.w().rayTraceBlocks(eye, d, dist, FluidCollisionMode.NEVER, true);
        double max = rt != null && rt.getHitPosition() != null ? Math.max(0, rt.getHitPosition().distance(eye.toVector()) - 1.6) : dist;
        for (double t = max; t >= 2.0; t -= 0.5) {
            Location l = eye.clone().add(d.clone().multiply(t));
            if (airAround(l)) return l;
        }
        return null;
    }

    private static boolean airAround(Location l) {
        org.bukkit.block.Block b = l.getBlock();
        if (!b.getType().isAir()) return false;
        int[][] off = {{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, -1, 0}, {0, 0, 1}, {0, 0, -1}};
        for (int[] o : off) {
            if (!b.getRelative(o[0], o[1], o[2]).isPassable()) return false;
        }
        return true;
    }

    /** Shared by Blink and the World Warp ultimate. Returns false if blocked. */
    static boolean blink(Ctx c, double dist, boolean damageAlong) {
        Location eye = c.eye();
        Vector d = c.dir();
        RayTraceResult rt = c.w().rayTraceBlocks(eye, d, dist, FluidCollisionMode.NEVER, true);
        Location dest;
        if (rt != null && rt.getHitPosition() != null) dest = rt.getHitPosition().toLocation(c.w()).subtract(d.clone().multiply(0.8));
        else dest = eye.clone().add(d.clone().multiply(dist));
        dest.subtract(0, 1.62, 0);
        dest.setYaw(eye.getYaw());
        dest.setPitch(eye.getPitch());
        if (!Ctx.safe(dest)) dest.add(0, 1, 0);
        if (!Ctx.safe(dest)) return false;
        Location from = c.loc();
        PowersAM.portal(c, from, d, 1.3, 14, Material.PURPLE_CONCRETE);
        V.line(c, from.clone().add(0, 1, 0), dest.clone().add(0, 1, 0), 0.18f, Material.MAGENTA_CONCRETE, 8);
        if (damageAlong) {
            Vector path = dest.toVector().subtract(from.toVector());
            double len = path.length();
            if (len > 0.1) {
                path.normalize();
                Set<UUID> hit = new HashSet<>();
                for (double t = 0; t <= len; t += 1.5) {
                    Location pt = from.clone().add(path.clone().multiply(t));
                    for (LivingEntity e : c.foes(pt, 2.2)) {
                        if (hit.add(e.getUniqueId())) {
                            c.hurt(e, c.dmg(2.0));
                            c.eff(e, PotionEffectType.SLOWNESS, 40, 1);
                        }
                    }
                }
            }
        }
        c.p.teleport(dest);
        c.p.setFallDistance(0f);
        PowersAM.portal(c, dest, d, 1.3, 14, Material.MAGENTA_CONCRETE);
        Fx.p(dest.clone().add(0, 1, 0), Particle.PORTAL, 40, 0.4, 0.2);
        c.sfx(dest, "minecraft:entity.enderman.teleport", 1f, 1.2f);
        return true;
    }


    /** standing inside a domain ring: within its radius horizontally and close to its floor */
    static boolean inRing(Location l, Location center, double R) {
        if (l.getWorld() != center.getWorld()) return false;
        double dx = l.getX() - center.getX(), dz = l.getZ() - center.getZ();
        return dx * dx + dz * dz <= R * R && Math.abs(l.getY() - center.getY()) <= 10;
    }

    static double k0(float sz) { return (sz % 5) * 0.05; }

    /** animated turned block (centred): grows to sx x sy x sx while rotated about Y */
    static void growYaw(BlockDisplay d, float sx, float sy, double yaw, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        Fx.setYawBlock(d, sx, sy, sx, yaw);
    }

    /** A big X standing upright (two crossing rods) in the vertical plane facing {@code fwd}. */
    static void crossX(Ctx c, Location center, Vector fwd, double r, float t, Material m, int life) {
        Vector f = fwd.clone();
        f.setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        Vector side = new Vector(-f.getZ(), 0, f.getX());
        Vector d1 = side.clone().add(new Vector(0, 1, 0)).normalize().multiply(r);
        Vector d2 = side.clone().subtract(new Vector(0, 1, 0)).normalize().multiply(r);
        V.line(c, center.clone().subtract(d1), center.clone().add(d1), t, m, life);
        V.line(c, center.clone().subtract(d2), center.clone().add(d2), t, m, life);
    }

    /** true if {@code p} lies within {@code wid} of the horizontal line through {@code c0} along {@code d} (half-length {@code len}). */
    static boolean onLine(Location p, Location c0, Vector d, double len, double wid) {
        double rx = p.getX() - c0.getX(), rz = p.getZ() - c0.getZ();
        double along = rx * d.getX() + rz * d.getZ();
        double perp = Math.abs(rx * d.getZ() - rz * d.getX());
        return Math.abs(along) <= len && perp <= wid;
    }

    static void register() {
        // ================================================================= N
        r('N', "The Null", "#2A1B3D", BossBar.Color.PURPLE,
          "Void Rift", "Tear open a black hole in front of you (always in open air, never inside blocks), ringed by spinning void rings, that drags foes in and erases them bit by bit.", 75, c -> {
              final Location at = airSpot(c, 7);
              if (at == null) { c.fail("No open air to tear a rift."); return; }
              final int life = c.tk(4);
              c.sfx(at, "minecraft:block.portal.ambient", 1.5f, 0.5f);
              final BlockDisplay core = c.keep(Fx.block(at, Material.BLACK_CONCRETE, 1.4f, 1.4f, 1.4f), life + 10);
              core.setGlowing(true);
              core.setGlowColorOverride(Color.fromRGB(150, 60, 255));
              final List<BlockDisplay> r1 = V.ringStatic(c, at, new Vector(1, 0, 0), 2.4, 16, 0.12f, Material.PURPLE_STAINED_GLASS, life + 10);
              final List<BlockDisplay> r2 = V.ringStatic(c, at, new Vector(0, 0, 1), 2.4, 16, 0.12f, Material.PURPLE_STAINED_GLASS, life + 10);
              final List<BlockDisplay> disc = V.ringStatic(c, at, new Vector(0.1, 1, 0.1), 3.4, 22, 0.2f, Material.PURPLE_CONCRETE, life + 10);
              PowersAM.smoothAll(r1, 2);
              PowersAM.smoothAll(r2, 2);
              PowersAM.smoothAll(disc, 2);
              V.shock(c, at, c.r(8), 10, Material.PURPLE_CONCRETE, 0.3f);
              c.repeat(2, Math.max(1, life / 2), i -> {
                  double a = i * 0.3;
                  V.placeRing(r1, at, new Vector(Math.cos(a), Math.sin(a), 0.1), 2.4, 0.12f);
                  V.placeRing(r2, at, new Vector(0.1, Math.cos(a * 1.2), Math.sin(a * 1.2)), 2.4, 0.12f);
                  V.placeRing(disc, at, new Vector(0.15, 1, 0.1), 3.4 + Math.sin(a) * 0.3, 0.2f);
                  Fx.p(at, Particle.PORTAL, 30, 1.8, 0.5);
                  Fx.p(at, Particle.SQUID_INK, 4, 0.5, 0.05);
                  if (i % 3 == 0) Fx.pixels(c.pl, at, 5, Material.BLACK_CONCRETE, 0.22f);
                  for (LivingEntity e : c.foes(at, c.r(8))) {
                      Vector pull = at.toVector().subtract(e.getLocation().toVector());
                      if (pull.lengthSquared() > 0.25) c.push(e, pull.normalize().multiply(0.45));
                      if (i % 5 == 0) c.hurt(e, c.dmg(1.6));
                  }
              });
              c.later(life, () -> {
                  Fx.pixels(c.pl, at, 20, Material.BLACK_CONCRETE, 0.3f);
                  V.shock(c, at, 7, 8, Material.PURPLE_CONCRETE, 0.3f);
                  c.sfx(at, "minecraft:entity.generic.explode", 1f, 0.5f);
              });
          },
          "Void Eclipse", "A black sun with a violet corona swallows the sky and the ground inside the ring turns black. While you stand inside the ring you are invisible and lethal; foes standing inside it are plunged into darkness and speared by shadow bolts.", 1140, 90, c -> {
              final Location center = c.loc();
              final double R = c.r(26);
              Random rnd = new Random();
              c.sfx(center, "minecraft:entity.wither.spawn", 1.5f, 0.5f);
              V.shock(c, center, R, 16, Material.PURPLE_CONCRETE, 0.45f);
              Location tb = center.clone().add(0, 20, 0);
              final BlockDisplay core = c.keep(Fx.block(tb, Material.BLACK_CONCRETE, 6f, 6f, 6f), 0);
              core.setGlowing(true);
              core.setGlowColorOverride(Color.fromRGB(170, 70, 255));
              final List<BlockDisplay> g1 = V.ringStatic(c, tb, new Vector(1, 0, 0), 5.4, 20, 0.25f, Material.PURPLE_CONCRETE, 0);
              final List<BlockDisplay> g2 = V.ringStatic(c, tb, new Vector(0, 0, 1), 5.4, 20, 0.25f, Material.MAGENTA_CONCRETE, 0);
              final List<BlockDisplay> rays = V.rays(c, tb, 18, Material.PURPLE_CONCRETE, 0.3f, 0);
              PowersAM.smoothAll(g1, 4);
              PowersAM.smoothAll(g2, 4);
              PowersAM.smoothAll(rays, 4);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, R, 56, 0.3f, Material.PURPLE_CONCRETE, 0);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, R * 0.97, 56, 0.12f, Material.MAGENTA_CONCRETE, 0);
              // the domain floor turns black (client-side only, restored when the ultimate ends)
              PowersAM.fakeFloor(c, center, R, new Material[]{Material.BLACKSTONE, Material.BLACK_CONCRETE, Material.POLISHED_BLACKSTONE, Material.OBSIDIAN, Material.BLACKSTONE});
              final Map<UUID, Integer> bolted = new HashMap<>();
              c.onEnd(() -> PowersAM.showGear(c));
              c.during(4, i -> {
                  Location base = c.loc();
                  Location top = center.clone().add(0, 20, 0);
                  double a = i * 0.08;
                  V.placeRing(g1, top, new Vector(Math.cos(a), Math.sin(a), 0.1), 5.5, 0.25f);
                  V.placeRing(g2, top, new Vector(0.1, Math.cos(a * 1.2), Math.sin(a * 1.2)), 5.5, 0.25f);
                  for (int k = 0; k < rays.size(); k++) {
                      double aa = k * Math.PI * 2 / rays.size() + i * 0.04;
                      double el = Math.sin(k * 2.3 + i * 0.15) * 0.8;
                      double len = 6.0 + Math.sin(i * 0.3 + k) * 2.0;
                      Vector dir = new Vector(Math.cos(aa) * Math.cos(el), Math.sin(el), Math.sin(aa) * Math.cos(el));
                      V.setRod(rays.get(k), top.clone().add(dir.clone().multiply(3.4)), top.clone().add(dir.clone().multiply(3.4 + len * 0.5)), 0.3f);
                  }
                  // the user's powers only work while standing inside the ring
                  boolean inside = inRing(base, center, R);
                  if (inside) {
                      c.self(PotionEffectType.INVISIBILITY, 30, 0);
                      c.self(PotionEffectType.SPEED, 30, 1);
                      c.self(PotionEffectType.STRENGTH, 30, 0);
                      c.self(PotionEffectType.NIGHT_VISION, 260, 0);
                      c.selfStatus("dmgout", 30, 1.3);
                      if (i % 2 == 0) PowersAM.hideGear(c);
                  } else if (i % 2 == 0) {
                      PowersAM.showGear(c);
                  }
                  if (!inside) return;
                  // foes only suffer while they are standing inside the ring
                  for (LivingEntity e : c.foes(center, R + 8)) {
                      if (!inRing(e.getLocation(), center, R)) continue;
                      c.eff(e, PotionEffectType.DARKNESS, 50, 0);
                      c.eff(e, PotionEffectType.SLOWNESS, 30, 0);
                  }
                  // one shadow bolt every 2 seconds, one foe at a time, nobody twice within 6 seconds
                  if (i % 10 == 0) {
                      LivingEntity pick = null;
                      int best = Integer.MAX_VALUE;
                      for (LivingEntity e : c.foes(center, R + 8)) {
                          if (!inRing(e.getLocation(), center, R)) continue;
                          int l = bolted.getOrDefault(e.getUniqueId(), -9999);
                          if (i - l >= 30 && l < best) { best = l; pick = e; }
                      }
                      if (pick != null) {
                          bolted.put(pick.getUniqueId(), i);
                          V.bolt(c, top, pick.getLocation().add(0, 1, 0), Material.BLACK_CONCRETE, Material.PURPLE_STAINED_GLASS, 5);
                          V.shock(c, pick.getLocation(), 2.0, 6, Material.PURPLE_CONCRETE, 0.12f);
                          c.hurt(pick, c.dmg(2.2));
                          c.sfx(pick.getLocation(), "minecraft:entity.lightning_bolt.thunder", 0.8f, 1.6f);
                      }
                  }
              });
          });

        // ================================================================= O
        r('O', "The Oblivion", "#F8BBD0", BossBar.Color.PINK,
          "Warden's Gaze", "Lock eyes with the foe under your crosshair: a sonic gaze plunges them into the Darkness effect, like the Warden does. No target under your crosshair = no gaze.", 45, c -> {
              final LivingEntity t = c.aim(30);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              c.eff(t, PotionEffectType.DARKNESS, c.tk(9), 0);
              c.sfx(c.loc(), "minecraft:entity.warden.sonic_charge", 1.5f, 1f);
              c.sfx(t.getLocation(), "minecraft:entity.warden.listening_angry", 1.2f, 0.8f);
              final Location a = c.eye().add(0, -0.3, 0);
              c.repeat(1, 8, i -> {
                  Location b = t.isValid() ? t.getEyeLocation() : a.clone().add(c.dir().multiply(10));
                  double u = (i + 1) / 8.0;
                  for (double s = Math.max(0, u - 0.25); s <= u; s += 0.04) {
                      Location p = a.clone().add(b.toVector().subtract(a.toVector()).multiply(s));
                      Fx.p(p, Particle.SCULK_SOUL, 1, 0.05, 0.01);
                  }
              });
              V.shock(c, t.getLocation(), 3, 8, Material.CYAN_CONCRETE, 0.25f);
              Fx.p(t.getEyeLocation(), Particle.SCULK_SOUL, 30, 0.4, 0.05);
          },
          "Awakened Warden", "Summon one huge Warden that fights for you: it never attacks you and its Darkness is switched off, so the fight stays fair. HOLD RIGHT-CLICK: your XP bar turns cyan and fills from 0; when it is full, release to fire a Warden sonic boom along your crosshair.", 1020, 120, c -> {
              final int tot = c.ult.total;
              Location sp = Fx.front(c.p, 6);
              sp.setY(c.loc().getY());
              if (!Ctx.safe(sp)) sp = c.loc().add(0, 0.5, 0);
              final Warden w = c.minion(Warden.class, sp, "Oblivion Warden", tot, m -> {
                  AttributeInstance sc = m.getAttribute(Attribute.SCALE);
                  if (sc != null) sc.setBaseValue(2.4);
                  AttributeInstance ad = m.getAttribute(Attribute.ATTACK_DAMAGE);
                  if (ad != null) ad.setBaseValue(c.dmg(8));
              });
              c.sfx(sp, "minecraft:entity.warden.emerge", 2f, 0.7f);
              V.shock(c, sp, 10, 12, Material.CYAN_CONCRETE, 0.4f);
              Fx.p(sp.clone().add(0, 1, 0), Particle.SCULK_SOUL, 60, 1.2, 0.05);
              final int[] now = {0};
              final int[] lastUse = {-1000};
              final float[] charge = {0f};
              c.onEnd(() -> c.p.sendExperienceChange(c.p.getExp(), c.p.getLevel()));
              c.ult.onUse = () -> {
                  if (charge[0] <= 0f) c.sfx(c.loc(), "minecraft:entity.warden.sonic_charge", 1.2f, 1.2f);
                  lastUse[0] = now[0];
                  if (charge[0] <= 0f) charge[0] = 0.001f;
              };
              // the warden hunts foes, follows you, and its own Darkness pulse is removed from everyone
              c.during(10, i -> {
                  if (!w.isValid()) return;
                  LivingEntity best = null;
                  double bd = Double.MAX_VALUE;
                  for (LivingEntity e : c.foes(w.getLocation(), 32)) {
                      double d = e.getLocation().distanceSquared(w.getLocation());
                      if (d < bd) { bd = d; best = e; }
                  }
                  if (best != null) {
                      w.setAnger(best, 150);
                      w.setTarget(best);
                  }
                  if (w.getLocation().distanceSquared(c.loc()) > 45 * 45) w.teleport(c.loc().add(2, 0, 2));
              });
              c.during(2, i -> {
                  for (Player o : w.getWorld().getPlayers()) {
                      PotionEffect de = o.getPotionEffect(PotionEffectType.DARKNESS);
                      if (de != null && !de.hasParticles() && o.getLocation().distanceSquared(w.getLocation()) < 80 * 80) {
                          o.removePotionEffect(PotionEffectType.DARKNESS);   // the Warden's own (hidden) darkness only
                      }
                  }
                  now[0] = i * 2;
                  boolean holding = now[0] - lastUse[0] <= 7;   // holding right-click repeats the use every 4 ticks
                  if (holding && charge[0] > 0f) {
                      boolean was = charge[0] >= 1f;
                      charge[0] = Math.min(1f, charge[0] + 0.04f);   // about 2.5 seconds to fill
                      c.p.sendExperienceChange(charge[0], c.p.getLevel());
                      if (!was && charge[0] >= 1f) c.sfx(c.loc(), "minecraft:block.beacon.activate", 1f, 2f);
                      if (charge[0] < 1f && i % 5 == 0) Fx.p(c.eye().add(c.dir().multiply(1.2)), Particle.SCULK_SOUL, 3, 0.15, 0.01);
                  } else if (!holding && charge[0] > 0f) {
                      boolean full = charge[0] >= 1f;
                      charge[0] = 0f;
                      c.p.sendExperienceChange(c.p.getExp(), c.p.getLevel());
                      if (!full) return;
                      // sonic boom along the crosshair
                      Location from = c.eye();
                      Vector d = c.dir();
                      c.sfx(from, "minecraft:entity.warden.sonic_boom", 3f, 1f);
                      Set<UUID> hit = new HashSet<>();
                      Location end = from.clone();
                      for (double s = 1; s <= 24; s += 1) {
                          Location pt = from.clone().add(d.clone().multiply(s));
                          if (!pt.getBlock().isPassable()) break;
                          end = pt;
                          pt.getWorld().spawnParticle(Particle.SONIC_BOOM, pt, 1, 0, 0, 0, 0);
                          for (LivingEntity e : c.foes(pt, 1.7)) {
                              if (!hit.add(e.getUniqueId())) continue;
                              c.hurt(e, c.dmg(9));
                              c.push(e, d.clone().multiply(1.2).setY(0.3));
                          }
                      }
                      V.line(c, from.clone().add(0, -0.3, 0), end, 0.3f, Material.CYAN_STAINED_GLASS, 6);
                      V.line(c, from.clone().add(0, -0.3, 0), end, 0.1f, Material.WHITE_CONCRETE, 6);
                  }
              });
          });

        // ================================================================= P
        r('P', "The Plague", "#C0CA33", BossBar.Color.GREEN,
          "Infect", "Release a toxic shockwave: nearby foes are poisoned for 3-5 seconds in a swarm of spore bubbles, and the infection spreads from foe to foe.", 45, c -> {
              Location l = c.loc();
              List<LivingEntity> sick = new ArrayList<>();
              Set<UUID> seen = new HashSet<>();
              c.sfx(l, "minecraft:entity.witch.drink", 1f, 0.7f);
              V.shock(c, l, c.r(6), 8, Material.LIME_CONCRETE, 0.3f);
              Fx.dust(l.clone().add(0, 1, 0), c.col, 3f, 40, 1.5);
              for (LivingEntity e : c.foes(l, c.r(6))) {
                  if (seen.add(e.getUniqueId())) { sick.add(e); infect(c, e); }
              }
              c.repeat(10, 6, i -> {
                  for (LivingEntity e : new ArrayList<>(sick)) {
                      if (!e.isValid()) continue;
                      Fx.dust(e.getLocation().add(0, 1, 0), c.col, 2.4f, 10, 0.5);
                      for (LivingEntity o : c.foes(e.getLocation(), 3.5)) {
                          if (seen.add(o.getUniqueId())) {
                              sick.add(o);
                              infect(c, o);
                              V.line(c, e.getLocation().add(0, 1, 0), o.getLocation().add(0, 1, 0), 0.12f, Material.LIME_CONCRETE, 8);
                          }
                      }
                  }
              });
          },
          "Pandemic", "Mark the ground with a huge glowing biohazard rune: every foe in range gets sicker each second, taking growing damage and debuffs, and random foes are poisoned for a few seconds.", 1080, 90, c -> {
              int tot = c.ult.total;
              Location center = c.loc();
              double R = c.r(36);
              Map<UUID, Integer> stack = new HashMap<>();
              c.self(PotionEffectType.REGENERATION, tot, 0);
              c.selfStatus("dmgin", tot, 0.8);
              c.sfx(center, "minecraft:entity.zombie_villager.converted", 2f, 0.5f);
              V.shock(c, center, R, 18, Material.LIME_CONCRETE, 0.45f);
              Location g = center.clone().add(0, 0.1, 0);
              V.ringStatic(c, g, UP, R * 0.5, 40, 0.3f, Material.LIME_CONCRETE, 0);
              V.ringStatic(c, g, UP, R * 0.12, 20, 0.25f, Material.YELLOW_CONCRETE, 0);
              for (int k = 0; k < 3; k++) {
                  double a = Math.PI * 2 * k / 3 + Math.PI / 2;
                  Location cc = g.clone().add(Math.cos(a) * R * 0.2, 0, Math.sin(a) * R * 0.2);
                  V.ringStatic(c, cc, UP, R * 0.16, 24, 0.25f, Material.YELLOW_CONCRETE, 0);
              }
              c.during(20, i -> {
                  for (LivingEntity e : c.foes(c.loc(), R)) {
                      int s = Math.min(5, stack.merge(e.getUniqueId(), 1, Integer::sum));
                      stack.put(e.getUniqueId(), s);
                      if (i % 2 == 0) c.hurt(e, c.dmg(0.35 * s));
                      V.bubbles(c, e.getLocation(), 3 + s, Material.LIME_STAINED_GLASS, 0.3f, 20);
                      if (Math.random() < 0.2) c.eff(e, PotionEffectType.POISON, 60 + (int) (Math.random() * 40), 0);   // random poison for 3-5 s
                      if (s >= 3) c.eff(e, PotionEffectType.NAUSEA, 80, 0);
                      if (s >= 4) { c.eff(e, PotionEffectType.HUNGER, 60, 2); c.eff(e, PotionEffectType.WEAKNESS, 60, 0); }
                      if (s >= 5) c.eff(e, PotionEffectType.SLOWNESS, 40, 1);
                      if (s >= 6) c.eff(e, PotionEffectType.WITHER, 40, 0);
                  }
              });
              Random rnd = new Random();
              c.during(4, i -> {
                  Location base = c.loc();
                  for (int k = 0; k < 14; k++) {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = Math.sqrt(rnd.nextDouble()) * 12;
                      Fx.dust(base.clone().add(Math.cos(a) * rr, rnd.nextDouble() * 3, Math.sin(a) * rr), c.col, 3f, 1, 0);
                  }
              });
          });

        // ================================================================= Q
        r('Q', "The Quake", "#A1887F", BossBar.Color.WHITE,
          "Fissure", "Split the earth in a glowing jagged crack: stone spikes burst up along it, everything on it is thrown skyward, and the spikes sink back into the ground.", 90, c -> {
              Location start = c.loc();
              Vector d = c.flat();
              Vector perp = new Vector(-d.getZ(), 0, d.getX());
              double len = c.r(14);
              Set<UUID> hit = new HashSet<>();
              final Location[] last = {start.clone().add(0, 0.1, 0)};
              c.sfx(start, "minecraft:entity.iron_golem.damage", 1.5f, 0.5f);
              c.repeat(1, (int) len, i -> {
                  Location pt = start.clone().add(d.clone().multiply(1 + i));
                  Location zz = pt.clone().add(perp.clone().multiply(Math.sin(i * 1.7) * 0.8));
                  zz.setY(Ctx.groundY(zz) + 0.1);
                  V.lineSink(c, last[0], zz, 0.5f, Material.MAGMA_BLOCK, 40);
                  V.lineSink(c, last[0].clone().add(0, 0.03, 0), zz.clone().add(0, 0.03, 0), 0.22f, Material.BLACK_CONCRETE, 40);
                  last[0] = zz;
                  pt.getWorld().spawnParticle(Particle.BLOCK, pt, 20, 0.5, 0.2, 0.5, 0.1, Material.DIRT.createBlockData());
                  pt.getWorld().playSound(pt, "minecraft:block.gravel.break", 1f, 0.6f);
                  if (i % 2 == 0) V.earthPillar(c, pt, 1.0f, 2.2f + (i % 3) * 0.7f, PowersAM.ROCK[i % 4], PowersAM.ROCK[(i + 1) % 4], 3, 8, 8);
                  if (i % 3 == 0) V.debris(pt.clone().add(0, 0.3, 0), 5, PowersAM.ROCK, 0.5, 0.35f);
                  for (LivingEntity e : c.foes(pt, 2.2)) {
                      if (!hit.add(e.getUniqueId())) continue;
                      c.hurt(e, c.dmg(3.5));
                      c.push(e, new Vector(0, 0.95, 0));
                      c.eff(e, PotionEffectType.SLOWNESS, 40, 1);
                  }
              });
          },
          "Cataclysm", "Boulders orbit above your head: RIGHT-CLICK with your blade to hurl one at your enemies (2+ hearts of damage); they grow back. Slow earthquake waves roll out of you every few seconds.", 1080, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              final int nr = 8;
              final BlockDisplay[] rocks = new BlockDisplay[nr];
              final float[] size = new float[nr];
              final boolean[] have = new boolean[nr];
              final int[] regen = new int[nr];
              for (int k = 0; k < nr; k++) {
                  size[k] = 0.9f + (k % 3) * 0.2f;
                  rocks[k] = c.keep(Fx.block(c.loc(), PowersAM.ROCK[k % 4], size[k], size[k], size[k]), 0);
                  V.smooth(rocks[k], 2, 2);
                  have[k] = true;
              }
              final int[] now = {0};
              final int[] readyAt = {0};
              c.ult.onUse = () -> {
                  if (now[0] < readyAt[0]) return;
                  int k = -1;
                  for (int j = 0; j < nr; j++) if (have[j]) { k = j; break; }
                  if (k < 0) { c.p.sendActionBar(Component.text("No boulders left - they are growing back...")); return; }
                  have[k] = false;
                  regen[k] = 30;
                  readyAt[0] = now[0] + 8;
                  Location from = rocks[k].getLocation();
                  Fx.resize(rocks[k], 0.05f, 0.05f, 0.05f, 2);
                  final float sz = size[k] * 1.3f;
                  final BlockDisplay proj = c.keep(Fx.block(from, PowersAM.ROCK[k % 4], sz, sz, sz), 100);
                  V.smooth(proj, 1, 1);
                  final org.bukkit.block.data.BlockData rockData = PowersAM.ROCK[k % 4].createBlockData();
                  Location eyeL = c.eye();
                  RayTraceResult ar = c.w().rayTrace(eyeL, c.dir(), 40, FluidCollisionMode.NEVER, true, 0.5, en -> en instanceof LivingEntity le && c.isFoe(le));
                  Vector aimPt = ar != null && ar.getHitPosition() != null ? ar.getHitPosition() : eyeL.toVector().add(c.dir().multiply(40));
                  final Vector dir = aimPt.clone().subtract(from.toVector()).normalize();
                  final boolean[] done = {false};
                  c.sfx(from, "minecraft:entity.snowball.throw", 1.2f, 0.5f);
                  c.sfx(from, "minecraft:block.stone.break", 1.2f, 0.6f);
                  c.repeat(1, 40, q -> {
                      if (done[0] || !proj.isValid()) return;
                      Location cur = proj.getLocation();
                      RayTraceResult rt = c.w().rayTraceBlocks(cur, dir, 1.8, FluidCollisionMode.NEVER, true);
                      Location next = rt != null && rt.getHitPosition() != null ? rt.getHitPosition().toLocation(c.w()) : cur.clone().add(dir.clone().multiply(1.8));
                      LivingEntity victim = null;
                      for (LivingEntity e : c.foes(next, 1.7)) { victim = e; break; }
                      Fx.mv(proj, next);
                      Fx.setYawBlock(proj, sz, sz, sz, q * 0.5);
                      next.getWorld().spawnParticle(Particle.BLOCK, next, 3, 0.2, 0.2, 0.2, 0.05, rockData);
                      if (victim != null || rt != null) {
                          done[0] = true;
                          c.sfx(next, "minecraft:entity.generic.explode", 1.2f, 1.1f);
                          V.debris(next, 10, PowersAM.ROCK, 0.7, 0.4f);
                          V.shock(c, next, 3.2, 6, Material.LIGHT_GRAY_CONCRETE, 0.15f);
                          for (LivingEntity e : c.foes(next, 2.2)) {
                              c.hurt(e, c.dmg(4.5));
                              c.push(e, Fx.away(next, e.getLocation()).multiply(0.5).setY(0.35));
                          }
                          Fx.rm(proj);
                      }
                  });
              };
              c.during(2, i -> {
                  now[0] = i * 2;
                  Location base = c.loc();
                  for (int k = 0; k < nr; k++) {
                      double a = i * 0.1 + k * Math.PI / 4;
                      double h = 2.9 + Math.sin(i * 0.1 + k) * 0.25;
                      Fx.mv(rocks[k], base.clone().add(Math.cos(a) * 3.4, h, Math.sin(a) * 3.4));
                      if (!have[k] && --regen[k] <= 0) {
                          have[k] = true;
                          Fx.resize(rocks[k], size[k], size[k], size[k], 8);
                          c.sfx(base, "minecraft:block.stone.place", 0.8f, 0.8f);
                      }
                  }
                  if (i % 60 == 30) {   // an earthquake wave every 6 seconds (the first after 3 s)
                      c.sfx(base, "minecraft:entity.generic.explode", 1.2f, 0.5f);
                      final Location wc = base.clone();
                      final Set<UUID> hit = new HashSet<>();
                      final double maxR = c.r(20);
                      V.shock(c, wc, maxR, 24, Material.MAGMA_BLOCK, 0.4f);
                      V.shock(c, wc, maxR * 0.6, 18, Material.BLACK_CONCRETE, 0.25f);
                      V.crack(c, wc, maxR * 0.55, 8, 50);
                      c.repeat(1, 24, q -> {
                          double rad = 2 + q * (maxR / 24.0);
                          for (LivingEntity e : c.foes(wc, rad + 1.2)) {
                              if (e.getLocation().distance(wc) < rad - 1.2) continue;
                              if (!hit.add(e.getUniqueId())) continue;
                              c.hurt(e, c.dmg(3.5));
                              c.push(e, new Vector(0, 0.8, 0));
                          }
                      });
                  }
              });
          });

        // ================================================================= R
        r('R', "The Radiance", "#FFF59D", BossBar.Color.YELLOW,
          "Flash", "Detonate a starburst of blinding light rays: foes are blinded and hurt hard, and you surge forward.", 45, c -> {
              final Location l = c.loc().add(0, 1, 0);
              c.self(PotionEffectType.SPEED, c.tk(4), 1);
              c.sfx(l, "minecraft:entity.firework_rocket.blast", 1.5f, 1.2f);
              Fx.p(l, Particle.END_ROD, 80, 1.2, 0.3);
              V.shock(c, l.clone().add(0, -1, 0), c.r(9), 8, Material.WHITE_CONCRETE, 0.3f);
              final int n = 16;
              final List<BlockDisplay> rays = V.rays(c, l, n, Material.WHITE_CONCRETE, 0.3f, 24);
              final double rr = c.r(9);
              c.repeat(1, 8, t -> {
                  double u = (t + 1) / 8.0;
                  for (int k = 0; k < n; k++) {
                      double phi = Math.acos(1 - 2.0 * (k + 0.5) / n);
                      double th = Math.PI * (1 + Math.sqrt(5)) * (k + 0.5);
                      Vector dir = new Vector(Math.sin(phi) * Math.cos(th), Math.cos(phi), Math.sin(phi) * Math.sin(th));
                      V.setRod(rays.get(k), l.clone().add(dir.clone().multiply(1 + u * rr * 0.4)), l.clone().add(dir.clone().multiply(1 + u * rr)), (float) (0.35 * (1 - u) + 0.02));
                  }
                  if (t == 7) for (BlockDisplay d : rays) V.shrinkRod(d, 2);
              });
              for (LivingEntity e : c.foes(l, c.r(10))) {
                  c.eff(e, PotionEffectType.BLINDNESS, c.tk(3), 0);
                  c.hurt(e, c.dmg(3.5));
              }
          },
          "Second Dawn", "A second sun rises over you and a golden crown spins above your head. Pillars of radiance strike foes one at a time and heal you for every strike.", 1020, 90, c -> {
              int tot = c.ult.total;
              Random rnd = new Random();
              c.self(PotionEffectType.REGENERATION, tot, 0);
              c.self(PotionEffectType.SPEED, tot, 1);
              c.selfStatus("lifesteal", tot, 0.25);
              c.sfx(c.loc(), "minecraft:block.beacon.activate", 2f, 1.2f);
              V.shock(c, c.loc(), c.r(26), 16, Material.YELLOW_CONCRETE, 0.45f);
              Location tb = c.loc().add(0, 13, 0);
              final BlockDisplay core = c.keep(Fx.block(tb, Material.SEA_LANTERN, 3.2f, 3.2f, 3.2f), 0);
              final BlockDisplay shell = c.keep(Fx.block(tb, Material.YELLOW_STAINED_GLASS, 4.6f, 4.6f, 4.6f), 0);
              V.smooth(core, 4, 4);
              V.smooth(shell, 4, 4);
              final List<BlockDisplay> g1 = V.ringStatic(c, tb, new Vector(1, 0, 0), 4.4, 16, 0.2f, Material.WHITE_CONCRETE, 0);
              final List<BlockDisplay> g2 = V.ringStatic(c, tb, new Vector(0, 0, 1), 4.4, 16, 0.2f, Material.YELLOW_CONCRETE, 0);
              final List<BlockDisplay> rays = V.rays(c, tb, 16, Material.YELLOW_CONCRETE, 0.28f, 0);
              PowersAM.smoothAll(g1, 4);
              PowersAM.smoothAll(g2, 4);
              PowersAM.smoothAll(rays, 4);
              // the spinning golden crown floating above the user's head
              final ItemDisplay crown = c.keep(Fx.item(c.loc().add(0, 2.3, 0), c.pl.items.crown("r"), 1.1f), 0);
              V.smooth(crown, 2, 2);
              final Map<UUID, Integer> lastHit = new HashMap<>();
              c.during(2, i -> {
                  Location me = c.loc();
                  Fx.mv(crown, me.clone().add(0, 2.3 + Math.sin(i * 0.15) * 0.08, 0));
                  Fx.setItemYaw(crown, 1.1f, i * 0.25);
                  if (i % 2 != 0) return;
                  Location top = me.clone().add(0, 13, 0);
                  Fx.mv(core, top);
                  Fx.mv(shell, top);
                  double a = i * 0.1;
                  V.placeRing(g1, top, new Vector(Math.cos(a), Math.sin(a), 0.1), 4.5, 0.2f);
                  V.placeRing(g2, top, new Vector(0.1, Math.cos(a * 1.4), Math.sin(a * 1.4)), 4.5, 0.2f);
                  for (int k = 0; k < rays.size(); k++) {
                      double aa = k * Math.PI * 2 / rays.size() + i * 0.06;
                      double el = Math.sin(k * 1.9 + i * 0.2) * 0.8;
                      double len = 5.5 + Math.sin(i * 0.5 + k) * 1.6;
                      Vector dir = new Vector(Math.cos(aa) * Math.cos(el), Math.sin(el), Math.sin(aa) * Math.cos(el));
                      V.setRod(rays.get(k), top.clone().add(dir.clone().multiply(2.6)), top.clone().add(dir.clone().multiply(2.6 + len * 0.5)), 0.28f);
                  }
                  // a radiance pillar every ~1.5 s, one foe at a time, nobody twice within 5 s
                  if (i % 14 == 0) {
                      LivingEntity t = null;
                      int best = Integer.MAX_VALUE;
                      for (LivingEntity e : c.foes(me, c.r(26))) {
                          int l = lastHit.getOrDefault(e.getUniqueId(), -9999);
                          if (i - l >= 50 && l < best) { best = l; t = e; }
                      }
                      if (t != null) {
                          lastHit.put(t.getUniqueId(), i);
                          Location tl = t.getLocation();
                          V.pillar(c, tl, 1.5f, 26f, Material.WHITE_CONCRETE, Material.YELLOW_STAINED_GLASS, 2, 5);
                          V.shock(c, tl, 3.5, 6, Material.YELLOW_CONCRETE, 0.25f);
                          Fx.p(tl, Particle.END_ROD, 25, 0.4, 0.15);
                          c.hurt(t, c.dmg(5.5));
                          c.heal(1.0 * c.dm);
                          c.eff(t, PotionEffectType.BLINDNESS, 30, 0);
                          c.sfx(tl, "minecraft:entity.firework_rocket.twinkle", 1f, 1.2f);
                      }
                  }
              });
          });

        // ================================================================= S
        r('S', "The Shadow", "#4A148C", BossBar.Color.PURPLE,
          "Shadow Step", "Dissolve into shadow and slash out of it behind the foe under your crosshair, blinding and striking them. No target under your crosshair = no step.", 60, c -> {
              LivingEntity t = c.aim(25);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              Location from = c.loc();
              Fx.pixels(c.pl, from.clone().add(0, 1, 0), 12, Material.BLACK_CONCRETE, 0.3f);
              V.slash(c, from.clone().add(0, 1, 0), from.getDirection(), 3, 20, Material.PURPLE_CONCRETE, 0.5f, 6);
              Fx.p(from.clone().add(0, 1, 0), Particle.LARGE_SMOKE, 12, 0.4, 0.02);
              if (t == null) {
                  Location to = c.groundAhead(8);
                  to.setYaw(from.getYaw());
                  to.setPitch(from.getPitch());
                  if (Ctx.safe(to)) c.p.teleport(to);
              } else {
                  Vector f = t.getLocation().getDirection().setY(0);
                  if (f.lengthSquared() < 0.01) f = new Vector(0, 0, 1);
                  f.normalize();
                  Location to = t.getLocation().clone().subtract(f.multiply(1.6));
                  to.setDirection(t.getLocation().toVector().subtract(to.toVector()));
                  if (!Ctx.safe(to)) to = t.getLocation().clone();
                  c.p.teleport(to);
                  c.eff(t, PotionEffectType.BLINDNESS, c.tk(2), 0);
                  c.hurt(t, c.dmg(2.5));
                  V.slash(c, t.getLocation().add(0, 1, 0), c.p.getLocation().getDirection(), 3, -25, Material.PURPLE_CONCRETE, 0.5f, 6);
              }
              V.line(c, from.clone().add(0, 1, 0), c.loc().add(0, 1, 0), 0.22f, Material.BLACK_CONCRETE, 8);
              Fx.pixels(c.pl, c.loc().add(0, 1, 0), 12, Material.BLACK_CONCRETE, 0.3f);
              c.sfx(c.loc(), "minecraft:entity.enderman.teleport", 1f, 0.7f);
          },
          "Umbral Pursuit", "Shadows cling to your blade: after every 2 or 3 hits you land (random), you vanish and reappear right behind that foe, already facing them with your crosshair on them.", 1140, 90, c -> {
              final int tot = c.ult.total;
              final Random rnd = new Random();
              final int[] need = {2 + rnd.nextInt(2)};
              final int[] hits = {0};
              c.sfx(c.loc(), "minecraft:entity.wither.spawn", 1.2f, 0.7f);
              V.shock(c, c.loc(), c.r(10), 12, Material.PURPLE_CONCRETE, 0.4f);
              Fx.pixels(c.pl, c.loc().add(0, 1, 0), 20, Material.BLACK_CONCRETE, 0.35f);
              c.ult.onHit = victim -> {
                  if (!victim.isValid()) return;
                  hits[0]++;
                  if (hits[0] < need[0]) return;
                  hits[0] = 0;
                  need[0] = 2 + rnd.nextInt(2);
                  c.later(2, () -> {
                      if (!victim.isValid() || victim.isDead() || !c.p.isOnline()) return;
                      Location vl = victim.getLocation();
                      Vector f = vl.getDirection().setY(0);
                      if (f.lengthSquared() < 0.01) f = new Vector(0, 0, 1);
                      f.normalize();
                      Location to = vl.clone().subtract(f.clone().multiply(1.6));
                      if (!Ctx.safe(to)) to = vl.clone().subtract(f.clone().multiply(1.0));
                      if (!Ctx.safe(to)) return;
                      Location from = c.loc();
                      Fx.pixels(c.pl, from.clone().add(0, 1, 0), 12, Material.BLACK_CONCRETE, 0.3f);
                      Fx.p(from.clone().add(0, 1, 0), Particle.LARGE_SMOKE, 12, 0.4, 0.02);
                      to.setDirection(victim.getEyeLocation().toVector().subtract(to.clone().add(0, 1.62, 0).toVector()));
                      c.p.teleport(to);
                      V.line(c, from.clone().add(0, 1, 0), c.loc().add(0, 1, 0), 0.22f, Material.BLACK_CONCRETE, 8);
                      V.slash(c, victim.getLocation().add(0, 1, 0), c.p.getLocation().getDirection(), 3, -25, Material.PURPLE_CONCRETE, 0.5f, 6);
                      Fx.pixels(c.pl, c.loc().add(0, 1, 0), 12, Material.BLACK_CONCRETE, 0.3f);
                      c.sfx(c.loc(), "minecraft:entity.enderman.teleport", 1f, 0.7f);
                  });
              };
              c.during(4, i -> {
                  Location me = c.loc().add(0, 1, 0);
                  Fx.p(me, Particle.SMOKE, 2, 0.35, 0.01);
                  Fx.dust(me, c.col, 1.3f, 2, 0.4);
              });
          });

        // ================================================================= T
        r('T', "The Titan", "#B0BEC5", BossBar.Color.WHITE,
          "Gauntlet Slam", "A giant silver gauntlet falls from the sky onto the foe under your crosshair, smashing a cracked, glowing fissure into the earth and launching everything beneath it. No target under your crosshair = no slam.", 90, c -> {
              LivingEntity t = c.aim(22);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              final Location target = t.getLocation();
              target.setY(Ctx.groundY(target));
              final float fs = 6.5f;
              final double endOff = fs * 0.5 - 0.3;
              final Location start = target.clone().add(0, 16, 0);
              final ItemDisplay f = c.keep(Fx.item(start, c.pl.items.fist(), fs), 40);
              V.smooth(f, 1, 1);
              c.sfx(start, "minecraft:entity.iron_golem.attack", 1.5f, 0.5f);
              c.sfx(start, "minecraft:entity.wither.shoot", 1f, 0.6f);
              V.ring(c, target, 5.0, 1.0, 12, Material.LIGHT_GRAY_CONCRETE, 0.15f);
              V.ringStatic(c, target.clone().add(0, 0.08, 0), UP, c.r(4.5), 28, 0.1f, Material.RED_CONCRETE, 14);
              c.repeat(1, 12, i -> {
                  double u = (i + 1) / 12.0;
                  double y = start.getY() - (16 - endOff) * u * u;
                  Location p = new Location(start.getWorld(), start.getX(), y, start.getZ());
                  Fx.mv(f, p);
                  V.line(c, p.clone().add(0, 4, 0), p.clone().add(0, 9, 0), 0.6f, Material.WHITE_STAINED_GLASS, 2);
                  if (i == 11) {
                      c.sfx(target, "minecraft:entity.generic.explode", 1.8f, 0.5f);
                      c.sfx(target, "minecraft:block.anvil.land", 1.5f, 0.5f);
                      V.impact(c, target, c.r(5), Material.LIGHT_GRAY_CONCRETE, PowersAM.ROCK);
                      V.crack(c, target, c.r(9), 10, 80);
                      for (LivingEntity e : c.foes(target, c.r(4.5))) {
                          c.hurt(e, c.dmg(7));
                          c.push(e, Fx.away(target, e.getLocation()).multiply(0.7).setY(0.9));
                      }
                  }
              });
          },
          "Colossus", "Two floating silver gauntlets follow you. Whenever YOU hit a foe, a gauntlet smashes down on that foe with a ground-cracking punch (they never punch on their own), and the foe you hit randomly swells up in size for 2 seconds. You stay your normal size.", 1140, 90, c -> {
              int tot = c.ult.total;
              final List<LivingEntity> grown = new ArrayList<>();
              c.onEnd(() -> { for (LivingEntity g : grown) Temp.restoreScale(g); });
              c.self(PotionEffectType.RESISTANCE, tot, 0);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.selfStatus("dmgout", tot, 1.2);
              c.sfx(c.loc(), "minecraft:entity.ravager.roar", 2f, 0.5f);
              V.shock(c, c.loc(), c.r(12), 12, Material.LIGHT_GRAY_CONCRETE, 0.4f);
              V.debris(c.loc().add(0, 0.5, 0), 16, PowersAM.ROCK, 1.2, 0.6f);
              final float fsz = 4.5f;
              final ItemDisplay[] fists = new ItemDisplay[2];
              for (int s = 0; s < 2; s++) {
                  fists[s] = c.keep(Fx.item(c.loc(), c.pl.items.fist(), fsz), 0);
                  V.smooth(fists[s], 2, 2);
              }
              final int[] startF = {-100, -100};
              final Location[] hitAt = new Location[2];
              final LivingEntity[] tg = new LivingEntity[2];
              final int[] now = {0};
              final int[] nextHand = {0};
              final int[] lastPunch = {-100};
              // a punch is ordered ONLY by the owner landing a melee hit
              c.ult.onHit = victim -> {
                  if (Math.random() < 0.4 && !Temp.isGrown(victim)) {   // random: the foe you hit grows for 2 seconds
                      Temp.grow(victim, 1.8 + 0.1 * c.tier, 40);
                      grown.add(victim);
                  }
                  if (now[0] - lastPunch[0] < 6) return;
                  int h = nextHand[0];
                  if (now[0] - startF[h] < 14) h = 1 - h;
                  if (now[0] - startF[h] < 14) return;
                  nextHand[0] = 1 - h;
                  lastPunch[0] = now[0];
                  startF[h] = now[0];
                  tg[h] = victim;
                  hitAt[h] = victim.getLocation();
              };
              c.during(2, i -> {
                  now[0] = i;
                  Location b = c.loc();
                  double yaw = Math.toRadians(b.getYaw());
                  double lx = Math.cos(yaw), lz = Math.sin(yaw);
                  double bob = Math.sin(i * 0.2) * 0.4;
                  for (int s = 0; s < 2; s++) {
                      double side = s == 0 ? 1 : -1;
                      Location rest = b.clone().add(lx * 4.2 * side, 4.0 + bob, lz * 4.2 * side);
                      Location pos = rest;
                      int dt = i - startF[s];
                      if (dt >= 0 && dt < 14 && hitAt[s] != null) {
                          if (tg[s] != null && tg[s].isValid() && dt < 5) hitAt[s] = tg[s].getLocation();
                          Location gt = hitAt[s];
                          Location above = gt.clone().add(0, 8, 0);
                          Location hit = gt.clone().add(0, fsz * 0.5 - 0.1, 0);
                          if (dt < 4) {
                              double u = ease(dt / 4.0);
                              pos = rest.clone().add(above.clone().subtract(rest).toVector().multiply(u));
                              V.line(c, rest, pos, 0.5f, Material.WHITE_STAINED_GLASS, 2);
                          } else if (dt < 6) {
                              double u = (dt - 3) / 2.0;
                              pos = above.clone().add(hit.clone().subtract(above).toVector().multiply(u));
                          } else {
                              double u = ease((dt - 5) / 8.0);
                              pos = hit.clone().add(rest.clone().subtract(hit).toVector().multiply(u));
                          }
                          if (dt == 5) {
                              c.sfx(gt, "minecraft:entity.generic.explode", 1.3f, 0.6f);
                              V.impact(c, gt, c.r(4.5), Material.LIGHT_GRAY_CONCRETE, PowersAM.ROCK);
                              V.crack(c, gt, c.r(7), 8, 60);
                              for (LivingEntity e : c.foes(gt, c.r(3.5))) {
                                  c.hurt(e, c.dmg(5));
                                  c.push(e, Fx.away(gt, e.getLocation()).multiply(0.6).setY(0.7));
                              }
                          }
                      }
                      Fx.mv(fists[s], pos);
                  }
              });
          });

        // ================================================================= U
        r('U', "The Undying", "#00695C", BossBar.Color.GREEN,
          "Last Stand", "Five spirit pillars rise around you: for a short time a killing blow cannot kill you, you rise with a surge of health instead (once).", 90, c -> {
              c.selfStatus("undying", c.tk(10), 1);
              c.self(PotionEffectType.RESISTANCE, c.tk(10), 0);
              Location l = c.loc();
              V.shock(c, l, 4, 8, Material.CYAN_CONCRETE, 0.25f);
              V.ringStatic(c, l.clone().add(0, 0.1, 0), UP, 2.4, 20, 0.15f, Material.CYAN_CONCRETE, 80);
              for (int k = 0; k < 5; k++) {
                  double a = Math.PI * 2 * k / 5;
                  V.pillar(c, l.clone().add(Math.cos(a) * 2.4, 0, Math.sin(a) * 2.4), 0.6f, 6f, Material.WHITE_CONCRETE, Material.CYAN_STAINED_GLASS, 6, 40);
              }
              Fx.p(l.clone().add(0, 1, 0), Particle.SOUL, 30, 0.5, 0.05);
              c.sfx(l, "minecraft:entity.wither.ambient", 1f, 0.8f);
          },
          "Legion of the Fallen", "Draw a hexagram of souls and raise an undead horde: 3 ravagers and 5 vexes tear into your foes. A spirit crown floats above your head so everyone knows who is using the ultimate. You regenerate and your first fatal blow is cheated.", 1200, 120, c -> {
              int tot = c.ult.total;
              Location center = c.loc();
              V.shock(c, center, 9, 14, Material.CYAN_CONCRETE, 0.4f);
              V.ringStatic(c, center.clone().add(0, 0.1, 0), UP, 5, 32, 0.2f, Material.CYAN_CONCRETE, 0);
              Location[] hx = new Location[6];
              for (int k = 0; k < 6; k++) {
                  double a = Math.PI * 2 * k / 6;
                  hx[k] = center.clone().add(Math.cos(a) * 5, 0.12, Math.sin(a) * 5);
              }
              for (int k = 0; k < 6; k++) c.keep(V.rod(hx[k], hx[(k + 2) % 6], 0.16f, Material.CYAN_CONCRETE), 0);
              List<Mob> legion = new ArrayList<>();
              for (int i = 0; i < 3; i++) {
                  double a = Math.PI * 2 * i / 3 + Math.PI / 6;
                  Location sp = center.clone().add(Math.cos(a) * 4, 0, Math.sin(a) * 4);
                  Ravager rv = c.minion(Ravager.class, sp, "Fallen Ravager", tot, null);
                  legion.add(rv);
                  V.pillar(c, sp, 1.0f, 9f, Material.WHITE_CONCRETE, Material.CYAN_STAINED_GLASS, 5, 14);
                  Fx.p(sp.clone().add(0, 1, 0), Particle.SOUL_FIRE_FLAME, 25, 0.4, 0.05);
              }
              for (int i = 0; i < 5; i++) {
                  double a = Math.PI * 2 * i / 5;
                  Location sp = center.clone().add(Math.cos(a) * 2.5, 2, Math.sin(a) * 2.5);
                  Vex vx = c.minion(Vex.class, sp, "Fallen Vex", tot, v -> {
                      if (v.getEquipment() != null) v.getEquipment().setItemInMainHand(new ItemStack(Material.IRON_SWORD));
                  });
                  legion.add(vx);
                  Fx.p(sp.clone().add(0, 0.5, 0), Particle.SOUL_FIRE_FLAME, 15, 0.3, 0.05);
              }
              c.self(PotionEffectType.REGENERATION, tot, 1);
              c.selfStatus("undying", tot, 1);
              c.selfStatus("dmgin", tot, 0.85);
              c.sfx(center, "minecraft:entity.wither.spawn", 1.5f, 1.4f);
              c.sfx(center, "minecraft:entity.ravager.roar", 2f, 0.8f);
              // spirit crown over the user's head
              final ItemDisplay crown = c.keep(Fx.item(c.loc().add(0, 2.3, 0), c.pl.items.crown("u"), 1.15f), 0);
              V.smooth(crown, 2, 2);
              c.during(2, i -> {
                  Location me = c.loc();
                  Fx.mv(crown, me.clone().add(0, 2.3 + Math.sin(i * 0.15) * 0.08, 0));
                  Fx.setItemYaw(crown, 1.15f, -i * 0.22);
                  if (i % 10 == 0) c.hunt(legion, 40);   // every second: all of them go after the nearest foe
                  if (i % 6 == 0) Fx.p(me.clone().add(0, 2.5, 0), Particle.SOUL_FIRE_FLAME, 2, 0.3, 0.01);
              });
          });

        // ================================================================= V
        r('V', "The Vampire", "#E91E63", BossBar.Color.RED,
          "Blood Drain", "Rip the blood out of the foe under your crosshair with jagged crimson lightning: repeated pulses damage them and heal you. No target under your crosshair = no drain.", 45, c -> {
              LivingEntity t = c.aim(20);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              c.sfx(c.loc(), "minecraft:entity.vex.charge", 1f, 0.7f);
              c.repeat(5, 5, i -> {
                  if (!t.isValid()) return;
                  V.bolt(c, t.getEyeLocation(), c.eye().add(0, -0.3, 0), Material.RED_CONCRETE, Material.RED_STAINED_GLASS, 4);
                  Fx.pixels(c.pl, t.getLocation().add(0, 1, 0), 5, Material.RED_CONCRETE, 0.2f);
                  c.hurt(t, c.dmg(2));
                  c.heal(c.dmg(2) * 0.8);
              });
          },
          "Crimson Moon", "A blood moon rises and a swarm of bats circles you. Every 10 seconds the moon drains 2 hearts from EVERY foe in your domain and gives you 1 heart per foe (at least 2, at most 5 hearts).", 1080, 90, c -> {
              int tot = c.ult.total;
              Random rnd = new Random();
              c.self(PotionEffectType.SPEED, tot, 0);
              c.selfStatus("dmgout", tot, 1.1);
              c.sfx(c.loc(), "minecraft:entity.wither.spawn", 1.5f, 0.6f);
              V.shock(c, c.loc(), c.r(24), 16, Material.RED_CONCRETE, 0.45f);
              Location sky0 = c.loc().add(0, 40, 0);
              final BlockDisplay m1 = c.keep(Fx.block(sky0, Material.RED_CONCRETE, 9f, 9f, 9f), 0);
              final BlockDisplay m2 = c.keep(Fx.block(sky0, Material.RED_CONCRETE, 9f, 9f, 9f), 0);
              final BlockDisplay glow = c.keep(Fx.block(sky0, Material.RED_STAINED_GLASS, 12.5f, 12.5f, 12.5f), 0);
              Fx.setYawBlock(m2, 9f, 9f, 9f, Math.PI / 4);
              Fx.setYawBlock(glow, 12.5f, 12.5f, 12.5f, Math.PI / 8);
              V.smooth(m1, 4, 4);
              V.smooth(m2, 4, 4);
              V.smooth(glow, 4, 4);
              List<Bat> bats = new ArrayList<>();
              for (int k = 0; k < 10; k++) {
                  Bat b = c.minion(Bat.class, c.loc().add(rnd.nextGaussian() * 2, 2, rnd.nextGaussian() * 2), "Blood Bat", tot, null);
                  bats.add(b);
              }
              c.during(4, i -> {
                  Location base = c.loc();
                  Location sky = base.clone().add(0, 40, 0);
                  Fx.mv(m1, sky);
                  Fx.mv(m2, sky);
                  Fx.mv(glow, sky);
                  for (LivingEntity b : bats) {
                      if (b.isValid() && b.getLocation().distanceSquared(base) > 400) b.teleport(base.clone().add(0, 3, 0));
                  }
                  for (int k = 0; k < 20; k++) {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = Math.sqrt(rnd.nextDouble()) * 10;
                      Fx.dust(base.clone().add(Math.cos(a) * rr, 3 + rnd.nextDouble() * 6, Math.sin(a) * rr), Color.fromRGB(150, 0, 20), 1.6f, 1, 0);
                  }
                  List<LivingEntity> fs = c.foes(base, c.r(24));
                  for (LivingEntity e : fs) {
                      c.eff(e, PotionEffectType.GLOWING, 40, 0);
                      Fx.dust(e.getLocation().add(0, 1, 0), Color.fromRGB(150, 0, 20), 1.6f, 6, 0.4);
                  }
                  // blood moon pulse every 10 s: every foe in the domain loses 2 hearts, you gain 1 heart per foe (min 2, max 5)
                  if (i % 50 == 25 && !fs.isEmpty()) {
                      int n = fs.size();
                      double hearts = Math.max(2, Math.min(5, n));
                      V.shock(c, base, c.r(24), 14, Material.RED_CONCRETE, 0.35f);
                      for (LivingEntity e : fs) {
                          V.bolt(c, e.getEyeLocation(), c.eye().add(0, -0.3, 0), Material.RED_CONCRETE, Material.RED_STAINED_GLASS, 8);
                          V.shock(c, e.getLocation(), 2.0, 6, Material.RED_CONCRETE, 0.12f);
                          Fx.pixels(c.pl, e.getLocation().add(0, 1, 0), 8, Material.RED_CONCRETE, 0.25f);
                          c.drain(e, 4.0);
                      }
                      c.heal(hearts * 2.0);
                      c.sfx(base, "minecraft:entity.wither.ambient", 1.5f, 0.6f);
                      c.sfx(base, "minecraft:entity.vex.charge", 1.5f, 0.6f);
                      c.p.sendActionBar(Component.text("Blood Moon: -2 hearts for " + n + " foe" + (n == 1 ? "" : "s") + ", +" + (int) hearts + " hearts for you"));
                  }
                  if (i % 5 == 0 && !fs.isEmpty()) {
                      LivingEntity e = fs.get(rnd.nextInt(fs.size()));
                      V.slash(c, e.getLocation().add(0, 1, 0), e.getLocation().getDirection(), 2.8, rnd.nextInt(120) - 60, Material.RED_CONCRETE, 0.45f, 6);
                  }
              });
          });

        // ================================================================= W
        r('W', "The Warp", "#E040FB", BossBar.Color.PURPLE,
          "Blink", "Rip open a portal and teleport instantly in the direction you are looking, leaving a swirling gate behind.", 60, c -> {
              if (!blink(c, c.r(12), false)) c.fail("Blocked.");
          },
          "World Warp", "Become the warp itself: RIGHT-CLICK with your blade to blink up to 14 blocks, slashing through foes on the way - but after each blink you must LAND A HIT on a foe before you can blink again. You dodge 30% of hits, run fast, and your next hits after a blink land 40% harder.", 1020, 90, c -> {
              int tot = c.ult.total;
              c.self(PotionEffectType.SPEED, tot, 1);
              c.selfStatus("dodge", tot, 0.3);
              c.sfx(c.loc(), "minecraft:block.end_portal.spawn", 1f, 1.5f);
              V.shock(c, c.loc(), c.r(16), 14, Material.PURPLE_CONCRETE, 0.4f);
              final int[] now = {0};
              final int[] readyAt = {0};
              final boolean[] needHit = {false};
              c.ult.onUse = () -> {
                  if (needHit[0]) { c.p.sendActionBar(Component.text("Land a hit to recharge your warp.")); return; }
                  if (now[0] < readyAt[0]) return;
                  if (blink(c, c.r(14), true)) {
                      readyAt[0] = now[0] + 15;
                      needHit[0] = true;
                      c.selfStatus("dmgout", 60, 1.4);
                  } else {
                      c.p.sendActionBar(Component.text("Blocked."));
                  }
              };
              c.ult.onHit = victim -> {
                  if (!needHit[0]) return;
                  needHit[0] = false;
                  c.p.sendActionBar(Component.text("Warp recharged!"));
                  c.sfx(c.loc(), "minecraft:block.amethyst_block.chime", 1f, 1.8f);
                  Fx.p(c.loc().add(0, 1, 0), Particle.PORTAL, 30, 0.4, 0.3);
              };
              c.during(2, i -> {
                  now[0] = i;
                  Location b = c.loc().add(0, 0.12, 0);
                  // a swirling rune circle on the ground under your feet (particles only - nothing above your head)
                  Fx.ring(b, 1.5, 16, Color.fromRGB(224, 64, 251), 1.2f);
                  if (i % 2 == 0) Fx.ring(b, 0.9, 10, Color.fromRGB(255, 255, 255), 0.9f);
                  Fx.p(b.clone().add(0, 0.8, 0), Particle.PORTAL, 4, 0.5, 0.2);
              });
          });

        // ================================================================= X
        r('X', "The X-Factor", "#FF4081", BossBar.Color.PINK,
          "Cross Cut", "Aim at a foe: a huge glowing X is drawn around them and, a heartbeat later, slices through them for heavy damage and a slow. No target under your crosshair = no cut.", 45, c -> {
              final LivingEntity t = c.aim(24);
              if (t == null) { c.fail("Aim your crosshair at a target."); return; }
              final Vector fw = c.flat();
              final Location mid = t.getLocation().add(0, 1.1, 0);
              c.sfx(c.loc(), "minecraft:entity.player.attack.sweep", 1.2f, 0.6f);
              crossX(c, mid, fw, 2.4, 0.08f, Material.PINK_CONCRETE, 14);
              c.later(14, () -> {
                  Location m2 = t.isValid() ? t.getLocation().add(0, 1.1, 0) : mid;
                  crossX(c, m2, fw, 3.2, 0.3f, Material.MAGENTA_CONCRETE, 6);
                  crossX(c, m2, fw, 3.0, 0.12f, Material.WHITE_CONCRETE, 6);
                  c.sfx(m2, "minecraft:entity.player.attack.crit", 1.3f, 0.6f);
                  Fx.burst(m2, c.col, 50, 0.6);
                  if (t.isValid()) {
                      c.hurt(t, c.dmg(7));
                      c.eff(t, PotionEffectType.SLOWNESS, 40, 1);
                      c.push(t, new Vector(0, 0.4, 0));
                  }
              });
          },
          "Crossfire", "Your blade carves crosses: every hit you land draws a cutting X on the foe for bonus damage, and every 8 seconds a giant X is drawn on the ground around you - red warning lines first, then a flash that hurts and launches anyone standing on the lines.", 1020, 90, c -> {
              final int tot = c.ult.total;
              final Random rnd = new Random();
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.self(PotionEffectType.SPEED, tot, 1);
              c.selfStatus("dmgout", tot, 1.15);
              c.sfx(c.loc(), "minecraft:entity.ender_dragon.growl", 2f, 1.5f);
              V.shock(c, c.loc(), c.r(14), 12, Material.MAGENTA_CONCRETE, 0.4f);
              final long[] last = {0};
              c.ult.onHit = victim -> {
                  long nowMs = System.currentTimeMillis();
                  if (nowMs - last[0] < 600) return;
                  last[0] = nowMs;
                  crossX(c, victim.getLocation().add(0, 1.1, 0), c.dir(), 2.2, 0.2f, Material.MAGENTA_CONCRETE, 6);
                  c.sfx(victim.getLocation(), "minecraft:entity.player.attack.crit", 1f, 0.8f);
                  c.later(2, () -> { if (victim.isValid()) c.hurtStill(victim, c.dmg(3)); });
              };
              c.during(2, i -> {
                  c.ult.color = Fx.hsv((i * 0.015f) % 1f);
                  if (i % 80 != 40) return;
                  final Location cc = c.loc();
                  final double ang = rnd.nextDouble() * Math.PI;
                  final Vector d1 = new Vector(Math.cos(ang), 0, Math.sin(ang));
                  final Vector d2 = new Vector(-Math.sin(ang), 0, Math.cos(ang));
                  final double L = c.r(16);
                  final Location g = cc.clone().add(0, 0.15, 0);
                  V.line(c, g.clone().add(d1.clone().multiply(L)), g.clone().subtract(d1.clone().multiply(L)), 0.3f, Material.RED_CONCRETE, 22);
                  V.line(c, g.clone().add(d2.clone().multiply(L)), g.clone().subtract(d2.clone().multiply(L)), 0.3f, Material.RED_CONCRETE, 22);
                  cc.getWorld().playSound(cc, "minecraft:block.note_block.bell", 1.2f, 0.6f);
                  c.later(24, () -> {
                      V.line(c, g.clone().add(d1.clone().multiply(L)), g.clone().subtract(d1.clone().multiply(L)), 0.9f, Material.WHITE_CONCRETE, 6);
                      V.line(c, g.clone().add(d2.clone().multiply(L)), g.clone().subtract(d2.clone().multiply(L)), 0.9f, Material.WHITE_CONCRETE, 6);
                      cc.getWorld().playSound(cc, "minecraft:entity.generic.explode", 1.5f, 1.2f);
                      for (LivingEntity e : c.foes(cc, L + 3)) {
                          Location el = e.getLocation();
                          if (onLine(el, cc, d1, L, 1.8) || onLine(el, cc, d2, L, 1.8)) {
                              c.hurt(e, c.dmg(5));
                              c.push(e, new Vector(0, 0.8, 0));
                          }
                      }
                  });
              });
          });

        // ================================================================= Y
        r('Y', "The Yggdrasil", "#43A047", BossBar.Color.GREEN,
          "Root Snare", "Thorned roots spiral up around every nearby foe and freeze them solid in place until the roots release them, while the thorns tear at them.", 60, c -> {
              Location l = c.loc();
              double R = c.r(8);
              c.sfx(l, "minecraft:block.roots.break", 1.5f, 0.6f);
              V.shock(c, l, R, 9, Material.GREEN_CONCRETE, 0.3f);
              for (LivingEntity e : c.foes(l, R)) {
                  int ticks = c.tk(3.5);
                  c.freeze(e, ticks);   // cannot move, jump or attack until the roots let go
                  c.hurt(e, c.dmg(2));
                  Location f = e.getLocation();
                  PowersAM.helixRods(c, f, 0.75, 3.2, 2.5, 16, Material.MANGROVE_ROOTS, 0.3f, ticks);
                  PowersAM.helixRods(c, f.clone().add(0, 0.2, 0), 0.6, 2.8, -2.0, 14, Material.OAK_LOG, 0.22f, ticks);
                  V.line(c, f, l, 0.28f, Material.MANGROVE_ROOTS, Math.min(ticks, 40));
                  Fx.p(f.clone().add(0, 0.5, 0), Particle.HAPPY_VILLAGER, 12, 0.5, 0.1);
              }
          },
          "Verdant Wrath", "Thorned vines burst out of the earth around you and lash the nearest foes. You regenerate and hit harder inside your garden, foes are slowed, and every 6 seconds roots spiral up and freeze up to 3 of them solid for 2 seconds.", 1140, 120, c -> {
              final Location base = c.loc();
              final double R = c.r(24);
              final Random rnd = new Random();
              c.sfx(base, "minecraft:entity.evoker.cast_spell", 2f, 0.6f);
              c.sfx(base, "minecraft:block.roots.break", 2f, 0.5f);
              V.shock(c, base, R, 16, Material.GREEN_CONCRETE, 0.45f);
              V.ringStatic(c, base.clone().add(0, 0.1, 0), UP, R, 56, 0.3f, Material.GREEN_CONCRETE, 0);
              for (int k = 0; k < 16; k++) {   // moss floor patches
                  double a = rnd.nextDouble() * Math.PI * 2;
                  double rr = Math.sqrt(rnd.nextDouble()) * 17;
                  final float sz = 3f + rnd.nextFloat() * 5f;
                  final BlockDisplay patch = c.keep(Fx.blockBase(base.clone().add(Math.cos(a) * rr, 0.02, Math.sin(a) * rr), Material.MOSS_BLOCK, 0.5f, 0.08f, 0.5f), 0);
                  V.later(2 + k * 2, () -> Fx.resizeBase(patch, sz, 0.08f, sz, 12));
              }
              // thorned vines that lash the nearest foe
              final int nv = 6, J = 8;
              final BlockDisplay[][] vn = new BlockDisplay[nv][J - 1];
              final int[] lastSlam = new int[nv];
              final Map<UUID, Integer> hitAt = new HashMap<>();
              for (int k = 0; k < nv; k++) {
                  lastSlam[k] = -100;
                  for (int j = 0; j < J - 1; j++) {
                      vn[k][j] = c.keep(V.rod(base, base.clone().add(0, 1, 0), 0.5f, j % 2 == 0 ? Material.MANGROVE_ROOTS : Material.MOSS_BLOCK), 0);
                      V.smooth(vn[k][j], 2, 2);
                  }
              }
              c.during(2, i -> {
                  Location me = c.loc();
                  List<LivingEntity> fs = c.foes(me, 16);
                  for (int k = 0; k < nv; k++) {
                      double a = k * Math.PI * 2 / nv + i * 0.015;
                      double bx = me.getX() + Math.cos(a) * 5;
                      double bz = me.getZ() + Math.sin(a) * 5;
                      Location root = new Location(me.getWorld(), bx, me.getY(), bz);
                      Vector dir = new Vector(Math.cos(a), 0, Math.sin(a));
                      LivingEntity tgt = null;
                      double bd = 15 * 15;
                      for (LivingEntity e : fs) {
                          double d = e.getLocation().distanceSquared(root);
                          if (d < bd) { bd = d; tgt = e; }
                      }
                      if (tgt != null) {
                          Vector toT = tgt.getLocation().toVector().subtract(root.toVector()).setY(0);
                          if (toT.lengthSquared() > 0.01) dir = toT.normalize();
                      }
                      Vector perp = new Vector(-dir.getZ(), 0, dir.getX());
                      double sway = 0.5 + 0.5 * Math.sin(i * 0.25 + k * 1.3);
                      Location[] pts = new Location[J];
                      for (int j = 0; j < J; j++) {
                          double reach = j * j * 0.2 * (0.35 + sway);
                          double y = j * 1.2 * (1.0 - 0.22 * sway);
                          double wob = Math.sin(i * 0.3 + j * 0.7 + k) * 0.1 * j;
                          pts[j] = new Location(me.getWorld(), bx + dir.getX() * reach + perp.getX() * wob,
                                  me.getY() + 0.2 + y, bz + dir.getZ() * reach + perp.getZ() * wob);
                      }
                      for (int j = 0; j < J - 1; j++) V.setRod(vn[k][j], pts[j], pts[j + 1], (float) (0.9 - j * 0.09));
                      Location tip = pts[J - 1];
                      if (sway > 0.97 && i - lastSlam[k] > 20) {
                          lastSlam[k] = i;
                          Fx.p(tip, Particle.HAPPY_VILLAGER, 20, 0.8, 0.1);
                          c.sfx(tip, "minecraft:block.roots.break", 1f, 0.7f);
                          for (LivingEntity e : c.foes(tip, 3.2)) {
                              if (i - hitAt.getOrDefault(e.getUniqueId(), -999) < 20) continue;   // max one lash per foe per 2 s
                              hitAt.put(e.getUniqueId(), i);
                              c.hurt(e, c.dmg(4));
                              c.push(e, new Vector(0, 0.6, 0));
                          }
                      }
                  }
              });
              c.during(10, i -> {
                  if (c.loc().distanceSquared(base) < R * R) {
                      c.self(PotionEffectType.REGENERATION, 60, 0);
                      c.self(PotionEffectType.RESISTANCE, 60, 0);
                      c.self(PotionEffectType.STRENGTH, 60, 0);
                      c.self(PotionEffectType.ABSORPTION, 60, 1);
                  }
                  List<LivingEntity> fs = c.foes(base, R);
                  for (LivingEntity e : fs) {
                      c.eff(e, PotionEffectType.SLOWNESS, 40, 1);
                      Fx.p(e.getLocation().add(0, 0.3, 0), Particle.HAPPY_VILLAGER, 6, 0.4, 0.05);
                  }
                  // every 6 seconds the roots grab up to 3 foes and hold them frozen for 2 seconds
                  if (i % 12 == 6 && !fs.isEmpty()) {
                      List<LivingEntity> pool = new ArrayList<>(fs);
                      java.util.Collections.shuffle(pool, rnd);
                      for (int k = 0; k < Math.min(3, pool.size()); k++) {
                          LivingEntity e = pool.get(k);
                          Location f = e.getLocation();
                          PowersAM.helixRods(c, f, 0.75, 3.2, 2.5, 16, Material.MANGROVE_ROOTS, 0.3f, 44);
                          c.freeze(e, 40);
                          c.hurt(e, c.dmg(2));
                          c.sfx(f, "minecraft:block.roots.break", 1.2f, 0.6f);
                      }
                  }
                  for (int k = 0; k < 14; k++) {
                      double a = rnd.nextDouble() * Math.PI * 2;
                      double rr = Math.sqrt(rnd.nextDouble()) * 16;
                      Fx.p(base.clone().add(Math.cos(a) * rr, 1 + rnd.nextDouble() * 5, Math.sin(a) * rr), Particle.HAPPY_VILLAGER, 1, 0.2, 0.01);
                  }
              });
          });

        // ================================================================= Z
        r('Z', "The Zenith", "#E0F7FA", BossBar.Color.WHITE,
          "Zenith Strike", "Leap into the sky on a trail of light and crash down as a pillar of radiance, creating a huge shockwave that launches foes.", 60, c -> {
              c.selfStatus("nodmg", 70, 1);
              c.p.setVelocity(new Vector(0, 1.25, 0));
              c.sfx(c.loc(), "minecraft:entity.firework_rocket.launch", 1.2f, 0.8f);
              V.shock(c, c.loc(), 4, 7, Material.WHITE_CONCRETE, 0.3f);
              final Location[] prev = {c.loc()};
              c.repeat(1, 14, i -> {
                  Location now = c.loc();
                  V.line(c, prev[0], now, 0.3f, Material.WHITE_STAINED_GLASS, 8);
                  V.line(c, prev[0], now, 0.12f, Material.WHITE_CONCRETE, 8);
                  prev[0] = now;
                  Fx.p(now, Particle.END_ROD, 6, 0.2, 0.02);
              });
              final boolean[] done = {false};
              c.later(14, () -> {
                  c.p.setVelocity(new Vector(0, -2.4, 0));
                  c.repeat(1, 40, i -> {
                      if (done[0]) return;
                      Fx.p(c.loc(), Particle.END_ROD, 8, 0.2, 0.05);
                      if (c.p.isOnGround() && i > 1) {
                          done[0] = true;
                          Location l = c.loc();
                          c.sfx(l, "minecraft:entity.generic.explode", 1.5f, 0.7f);
                          V.pillar(c, l, 2.2f, 30f, Material.WHITE_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, 3, 6);
                          V.impact(c, l, c.r(6), Material.WHITE_CONCRETE, new Material[]{Material.QUARTZ_BLOCK, Material.WHITE_CONCRETE, Material.SEA_LANTERN});
                          for (LivingEntity e : c.foes(l, c.r(6))) {
                              c.hurt(e, c.dmg(7));
                              c.push(e, Fx.away(l, e.getLocation()).multiply(0.8).setY(0.9));
                          }
                      }
                  });
              });
          },
          "Zenith Ascension", "Ascend: huge wings and a halo of light unfold, you leap like a god (Jump Boost), and pillars of pure light strike your foes one at a time. You cannot fly.", 1200, 90, c -> {
              int tot = c.ult.total;
              Random rnd = new Random();
              final Map<UUID, Integer> zl = new HashMap<>();
              c.onEnd(() -> c.p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, 120, 3)));   // soft landing
              c.selfStatus("dmgin", tot, 0.7);
              c.self(PotionEffectType.STRENGTH, tot, 0);
              c.self(PotionEffectType.JUMP_BOOST, tot, 3);
              c.sfx(c.loc(), "minecraft:block.beacon.power_select", 2f, 1.6f);
              V.shock(c, c.loc(), c.r(14), 12, Material.WHITE_CONCRETE, 0.4f);
              V.pillar(c, c.loc(), 2.0f, 30f, Material.WHITE_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, 6, 20);
              final int nf = 7;
              final BlockDisplay[][] wing = new BlockDisplay[2][nf];
              for (int s = 0; s < 2; s++) {
                  for (int k = 0; k < nf; k++) {
                      wing[s][k] = c.keep(V.rod(c.loc(), c.loc().add(0, 1, 0), 0.3f, k % 2 == 0 ? Material.WHITE_CONCRETE : c.glass()), 0);
                      V.smooth(wing[s][k], 2, 2);
                  }
              }
              final List<BlockDisplay> halo = V.ringStatic(c, c.loc().add(0, 2.5, 0), UP, 0.8, 20, 0.1f, Material.YELLOW_CONCRETE, 0);
              PowersAM.smoothAll(halo, 2);
              c.during(2, i -> {
                  Location base = c.loc();
                  Vector fwd = c.flat();
                  Vector side = new Vector(-fwd.getZ(), 0, fwd.getX());
                  double flap = Math.sin(i * 0.35);
                  for (int s = 0; s < 2; s++) {
                      double sg = s == 0 ? -1 : 1;
                      Location root = base.clone().add(0, 1.3, 0).subtract(fwd.clone().multiply(0.3));
                      for (int k = 0; k < nf; k++) {
                          double ang = Math.toRadians(15 + k * 15 + flap * 18);
                          double len = 3.0 + (k < 4 ? k * 0.8 : (6 - k) * 0.9 + 1.5);
                          Vector dir = side.clone().multiply(sg * Math.cos(ang)).add(new Vector(0, Math.sin(ang), 0)).subtract(fwd.clone().multiply(0.25));
                          Location tip = root.clone().add(dir.normalize().multiply(len));
                          V.setRod(wing[s][k], root, tip, k == 3 ? 0.36f : 0.26f);
                      }
                  }
                  V.placeRing(halo, base.clone().add(0, 2.5 + Math.sin(i * 0.2) * 0.1, 0), UP, 0.8, 0.1f);
                  List<LivingEntity> fs = c.foes(base, c.r(28));
                  LivingEntity pickZ = null;
                  if (i % 15 == 0) {
                      int bestZ = Integer.MAX_VALUE;
                      for (LivingEntity e : fs) {
                          int l = zl.getOrDefault(e.getUniqueId(), -9999);
                          if (i - l >= 40 && l < bestZ) { bestZ = l; pickZ = e; }
                      }
                  }
                  if (pickZ != null) {
                      zl.put(pickZ.getUniqueId(), i);
                      LivingEntity t = pickZ;
                      Location tl = t.getLocation();
                      V.pillar(c, tl, 1.0f, 24f, Material.WHITE_CONCRETE, Material.LIGHT_BLUE_STAINED_GLASS, 2, 4);
                      V.line(c, base.clone().add(0, 2.5, 0), tl.clone().add(0, 1, 0), 0.14f, Material.WHITE_CONCRETE, 4);
                      Fx.p(tl, Particle.END_ROD, 20, 0.3, 0.1);
                      c.hurt(t, c.dmg(3.5));
                      c.sfx(tl, "minecraft:entity.firework_rocket.blast", 1f, 1.4f);
                  }
              });
          });
    }
}
