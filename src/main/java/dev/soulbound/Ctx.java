package dev.soulbound;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Tameable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** Everything an ability needs: caster, tier scaling, targeting, damage, scheduling. */
public final class Ctx {
    public final Soulbound pl;
    public final Player p;
    public final Power pw;
    public final int tier;
    /** damage / duration / range multipliers from soul tier */
    public final double dm, dur, rng;
    public final Color col;
    public Ultimates.Active ult; // null while casting the normal ability
    public boolean failed = false; // set by fail(): the cooldown is refunded

    public Ctx(Soulbound pl, Player p, Power pw, int tier) {
        this.pl = pl; this.p = p; this.pw = pw; this.tier = tier;
        int i = Math.max(1, Math.min(3, tier)) - 1;
        this.dm = new double[]{0.65, 1.0, 1.45}[i];
        this.dur = new double[]{0.75, 1.0, 1.35}[i];
        this.rng = new double[]{0.85, 1.0, 1.2}[i];
        this.col = Color.fromRGB(pw.rgb());
    }

    // ------------------------------------------------------------ basics
    public World w() { return p.getWorld(); }
    public Location loc() { return p.getLocation(); }
    public Location eye() { return p.getEyeLocation(); }
    public Vector dir() { return p.getEyeLocation().getDirection().normalize(); }
    public UUID id() { return p.getUniqueId(); }
    public TextColor tc() { return TextColor.color(pw.rgb()); }
    public Material glass() { return V.glass(pw.rgb()); }
    public Material conc() { return V.concrete(pw.rgb()); }

    public Vector flat() {
        Vector v = p.getLocation().getDirection().setY(0);
        if (v.lengthSquared() < 1e-4) v = new Vector(0, 0, 1);
        return v.normalize();
    }

    public Location ahead(double dist) { return eye().add(dir().multiply(dist)); }
    public Location groundAhead(double dist) { return loc().add(flat().multiply(dist)); }

    // ------------------------------------------------------------ tier scaling
    public double dmg(double base) { return base * dm; }
    public int tk(double seconds) { return (int) Math.max(1, Math.round(seconds * 20 * dur)); }
    public double r(double base) { return base * rng; }
    public int total() { return ult != null ? ult.total : tk(10); }

    // ------------------------------------------------------------ messages
    public void fail(String s) {
        failed = true;
        msg(s);
    }

    public void msg(String s) {
        p.sendActionBar(Component.text(s, NamedTextColor.RED));
    }

    public void sfx(Location l, String key, float vol, float pitch) {
        l.getWorld().playSound(l, key, vol, pitch);
    }

    // ------------------------------------------------------------ targeting
    public boolean isFoe(LivingEntity le) {
        if (le == null || le.equals(p) || le.isDead() || !le.isValid()) return false;
        if (le instanceof ArmorStand) return false;
        if (le instanceof Player op) {
            GameMode gm = op.getGameMode();
            return gm != GameMode.SPECTATOR && gm != GameMode.CREATIVE;
        }
        UUID own = pl.minionOwner(le);
        if (own != null && own.equals(p.getUniqueId())) return false;
        if (le instanceof Tameable t && t.isTamed() && p.equals(t.getOwner())) return false;
        if (le instanceof Enemy) return true;
        return pl.getConfig().getBoolean("affect-all-mobs", true);
    }

    public List<LivingEntity> foes(Location c, double radius) {
        List<LivingEntity> out = new ArrayList<>();
        double r2 = radius * radius;
        for (Entity e : c.getWorld().getNearbyEntities(c, radius, radius, radius)) {
            if (!(e instanceof LivingEntity le)) continue;
            if (!isFoe(le)) continue;
            if (le.getLocation().distanceSquared(c) > r2) continue;
            out.add(le);
        }
        return out;
    }

    /** Only the living foe directly under the crosshair (line of sight required). */
    public LivingEntity aim(double range) {
        RayTraceResult r = p.getWorld().rayTrace(eye(), dir(), range, FluidCollisionMode.NEVER, true, 0.35,
                e -> e instanceof LivingEntity le && isFoe(le));
        if (r != null && r.getHitEntity() instanceof LivingEntity le) return le;
        return null;
    }

