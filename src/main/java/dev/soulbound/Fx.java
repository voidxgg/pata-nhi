package dev.soulbound;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Visual-effect helpers: particles, shapes, display entities. */
public final class Fx {
    public static final String TAG = "soulbound_fx";
    private static final Random R = new Random();

    private Fx() {}

    // ------------------------------------------------------------------ colours
    public static Color rgb(int c) { return Color.fromRGB(c & 0xFFFFFF); }

    /** hue 0..1 -> rgb int */
    public static int hsv(float h) {
        h = h - (float) Math.floor(h);
        float s = 1f, v = 1f;
        float r, g, b;
        int i = (int) (h * 6);
        float f = h * 6 - i;
        float p = v * (1 - s), q = v * (1 - f * s), t = v * (1 - (1 - f) * s);
        switch (i % 6) {
            case 0: r = v; g = t; b = p; break;
            case 1: r = q; g = v; b = p; break;
            case 2: r = p; g = v; b = t; break;
            case 3: r = p; g = q; b = v; break;
            case 4: r = t; g = p; b = v; break;
            default: r = v; g = p; b = q; break;
        }
        return ((int) (r * 255) << 16) | ((int) (g * 255) << 8) | (int) (b * 255);
    }

    // ------------------------------------------------------------------ particles
    public static void dust(Location l, Color c, float size, int n, double spread) {
        l.getWorld().spawnParticle(Particle.DUST, l, n, spread, spread, spread, 0, new Particle.DustOptions(c, size));
    }

    public static void p(Location l, Particle pt, int n, double spread, double speed) {
        l.getWorld().spawnParticle(pt, l, n, spread, spread, spread, speed);
    }

    public static void burst(Location l, Color c, int n, double spread) {
        dust(l, c, 1.5f, n, spread);
    }

