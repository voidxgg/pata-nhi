package dev.soulbound;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * VFX toolkit built on display entities. Everything is made from "rods": boxes stretched between two points,
 * which gives beams, bolts, slashes, rings, wings, tentacles, limbs and wireframe domes.
 */
public final class V {
    static Soulbound plugin;
    private static final Random R = new Random();
    private static final Vector3f ZAXIS = new Vector3f(0, 0, 1);
    private static java.lang.reflect.Method TP;
    private static boolean tpInit;

    private V() {}

    public static void init(Soulbound p) { plugin = p; }

    // ------------------------------------------------------------------ colour -> material
    private static final Material[] GLASS = {
            Material.WHITE_STAINED_GLASS, Material.ORANGE_STAINED_GLASS, Material.MAGENTA_STAINED_GLASS,
            Material.LIGHT_BLUE_STAINED_GLASS, Material.YELLOW_STAINED_GLASS, Material.LIME_STAINED_GLASS,
            Material.PINK_STAINED_GLASS, Material.GRAY_STAINED_GLASS, Material.LIGHT_GRAY_STAINED_GLASS,
            Material.CYAN_STAINED_GLASS, Material.PURPLE_STAINED_GLASS, Material.BLUE_STAINED_GLASS,
            Material.BROWN_STAINED_GLASS, Material.GREEN_STAINED_GLASS, Material.RED_STAINED_GLASS,
            Material.BLACK_STAINED_GLASS};
    private static final Material[] CONC = {
            Material.WHITE_CONCRETE, Material.ORANGE_CONCRETE, Material.MAGENTA_CONCRETE,
            Material.LIGHT_BLUE_CONCRETE, Material.YELLOW_CONCRETE, Material.LIME_CONCRETE,
            Material.PINK_CONCRETE, Material.GRAY_CONCRETE, Material.LIGHT_GRAY_CONCRETE,
            Material.CYAN_CONCRETE, Material.PURPLE_CONCRETE, Material.BLUE_CONCRETE,
            Material.BROWN_CONCRETE, Material.GREEN_CONCRETE, Material.RED_CONCRETE,
            Material.BLACK_CONCRETE};
    private static final int[] DYE = {
            0xF9FFFE, 0xF9801D, 0xC74EBD, 0x3AB3DA, 0xFED83D, 0x80C71F, 0xF38BAA, 0x474F52,
            0x9D9D97, 0x169C9C, 0x8932B8, 0x3C44AA, 0x835432, 0x5E7C16, 0xB02E26, 0x1D1D21};

    private static int nearest(int rgb) {
        int best = 0;
        long bd = Long.MAX_VALUE;
        int r = (rgb >> 16) & 255, g = (rgb >> 8) & 255, b = rgb & 255;
        for (int i = 0; i < DYE.length; i++) {
            int dr = r - ((DYE[i] >> 16) & 255), dg = g - ((DYE[i] >> 8) & 255), db = b - (DYE[i] & 255);
            long d = (long) dr * dr + (long) dg * dg + (long) db * db;
            if (d < bd) { bd = d; best = i; }
        }
        return best;
    }

    public static Material glass(int rgb) { return GLASS[nearest(rgb)]; }
    public static Material concrete(int rgb) { return CONC[nearest(rgb)]; }