    public LivingEntity aimOrNearest(double range) {
        LivingEntity t = aim(range);
        if (t != null) return t;
        LivingEntity best = null;
        double bd = Double.MAX_VALUE;
        Location me = loc();
        for (LivingEntity e : foes(me, range)) {
            double d = e.getLocation().distanceSquared(me);
            if (d < bd) { bd = d; best = e; }
        }
        return best;
    }

    // ------------------------------------------------------------ combat helpers
    public void hurt(LivingEntity e, double amt) {
        if (e == null || e.isDead() || !e.isValid()) return;
        e.setNoDamageTicks(0);
        boolean was = pl.abilityDmg;
        pl.abilityDmg = true;
        try { e.damage(amt, p); } finally { pl.abilityDmg = was; }
    }

    /** Damage without any knockback (temporarily maxes knockback resistance). */
    public void hurtStill(LivingEntity e, double amt) {
        if (e == null || e.isDead() || !e.isValid()) return;
        AttributeInstance a = e.getAttribute(Attribute.KNOCKBACK_RESISTANCE);
        double old = a != null ? a.getBaseValue() : 0;
        if (a != null) a.setBaseValue(1.0);
        try { hurt(e, amt); } finally { if (a != null) a.setBaseValue(old); }
    }

    /** Remove exactly {@code hp} health (ignores armour), still credited to the caster. */
    public void drain(LivingEntity e, double hp) {
        if (e == null || e.isDead() || !e.isValid()) return;
        hurt(e, 0.01);
        double left = e.getHealth() - hp;
        if (left <= 0.5) hurt(e, e.getHealth() + 1000);
        else e.setHealth(left);
    }

    /** Fully immobilise an entity: players are position-locked, mobs lose their velocity (and AI is not touched). */
    public void root(LivingEntity e, int ticks) {
        if (e == null || !e.isValid()) return;
        pl.status.set(e.getUniqueId(), "rooted", ticks, 1);
        eff(e, PotionEffectType.SLOWNESS, ticks, 6);
        eff(e, PotionEffectType.JUMP_BOOST, ticks, 128);
        if (!(e instanceof Player)) {
            final int[] n = {0};
            new BukkitRunnable() {
                @Override public void run() {
                    if (!e.isValid() || n[0]++ >= ticks) { cancel(); return; }
                    Vector v = e.getVelocity();
                    e.setVelocity(new Vector(0, Math.min(0, v.getY()), 0));
                }
            }.runTaskTimer(pl, 1L, 1L);
        }
    }

    /** Root + stop them from dealing damage ("frozen solid"). */
    public void freeze(LivingEntity e, int ticks) {
        root(e, ticks);
        status(e, "frozen", ticks, 1);
    }

    /** Top solid surface near a location (for crack decals, ice floors ...). */
    public static double groundY(Location l) {
        World w = l.getWorld();
        int x = l.getBlockX(), z = l.getBlockZ();
        int top = l.getBlockY() + 3;
        int bottom = Math.max(w.getMinHeight(), l.getBlockY() - 6);
        for (int y = top; y >= bottom; y--) {
            org.bukkit.block.Block b = w.getBlockAt(x, y, z);
            if (!b.isPassable() && !b.isLiquid()) return y + 1.0;
        }
        return l.getY();
    }

    public void push(LivingEntity e, Vector v) {
        if (e == null) return;
        if (!Double.isFinite(v.getX()) || !Double.isFinite(v.getY()) || !Double.isFinite(v.getZ())) return;
        Vector out = v;
        if (out.lengthSquared() > 16) out = out.clone().normalize().multiply(4);
        e.setVelocity(out);
    }

    public void eff(LivingEntity e, PotionEffectType t, int ticks, int amp) {
        if (e == null || !e.isValid()) return;
        e.addPotionEffect(new PotionEffect(t, Math.max(1, ticks), amp, false, true, true));
    }

    public void self(PotionEffectType t, int ticks, int amp) {
        p.addPotionEffect(new PotionEffect(t, Math.max(1, ticks), amp, false, false, true));
    }