    /** Horizontal ring. */
    public static void ring(Location c, double r, int pts, Color col, float size) {
        for (int i = 0; i < pts; i++) {
            double a = Math.PI * 2 * i / pts;
            dust(c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), col, size, 1, 0);
        }
    }

    /** Ring made of a normal (no-data) particle. */
    public static void ringP(Location c, double r, int pts, Particle pt) {
        for (int i = 0; i < pts; i++) {
            double a = Math.PI * 2 * i / pts;
            c.getWorld().spawnParticle(pt, c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r), 1, 0, 0, 0, 0);
        }
    }

    /** Ring in the plane perpendicular to normal (used for slash vortices). */
    public static void disc(Location c, Vector normal, double r, int pts, Color col, float size) {
        Vector n = normal.clone();
        if (n.lengthSquared() < 1e-6) n = new Vector(0, 1, 0);
        n.normalize();
        Vector u = Math.abs(n.getY()) < 0.99 ? n.clone().crossProduct(new Vector(0, 1, 0)) : new Vector(1, 0, 0);
        u.normalize();
        Vector v = n.clone().crossProduct(u).normalize();
        for (int i = 0; i < pts; i++) {
            double a = Math.PI * 2 * i / pts;
            Vector off = u.clone().multiply(Math.cos(a) * r).add(v.clone().multiply(Math.sin(a) * r));
            dust(c.clone().add(off), col, size, 1, 0);
        }
    }

    public static void sphere(Location c, double r, int pts, Color col, float size) {
        double ga = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < pts; i++) {
            double y = 1 - 2.0 * (i + 0.5) / pts;
            double rad = Math.sqrt(Math.max(0, 1 - y * y));
            double th = ga * i;
            dust(c.clone().add(Math.cos(th) * rad * r, y * r, Math.sin(th) * rad * r), col, size, 1, 0);
        }
    }

    public static void line(Location a, Location b, double step, Color col, float size) {
        Vector d = b.toVector().subtract(a.toVector());
        double len = d.length();
        if (len < 0.01) return;
        d.normalize().multiply(step);
        Location cur = a.clone();
        for (double t = 0; t < len; t += step) {
            dust(cur, col, size, 1, 0);
            cur.add(d);
        }
    }

    public static void bolt(Location from, Location to, Color col) {
        Location prev = from.clone();
        int segs = 9;
        for (int i = 1; i <= segs; i++) {
            Location next = from.clone().add(to.clone().subtract(from).toVector().multiply(i / (double) segs));
            if (i < segs) next.add((R.nextDouble() - 0.5) * 1.6, (R.nextDouble() - 0.5) * 0.6, (R.nextDouble() - 0.5) * 1.6);
            line(prev, next, 0.35, col, 1.3f);
            from.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, next, 2, 0.1, 0.1, 0.1, 0.02);
            prev = next;
        }
    }

    public static void helix(Location base, double r, double h, double turns, int pts, Color col) {
        for (int i = 0; i < pts; i++) {
            double t = i / (double) pts;
            double a = t * turns * Math.PI * 2;
            dust(base.clone().add(Math.cos(a) * r, t * h, Math.sin(a) * r), col, 1.3f, 1, 0);
        }
    }

    /** Horizontal unit vector pointing from -> to (random if identical). */
    public static Vector away(Location from, Location to) {
        Vector v = to.toVector().subtract(from.toVector());
        v.setY(0);
        if (v.lengthSquared() < 1e-4) {
            double a = R.nextDouble() * Math.PI * 2;
            return new Vector(Math.cos(a), 0, Math.sin(a));
        }
        return v.normalize();
    }

    // ------------------------------------------------------------------ entities
    public static Location flat(Location l) {
        Location c = l.clone();
        c.setYaw(0);
        c.setPitch(0);
        return c;
    }

    /** Teleport an entity without carrying over yaw/pitch (keeps displays axis-aligned). */
    public static void mv(Entity e, Location l) {
        if (e != null && e.isValid()) e.teleport(flat(l));
    }

    public static void rm(Entity e) {
        if (e != null && e.isValid()) e.remove();
    }

    public static void setup(Display d) {
        d.setPersistent(false);
        d.addScoreboardTag(TAG);
        d.setBrightness(new Display.Brightness(15, 15));
        d.setViewRange(2.5f);
    }

    /** Block display centred on {@code at}. */
    public static BlockDisplay block(Location at, Material m, float sx, float sy, float sz) {
        return at.getWorld().spawn(flat(at), BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-sx / 2f, -sy / 2f, -sz / 2f),
                    new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
            setup(d);
        });
    }

    /** Block display turned inside-out (negative scale) so its faces are visible from INSIDE the box. */
    public static BlockDisplay blockInside(Location at, Material m, float sx, float sy, float sz) {
        return at.getWorld().spawn(flat(at), BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(sx / 2f, sy / 2f, sz / 2f),
                    new Quaternionf(), new Vector3f(-sx, -sy, -sz), new Quaternionf()));
            setup(d);
        });
    }

    /** Block display whose bottom-centre sits on {@code at} (good for growing things). */
    public static BlockDisplay blockBase(Location at, Material m, float sx, float sy, float sz) {
        return at.getWorld().spawn(flat(at), BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformation(new Transformation(new Vector3f(-sx / 2f, 0f, -sz / 2f),
                    new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
            setup(d);
        });
    }

    /** Smoothly resize a base-anchored display. */
    public static void resizeBase(Display d, float sx, float sy, float sz, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(new Vector3f(-sx / 2f, 0f, -sz / 2f),
                new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
    }

    public static Transformation baseYawTf(float sx, float sy, float sz, double yawRad) {
        Quaternionf q = new Quaternionf().rotateY((float) yawRad);
        Vector3f half = new Vector3f(sx / 2f, 0f, sz / 2f);
        q.transform(half);
        half.negate();
        return new Transformation(half, q, new Vector3f(sx, sy, sz), new Quaternionf());
    }

    /** Block display whose bottom-centre sits on {@code at}, rotated about Y. */
    public static BlockDisplay blockBaseYaw(Location at, Material m, float sx, float sy, float sz, double yawRad) {
        return at.getWorld().spawn(flat(at), BlockDisplay.class, d -> {
            d.setBlock(m.createBlockData());
            d.setTransformation(baseYawTf(sx, sy, sz, yawRad));
            setup(d);
        });
    }

    public static void resizeBaseYaw(Display d, float sx, float sy, float sz, double yawRad, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(baseYawTf(sx, sy, sz, yawRad));
    }

    /** Item display rotated about Y by yawRad (e.g. a spinning crown). */
    public static void setItemYaw(ItemDisplay d, float scale, double yawRad) {
        if (d == null || !d.isValid()) return;
        d.setTransformation(new Transformation(new Vector3f(), new Quaternionf().rotateY((float) yawRad),
                new Vector3f(scale, scale, scale), new Quaternionf()));
    }

    /** Smoothly resize a centred display. */
    public static void resize(Display d, float sx, float sy, float sz, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(new Vector3f(-sx / 2f, -sy / 2f, -sz / 2f),
                new Quaternionf(), new Vector3f(sx, sy, sz), new Quaternionf()));
    }

    /** Block display centred at {@code at}, rotated about Y by yawRad (radians). */
    public static void setYawBlock(BlockDisplay d, float sx, float sy, float sz, double yawRad) {
        Quaternionf q = new Quaternionf().rotateY((float) yawRad);
        Vector3f half = new Vector3f(sx / 2f, sy / 2f, sz / 2f);
        q.transform(half);
        half.negate();
        d.setTransformation(new Transformation(half, q, new Vector3f(sx, sy, sz), new Quaternionf()));
    }

    public static ItemDisplay item(Location at, ItemStack it, float scale) {
        return at.getWorld().spawn(flat(at), ItemDisplay.class, d -> {
            d.setItemStack(it);
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f(scale, scale, scale), new Quaternionf()));
            setup(d);
        });
    }

    /** The blue "prison cube" frame from the reference screenshot. */
    public static List<Entity> cage(Location c, float w, float h, float t, boolean glass) {
        List<Entity> out = new ArrayList<>();
        if (glass) {
            out.add(block(c, Material.LIGHT_BLUE_STAINED_GLASS, w - 0.05f, h - 0.05f, w - 0.05f));
            // second, inside-out shell so the glass is visible from the inside too
            out.add(blockInside(c, Material.LIGHT_BLUE_STAINED_GLASS, w - 0.09f, h - 0.09f, w - 0.09f));
        }
        double hw = w / 2.0, hh = h / 2.0;
        for (int sx : new int[]{-1, 1}) {
            for (int sz : new int[]{-1, 1}) {
                out.add(block(c.clone().add(sx * hw, 0, sz * hw), Material.BLUE_CONCRETE, t, h + t, t));
                for (int sy : new int[]{-1, 1}) {
                    out.add(block(c.clone().add(sx * hw, sy * hh, sz * hw), Material.WHITE_CONCRETE, t * 1.8f, t * 1.8f, t * 1.8f));
                }
            }
        }
        for (int sy : new int[]{-1, 1}) {
            for (int s : new int[]{-1, 1}) {
                out.add(block(c.clone().add(0, sy * hh, s * hw), Material.BLUE_CONCRETE, w + t, t, t));
                out.add(block(c.clone().add(s * hw, sy * hh, 0), Material.BLUE_CONCRETE, t, t, w + t));
            }
        }
        return out;
    }

    /** Black "pixel splat" burst like the reference screenshot. */
    public static void pixels(Soulbound pl, Location at, int n, Material m, float size) {
        final List<BlockDisplay> ds = new ArrayList<>();
        final List<Vector> vs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            ds.add(block(at, m, size, size, size));
            Vector v = new Vector(R.nextGaussian(), R.nextGaussian() * 0.6 + 0.3, R.nextGaussian());
            if (v.lengthSquared() < 1e-4) v = new Vector(0, 1, 0);
            vs.add(v.normalize().multiply(0.25 + R.nextDouble() * 0.25));
        }
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t++;
                for (int i = 0; i < ds.size(); i++) {
                    BlockDisplay d = ds.get(i);
                    if (!d.isValid()) continue;
                    mv(d, d.getLocation().add(vs.get(i)));
                    vs.get(i).multiply(0.9);
                }
                if (t > 12) {
                    for (BlockDisplay d : ds) rm(d);
                    cancel();
                }
            }
        }.runTaskTimer(pl, 1L, 1L);
    }

    public static Location behind(Player p, double dist) {
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        return l.clone().subtract(f.multiply(dist));
    }

    public static Location front(Player p, double dist) {
        Location l = p.getLocation();
        Vector f = l.getDirection().setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        return l.clone().add(f.multiply(dist));
    }
}