    // ------------------------------------------------------------------ scheduling / smoothing
    public static void later(int ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try { r.run(); } catch (Throwable t) { plugin.getLogger().warning("VFX error: " + t); }
        }, Math.max(1, ticks));
    }

    /** Client-side smoothing for teleports (reflection: safe if the API method is missing) and transform changes. */
    public static void smooth(Display d, int tpTicks, int tfTicks) {
        if (!tpInit) {
            tpInit = true;
            try { TP = Display.class.getMethod("setTeleportDuration", int.class); } catch (Throwable t) { TP = null; }
        }
        if (TP != null) {
            try { TP.invoke(d, Math.max(0, Math.min(59, tpTicks))); } catch (Throwable ignored) { }
        }
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(tfTicks);
    }

    // ------------------------------------------------------------------ rods
    private static Transformation rodTf(Vector dir, float t, float len) {
        Quaternionf q = new Quaternionf().rotationTo(ZAXIS, new Vector3f((float) dir.getX(), (float) dir.getY(), (float) dir.getZ()));
        Vector3f half = new Vector3f(t / 2f, t / 2f, len / 2f);
        q.transform(half);
        half.negate();
        return new Transformation(half, q, new Vector3f(t, t, len), new Quaternionf());
    }

    private static Vector unit(Location a, Location b, double[] lenOut) {
        Vector d = b.toVector().subtract(a.toVector());
        double len = d.length();
        if (len < 1e-4) { d = new Vector(0, 1, 0); len = 0.01; } else d.multiply(1.0 / len);
        lenOut[0] = len;
        return d;
    }

    public static BlockDisplay rod(Location a, Location b, float t, Material m) {
        double[] len = new double[1];
        Vector d = unit(a, b, len);
        final Transformation tf = rodTf(d, t, (float) len[0]);
        Location mid = Fx.flat(a.clone().add(b).multiply(0.5));
        return a.getWorld().spawn(mid, BlockDisplay.class, e -> {
            e.setBlock(m.createBlockData());
            e.setTransformation(tf);
            Fx.setup(e);
        });
    }

    public static void setRod(BlockDisplay d, Location a, Location b, float t) {
        if (d == null || !d.isValid()) return;
        double[] len = new double[1];
        Vector dir = unit(a, b, len);
        d.teleport(Fx.flat(a.clone().add(b).multiply(0.5)));
        d.setTransformation(rodTf(dir, t, (float) len[0]));
    }

    /** Thin a rod out over {@code ticks} and remove it. */
    public static void shrinkRod(BlockDisplay d, int ticks) {
        if (d == null || !d.isValid()) return;
        Transformation tr = d.getTransformation();
        Vector3f s = tr.getScale();
        Quaternionf q = new Quaternionf(tr.getLeftRotation());
        Vector3f half = new Vector3f(0, 0, s.z / 2f);
        q.transform(half);
        half.negate();
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(new Transformation(half, q, new Vector3f(0.001f, 0.001f, s.z), new Quaternionf()));
        later(ticks + 1, () -> Fx.rm(d));
    }

    /** A rod that appears, holds, then thins out. */
    public static BlockDisplay line(Ctx c, Location a, Location b, float t, Material m, int life) {
        BlockDisplay d = c.keep(rod(a, b, t, m), life + 8);
        later(life, () -> shrinkRod(d, 4));
        return d;
    }

    // ------------------------------------------------------------------ rings
    private static Location pt(Location c, double r, int k, int n) {
        double a = Math.PI * 2 * k / n;
        return c.clone().add(Math.cos(a) * r, 0.12, Math.sin(a) * r);
    }

    /** Flat ring outline that expands (or contracts) from r0 to r1. */
    public static void ring(Ctx c, Location center, double r0, double r1, int ticks, Material m, float t) {
        final int n = (int) Math.max(18, Math.min(44, Math.max(r0, r1) * 4));
        final BlockDisplay[] rods = new BlockDisplay[n];
        final Location cc = center.clone();
        for (int k = 0; k < n; k++) rods[k] = c.keep(rod(pt(cc, r0, k, n), pt(cc, r0, k + 1, n), t, m), ticks + 10);
        c.repeat(1, ticks, i -> {
            double u = (i + 1) / (double) ticks;
            double e = 1 - (1 - u) * (1 - u);
            double r = r0 + (r1 - r0) * e;
            float th = (float) (t * (1.0 - 0.7 * u));
            for (int k = 0; k < n; k++) setRod(rods[k], pt(cc, r, k, n), pt(cc, r, k + 1, n), th);
            if (i == ticks - 1) for (BlockDisplay d : rods) shrinkRod(d, 3);
        });
    }

    public static void shock(Ctx c, Location center, double maxR, int ticks, Material m, float t) {
        ring(c, center, 0.6, maxR, ticks, m, t);
    }

    /** Ring in any plane (normal = plane normal). Returns rods so they can be re-placed every frame. */
    public static List<BlockDisplay> ringStatic(Ctx c, Location center, Vector normal, double r, int n, float t, Material m, int life) {
        List<BlockDisplay> out = new ArrayList<>();
        for (int k = 0; k < n; k++) out.add(c.keep(rod(center, center.clone().add(0, 0.1, 0), t, m), life));
        placeRing(out, center, normal, r, t);
        return out;
    }

    public static void placeRing(List<BlockDisplay> rods, Location center, Vector normal, double r, float t) {
        Vector n = normal.clone();
        if (n.lengthSquared() < 1e-6) n = new Vector(0, 1, 0);
        n.normalize();
        Vector u = Math.abs(n.getY()) < 0.99 ? n.clone().crossProduct(new Vector(0, 1, 0)) : new Vector(1, 0, 0);
        u.normalize();
        Vector v = n.clone().crossProduct(u).normalize();
        int cnt = rods.size();
        Location[] p = new Location[cnt + 1];
        for (int k = 0; k <= cnt; k++) {
            double a = Math.PI * 2 * k / cnt;
            p[k] = center.clone().add(u.clone().multiply(Math.cos(a) * r)).add(v.clone().multiply(Math.sin(a) * r));
        }
        for (int k = 0; k < cnt; k++) setRod(rods.get(k), p[k], p[k + 1], t);
    }

    // ------------------------------------------------------------------ bolts, slashes, pillars
    public static void bolt(Ctx c, Location a, Location b, Material core, Material shell, int life) {
        int segs = 8;
        Location[] pts = new Location[segs + 1];
        pts[0] = a.clone();
        pts[segs] = b.clone();
        Vector dir = b.toVector().subtract(a.toVector());
        for (int i = 1; i < segs; i++) {
            Location p = a.clone().add(dir.clone().multiply(i / (double) segs));
            p.add((R.nextDouble() - 0.5) * 1.8, (R.nextDouble() - 0.5) * 0.8, (R.nextDouble() - 0.5) * 1.8);
            pts[i] = p;
        }
        for (int i = 0; i < segs; i++) {
            line(c, pts[i], pts[i + 1], 0.45f, shell, life);
            line(c, pts[i], pts[i + 1], 0.15f, core, life);
        }
        b.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, b, 25, 0.5, 0.5, 0.5, 0.1);
    }

    private static Location[] arc(Location center, Vector f, Vector s, double r, int n) {
        Location[] p = new Location[n + 1];
        for (int i = 0; i <= n; i++) {
            double th = Math.toRadians(-80 + 160.0 * i / n);
            p[i] = center.clone().add(f.clone().multiply(Math.cos(th) * r)).add(s.clone().multiply(Math.sin(th) * r));
        }
        return p;
    }

    /** Crescent energy slash that sweeps forward and fades. tiltDeg rotates the slash plane (0 = horizontal). */
    public static void slash(Ctx c, Location center, Vector fwd, double radius, double tiltDeg, Material m, float t, int life) {
        Vector f = fwd.clone();
        f.setY(0);
        if (f.lengthSquared() < 1e-4) f = new Vector(0, 0, 1);
        f.normalize();
        Vector side = new Vector(-f.getZ(), 0, f.getX());
        double tl = Math.toRadians(tiltDeg);
        final Vector st = side.multiply(Math.cos(tl)).add(new Vector(0, Math.sin(tl), 0));
        final Vector ff = f;
        final int n = 12;
        final BlockDisplay[] a = new BlockDisplay[n];
        final BlockDisplay[] b = new BlockDisplay[n];
        Location[] p0 = arc(center, ff, st, radius, n);
        for (int i = 0; i < n; i++) {
            float th = (float) (t * (0.3 + 0.7 * Math.sin(Math.PI * (i + 0.5) / n)));
            a[i] = c.keep(rod(p0[i], p0[i + 1], th, m), life + 10);
            b[i] = c.keep(rod(p0[i], p0[i + 1], th * 0.4f, Material.WHITE_CONCRETE), life + 10);
        }
        c.repeat(1, life, q -> {
            double u = (q + 1) / (double) life;
            double rr = radius * (1 + 0.35 * u);
            Location cc = center.clone().add(ff.clone().multiply(radius * 0.5 * u));
            Location[] p = arc(cc, ff, st, rr, n);
            double k = 1.0 - u * u;
            for (int i = 0; i < n; i++) {
                float th = (float) (t * (0.3 + 0.7 * Math.sin(Math.PI * (i + 0.5) / n)) * k);
                setRod(a[i], p[i], p[i + 1], Math.max(0.02f, th));
                setRod(b[i], p[i], p[i + 1], Math.max(0.01f, th * 0.4f));
            }
            if (q == life - 1) {
                for (BlockDisplay d : a) shrinkRod(d, 2);
                for (BlockDisplay d : b) shrinkRod(d, 2);
            }
        });
    }

    /** Light pillar growing from the ground to height h, holding, then thinning out. */
    public static void pillar(Ctx c, Location base, float w, float h, Material core, Material shell, int grow, int hold) {
        final BlockDisplay sh = c.keep(Fx.blockBase(base, shell, w, 0.1f, w), grow + hold + 12);
        final BlockDisplay co = c.keep(Fx.blockBase(base, core, w * 0.35f, 0.1f, w * 0.35f), grow + hold + 12);
        later(2, () -> {
            Fx.resizeBase(sh, w, h, w, grow);
            Fx.resizeBase(co, w * 0.35f, h, w * 0.35f, grow);
        });
        later(grow + hold, () -> {
            Fx.resizeBase(sh, 0.05f, h, 0.05f, 6);
            Fx.resizeBase(co, 0.02f, h, 0.02f, 6);
        });
    }

    /** Rays radiating from a centre (sun flares, flash bursts). Returns rods for per-frame control. */
    public static List<BlockDisplay> rays(Ctx c, Location center, int count, Material m, float t, int life) {
        List<BlockDisplay> out = new ArrayList<>();
        for (int i = 0; i < count; i++) out.add(c.keep(rod(center, center.clone().add(0, 0.1, 0), t, m), life));
        return out;
    }

    /** Wireframe dome built ring by ring (static once finished). */
    public static void dome(Ctx c, Location center, double radius, Material m, float t, int buildTicks) {
        final int lat = 5, segs = 28, mer = 12;
        final List<Location[]> all = new ArrayList<>();
        for (int j = 0; j < lat; j++) {
            double e = Math.PI / 2 * j / lat;
            double rr = radius * Math.cos(e), y = radius * Math.sin(e);
            for (int k = 0; k < segs; k++) {
                double a0 = Math.PI * 2 * k / segs, a1 = Math.PI * 2 * (k + 1) / segs;
                all.add(new Location[]{center.clone().add(Math.cos(a0) * rr, y, Math.sin(a0) * rr),
                        center.clone().add(Math.cos(a1) * rr, y, Math.sin(a1) * rr)});
            }
            for (int k = 0; k < mer; k++) {
                double a = Math.PI * 2 * k / mer;
                double e2 = Math.PI / 2 * (j + 1) / lat;
                all.add(new Location[]{center.clone().add(Math.cos(a) * rr, y, Math.sin(a) * rr),
                        center.clone().add(Math.cos(a) * radius * Math.cos(e2), radius * Math.sin(e2), Math.sin(a) * radius * Math.cos(e2))});
            }
        }
        final int per = Math.max(1, (int) Math.ceil(all.size() / (double) Math.max(1, buildTicks)));
        final int[] idx = {0};
        c.repeat(1, buildTicks + 2, i -> {
            for (int q = 0; q < per && idx[0] < all.size(); q++) {
                Location[] s = all.get(idx[0]++);
                c.keep(rod(s[0], s[1], t, m), 0);
            }
        });
    }

    // ------------------------------------------------------------------ bubbles / debris
    public static void bubbles(Ctx c, Location at, int n, Material m, float size, int life) {
        final List<BlockDisplay> ds = new ArrayList<>();
        final double[] ph = new double[n];
        for (int i = 0; i < n; i++) {
            float s = size * (0.5f + R.nextFloat());
            Location l = at.clone().add((R.nextDouble() - 0.5) * 1.2, R.nextDouble() * 1.4, (R.nextDouble() - 0.5) * 1.2);
            BlockDisplay d = c.keep(Fx.block(l, m, s, s, s), life + 6);
            smooth(d, 1, 1);
            ds.add(d);
            ph[i] = R.nextDouble() * 6;
        }
        c.repeat(1, life, t -> {
            for (int i = 0; i < ds.size(); i++) {
                BlockDisplay d = ds.get(i);
                if (!d.isValid()) continue;
                Fx.mv(d, d.getLocation().add(Math.sin(t * 0.3 + ph[i]) * 0.04, 0.07, Math.cos(t * 0.3 + ph[i]) * 0.04));
            }
            if (t == life - 1) for (BlockDisplay d : ds) Fx.resize(d, 0.01f, 0.01f, 0.01f, 4);
        });
    }

    /** Chunks thrown up that fall back down under gravity. */
    public static void debris(Location at, int n, Material[] mats, double power, float size) {
        final List<BlockDisplay> ds = new ArrayList<>();
        final List<Vector> vs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            float s = size * (0.6f + R.nextFloat() * 0.8f);
            BlockDisplay d = Fx.block(at, mats[R.nextInt(mats.length)], s, s, s);
            smooth(d, 1, 1);
            ds.add(d);
            vs.add(new Vector((R.nextDouble() - 0.5) * power, 0.35 + R.nextDouble() * power * 0.8, (R.nextDouble() - 0.5) * power));
        }
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                t++;
                for (int i = 0; i < ds.size(); i++) {
                    BlockDisplay d = ds.get(i);
                    if (!d.isValid()) continue;
                    Vector v = vs.get(i);
                    v.setY(v.getY() - 0.07);
                    Fx.mv(d, d.getLocation().add(v));
                }
                if (t > 24) {
                    for (BlockDisplay d : ds) Fx.rm(d);
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Big impact: ring + debris + flash. */
    public static void impact(Ctx c, Location at, double radius, Material ringMat, Material[] debris) {
        shock(c, at, radius, 8, ringMat, 0.35f);
        shock(c, at, radius * 0.65, 6, Material.WHITE_CONCRETE, 0.2f);
        debris(at.clone().add(0, 0.3, 0), 12, debris, 0.8, 0.45f);
        World w = at.getWorld();
        w.spawnParticle(Particle.EXPLOSION, at, 1, 0, 0, 0, 0);
        Fx.burst(at.clone().add(0, 0.4, 0), c.col, 40, 0.6);
    }

    // ------------------------------------------------------------------ earth: spikes that sink back, cracks
    /** Rock spike that bursts out of the ground and then sinks back into it (it never "thins out"). */
    public static void earthPillar(Ctx c, Location base, float w, float h, Material shellMat, Material tipMat,
                                   int grow, int hold, int sink) {
        final Location g = base.clone();
        g.setY(Ctx.groundY(base) - 0.05);
        final int total = grow + hold + sink + 6;
        final BlockDisplay a = c.keep(Fx.blockBaseYaw(g, shellMat, w, 0.1f, w, 0), total);
        final BlockDisplay b = c.keep(Fx.blockBaseYaw(g, tipMat, w * 0.62f, 0.1f, w * 0.62f, Math.PI / 4), total);
        final float ha = h * 0.7f, hb = h * 1.35f;
        later(1, () -> {
            Fx.resizeBaseYaw(a, w, ha, w, 0, grow);
            Fx.resizeBaseYaw(b, w * 0.62f, hb, w * 0.62f, Math.PI / 4, grow);
        });
        later(grow + hold, () -> {
            Fx.resizeBaseYaw(a, w, 0.05f, w, 0, sink);
            Fx.resizeBaseYaw(b, w * 0.62f, 0.05f, w * 0.62f, Math.PI / 4, sink);
        });
        later(grow + hold + sink + 2, () -> { Fx.rm(a); Fx.rm(b); });
    }

    /** A rod that lasts {@code life} ticks and then sinks into the ground (instead of thinning out). */
    public static BlockDisplay lineSink(Ctx c, Location a, Location b, float t, Material m, int life) {
        BlockDisplay d = c.keep(rod(a, b, t, m), life + 20);
        sinkAndRemove(d, life);
        return d;
    }

    private static void sinkAndRemove(BlockDisplay d, int delay) {
        later(delay, () -> {
            if (d == null || !d.isValid()) return;
            smooth(d, 6, 6);
            d.teleport(d.getLocation().subtract(0, 0.6, 0));
            later(8, () -> Fx.rm(d));
        });
    }

    /** Jagged cracks following the terrain, radiating from a centre. Glow cores + dark edges, sink away after {@code life}. */
    public static void crack(Ctx c, Location center, double radius, int branches, int life) {
        for (int b = 0; b < branches; b++) {
            double ang = Math.PI * 2 * b / branches + (R.nextDouble() - 0.5) * 0.5;
            double len = radius * (0.65 + R.nextDouble() * 0.35);
            double dist = 0.6;
            Location prev = center.clone();
            prev.setY(Ctx.groundY(prev) + 0.06);
            int seg = 0;
            while (dist < len) {
                dist += 0.9 + R.nextDouble() * 0.9;
                ang += (R.nextDouble() - 0.5) * 0.75;
                Location next = center.clone().add(Math.cos(ang) * dist, 0, Math.sin(ang) * dist);
                next.setY(Ctx.groundY(next) + 0.06);
                float w = (float) (0.36 * (1.0 - 0.7 * dist / radius)) + 0.08f;
                BlockDisplay d1 = c.keep(rod(prev, next, w, Material.BLACK_CONCRETE), life + 20);
                sinkAndRemove(d1, life);
                if (seg % 2 == 0) {
                    BlockDisplay d2 = c.keep(rod(prev.clone().add(0, 0.03, 0), next.clone().add(0, 0.03, 0), w * 0.45f, Material.MAGMA_BLOCK), life + 20);
                    sinkAndRemove(d2, life);
                }
                if (seg > 1 && R.nextInt(3) == 0) {
                    double ba = ang + (R.nextBoolean() ? 1 : -1) * (0.7 + R.nextDouble() * 0.5);
                    double bl = 1.5 + R.nextDouble() * 2.5;
                    Location tip = next.clone().add(Math.cos(ba) * bl, 0, Math.sin(ba) * bl);
                    tip.setY(Ctx.groundY(tip) + 0.06);
                    BlockDisplay d3 = c.keep(rod(next, tip, w * 0.6f, Material.BLACK_CONCRETE), life + 20);
                    sinkAndRemove(d3, life);
                }
                prev = next;
                seg++;
            }
        }
        center.getWorld().spawnParticle(Particle.BLOCK, center, 40, radius * 0.3, 0.2, radius * 0.3, 0.1, Material.DIRT.createBlockData());
    }
}