    public void status(LivingEntity e, String key, int ticks, double val) {
        pl.status.set(e.getUniqueId(), key, ticks, val);
    }

    public void selfStatus(String key, int ticks, double val) {
        pl.status.set(p.getUniqueId(), key, ticks, val);
    }

    public void heal(double amt) {
        if (amt <= 0) return;
        AttributeInstance a = p.getAttribute(Attribute.MAX_HEALTH);
        double max = a != null ? a.getValue() : 20.0;
        p.setHealth(Math.min(max, p.getHealth() + amt));
    }

    /** Non-block-breaking explosion with damage + knockback. */
    public void boom(Location l, double radius, double damage) {
        World w = l.getWorld();
        w.spawnParticle(Particle.EXPLOSION, l, 1, 0, 0, 0, 0);
        Fx.burst(l, col, 40, 0.5);
        w.playSound(l, "minecraft:entity.generic.explode", 1.2f, 0.9f);
        for (LivingEntity e : foes(l, radius)) {
            hurt(e, damage);
            push(e, Fx.away(l, e.getLocation()).multiply(0.9).setY(0.55));
        }
    }

    public static boolean safe(Location l) {
        return l.getBlock().isPassable() && l.clone().add(0, 1, 0).getBlock().isPassable();
    }

    // ------------------------------------------------------------ scheduling
    public void later(int ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (ult != null && ult.ended) return;
            try { r.run(); } catch (Throwable t) { pl.getLogger().warning("Ability error: " + t); }
        }, Math.max(1, ticks));
    }

    /** Run {@code body} every {@code period} ticks, {@code times} times (stops early if the ultimate ends). */
    public BukkitTask repeat(int period, int times, IntConsumer body) {
        final int[] n = {0};
        BukkitTask task = new BukkitRunnable() {
            @Override public void run() {
                if (!p.isOnline() || (ult != null && ult.ended) || n[0] >= times) { cancel(); return; }
                try {
                    body.accept(n[0]++);
                } catch (Throwable t) {
                    pl.getLogger().warning("Ability error: " + t);
                    cancel();
                }
            }
        }.runTaskTimer(pl, 0L, Math.max(1, period));
        if (ult != null) ult.tasks.add(task);
        return task;
    }

    /** Loop for the whole ultimate duration. */
    public BukkitTask during(int period, IntConsumer body) {
        return repeat(period, Math.max(1, total() / Math.max(1, period)), body);
    }

    public void onEnd(Runnable r) {
        if (ult != null) ult.ends.add(r);
    }

    /** Track an entity for cleanup; if life > 0 it is removed after that many ticks. */
    public <T extends Entity> T keep(T e, int life) {
        if (ult != null) ult.ents.add(e);
        if (life > 0) {
            Bukkit.getScheduler().runTaskLater(pl, () -> { if (e.isValid()) e.remove(); }, life);
        } else if (ult == null) {
            Bukkit.getScheduler().runTaskLater(pl, () -> { if (e.isValid()) e.remove(); }, 200L);
        }
        return e;
    }

    // ------------------------------------------------------------ minions
    public <T extends Mob> T minion(Class<T> cls, Location at, String name, int life, Consumer<T> init) {
        T m = at.getWorld().spawn(at, cls);
        m.getPersistentDataContainer().set(pl.ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
        m.customName(Component.text(name, tc()));
        m.setCustomNameVisible(true);
        m.setGlowing(true);
        m.setRemoveWhenFarAway(false);
        m.setPersistent(false);
        if (init != null) init.accept(m);
        keep(m, life);
        return m;
    }

    public void hunt(List<? extends Mob> ms, double range) {
        for (Mob m : ms) {
            if (!m.isValid()) continue;
            LivingEntity best = null;
            double bd = range * range;
            for (LivingEntity e : foes(m.getLocation(), range)) {
                double d = e.getLocation().distanceSquared(m.getLocation());
                if (d < bd) { bd = d; best = e; }
            }
            if (best != null) m.setTarget(best);
        }
    }
}
