package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.util.Interval;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.*;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The Verdon massifs, part of the world's own terrain (not pasted on top of it):
 *  - In a few places per world the land is lifted (70-110 blocks in the middle) and slopes down over 2,000-4,000 blocks
 *    to the land around it. Only height is added: the biomes, surface, trees and villages stay the world's own.
 *    River valleys, the sea and the water at the gorge's ends are never lifted, so they keep their water.
 *  - A gorge runs right through each massif. Its river lies at sea level and always starts and ends in water that was
 *    already there (sea, river or lake), so the water joins up by itself. Walls, floor and water come from the game's
 *    own terrain and surface rules, like any valley.
 * A massif is only planned where both ends of the gorge reach water and the land is not too high (mountains).
 */
public final class Verdon {
    /** Grid of canyon cells. Worlds that already have canyons keep the old wide grid, so nothing they explored ever moves;
     *  new worlds get the closer grid with smaller, higher massifs. */
    static final int CELL_LEGACY = 14000, CELL_NEW = 7500;
    /** The grid for a new world (config canyonSpacing); a world keeps the grid it was made with (saved with its canyons). */
    static volatile int NEW_CELL = CELL_NEW;
    /** New canyons take the rock of their land (config canyonVariety). */
    static volatile boolean VARIETY = false;
    /** Rock of a canyon: limestone (the original), red rock, sandstone, granite. */
    static final int LIMESTONE = 0, RED_ROCK = 1, SANDSTONE = 2, GRANITE = 3;
    volatile int cellSize = 0;
    boolean legacy() { return cellSize() == CELL_LEGACY; }
    public int cellSize() {
        int c = cellSize;
        if (c != 0) return c;
        if (WORLD_DIR == null) return NEW_CELL;            // not decided before the world folder is known
        synchronized (this) {
            if (cellSize == 0) {
                if (decisions == null && WORLD_DIR != null) decisions = loadDecisions();
                cellSize = gridFromFile != 0 ? gridFromFile : (decisions != null && !decisions.isEmpty() ? CELL_LEGACY : NEW_CELL);
            }
            return cellSize;
        }
    }
    private int gridFromFile = 0;
    static final Map<RandomState, Verdon> BY_STATE = Collections.synchronizedMap(new WeakHashMap<>());
    static Verdon of(RandomState rs) { return rs == null ? null : BY_STATE.get(rs); }

    final long seed; final int sea, floor;
    final DensityFunction naturalSurface, origFinal, ridgesFn, contFn, tempFn, humidFn;
    volatile RandomState rs;
    final ConcurrentHashMap<Long, Massif> cells = new ConcurrentHashMap<>();
    static final Massif NONE = new Massif();
    int replaced;

    Verdon(long seed, int sea, NoiseRouter r) { this.seed = seed; this.sea = sea; this.floor = sea - 5; this.naturalSurface = r.chunkSurfaceLevel(); this.origFinal = r.finalDensity(); this.ridgesFn = r.ridges(); this.contFn = r.continents(); this.tempFn = r.temperature(); this.humidFn = r.vegetation(); }

    // ------------------------------------------------------------------ hooking into the terrain
    NoiseRouter wrap(NoiseRouter r) {
        DensityFunction depth = r.depth();
        DensityFunction up = new Uplift(this, r.ridges(), r.continents());
        // the terrain's 'depth' (height gradient + offset); terrain mods name it their own way (e.g. tectonic:depth)
        DfRewriteRule rule = new DfRewriteRule() {
            final IdentityHashMap<DensityFunction, DensityFunction> memo = new IdentityHashMap<>();
            @Override public DensityFunction rewrite(DensityFunction f) {
                if (f.equals(depth) || isDepth(f)) { replaced++; if (calib == null) calib = f; return DensityFunctions.add(f, up); }
                DensityFunction m = memo.get(f);
                if (m != null) return m;
                m = f.rewriteChildren(this);
                memo.put(f, m);
                return m;
            }
        };
        DensityFunction fd = rule.rewrite(r.finalDensity()), surf = rule.rewrite(r.chunkSurfaceLevel());
        if (replaced == 0) {
            Set<String> keys = new TreeSet<>();
            DfRewriteRule spy = new DfRewriteRule() {
                final Set<DensityFunction> seen = Collections.newSetFromMap(new IdentityHashMap<>());
                @Override public DensityFunction rewrite(DensityFunction f) {
                    if (!seen.add(f)) return f;
                    if (f instanceof DensityFunctions.HolderHolder h) keys.add(h.function().unwrapKey().map(k -> k.identifier().toString()).orElse("?"));
                    f.rewriteChildren(this); return f;
                }
            };
            spy.rewrite(r.finalDensity());
            String ds = String.valueOf(depth); if (ds.length() > 300) ds = ds.substring(0, 300);
            AllayCompanions.LOG.info("Allay Companions: depth is {}: {}", depth.getClass().getSimpleName(), ds);
            AllayCompanions.LOG.info("Allay Companions: final density uses {}", keys);
        }
        AllayCompanions.LOG.info("Allay Companions: Verdon massifs hooked into the terrain ({} height link(s))", replaced);
        finalLifted = DensityFunctions.min(fd, new Carve(this));
        return new NoiseRouter(r.temperature(), r.vegetation(), r.continents(), r.erosion(), r.depth(), r.ridges(),
                DensityFunctions.min(surf, new CarveTop(this)), finalLifted);
    }

    volatile DensityFunction calib, finalLifted;
    volatile double perBlock = -1;
    static boolean isDepth(DensityFunction f) {
        if (!(f instanceof DensityFunctions.HolderHolder h)) return false;
        String k = h.function().unwrapKey().map(x -> x.identifier().getPath()).orElse("");
        return k.equals("depth") || k.endsWith("/depth");
    }
    /** How much 'depth' changes per block of height here (1/128 in vanilla; other terrain mods scale it). */
    double perBlock() {
        if (perBlock > 0) return perBlock;
        RandomState s = rs;
        if (s == null || calib == null) return 1 / 128.0;
        double sum = 0; int n = 0;
        for (int[] p : new int[][]{{0, 0}, {1000, -700}, {-1300, 900}})
            for (int y = 40; y <= 200; y += 40) { sum += s.sampleBlockValueUncached(calib, p[0], y, p[1]) - s.sampleBlockValueUncached(calib, p[0], y + 10, p[1]); n++; }
        double k = sum / n / 10;
        perBlock = k > 1e-5 && k < 0.1 ? k : 1 / 128.0;
        AllayCompanions.LOG.info("Allay Companions: terrain depth changes {} per block", String.format(Locale.ROOT, "%.5f", perBlock));
        return perBlock;
    }

    // ------------------------------------------------------------------ the massifs
    static final class Massif {
        double cx, cz, R, H, ph1, ph2, ph3, ph4;
        double[] px, pz, wb, sl; int n;
        double ex0, ez0, ex1, ez1;                 // the two ends, in water
        int site; double sx, sz, nx, nz, siteSurf;
        int gx0, gz0, gw, gh; int[][] grid;         // segments per 32-block square
        double minX, maxX, minZ, maxZ;
        double high;                                // highest natural land in it
        volatile GorgeStructure.Piece sitePiece;    // the quest site, once worked out
        double[][] peaks = new double[0][];         // {x, z, radius, height}: rugged peaks along the rims, snow on top; [0] holds the Wizard's lair
        /** 1: the first canyons (a deep slot, kept exactly as they are); 2: canyons planned since 1.1 (river pools, benches and
         *  terraces, layered limestone, green walls, waterfalls). A canyon never changes style once any of its land exists. */
        int style = 1;
        int rock = LIMESTONE;                       // since 1.3: the rock of the walls, after the climate (old canyons: limestone)
        boolean gen13;                              // planned by 1.3 or later (its village may take a wood of its own)
        double[] wb2, b1, b2, bwA, bwB;              // style 2: river half-width, bench heights, bench widths per side
    }

    static long hash(long a, long b, long c) {
        long h = a * 0x9E3779B97F4A7C15L ^ b * 0xC2B2AE3D27D4EB4FL ^ c * 0x165667B19E3779F9L;
        h ^= h >>> 31; h *= 0x94D049BB133111EBL; h ^= h >>> 29; return h;
    }
    static double rnd(long h, int k) { return ((hash(h, k, 77) >>> 11) & ((1L << 53) - 1)) / (double) (1L << 53); }

    /** The height the land would have without the massif (the top solid block of the world's own terrain). */
    double natural(double x, double z) { return natural(x, z, Integer.MIN_VALUE); }
    /** Same, starting the search near a height we expect (the land next to it): a handful of samples instead of a full column. */
    double natural(double x, double z, int hint) {
        RandomState s = rs;
        if (s == null) return sea;
        int ix = (int) Math.floor(x), iz = (int) Math.floor(z);
        if (hint == Integer.MIN_VALUE) {
            int y = 300;
            while (y > -56 && s.sampleBlockValueUncached(origFinal, ix, y, iz) <= 0) y -= 10;
            return refine(s, ix, iz, y);
        }
        int y = Math.max(-56, Math.min(310, hint));
        if (s.sampleBlockValueUncached(origFinal, ix, y, iz) > 0) {
            // solid: climb in steps of 6 until air, then come back down to the top block
            int up = y;
            while (up < 316 && s.sampleBlockValueUncached(origFinal, ix, up + 6, iz) > 0) up += 6;
            return refine(s, ix, iz, up);
        }
        while (y > -56 && s.sampleBlockValueUncached(origFinal, ix, y, iz) <= 0) y -= 6;
        return refine(s, ix, iz, y);
    }
    /** From a solid block at y, the top of the solid land within the next few blocks up. */
    private int refine(RandomState s, int ix, int iz, int y) {
        int lo = y, hi = Math.min(318, y + 10);
        while (hi - lo > 1) { int mid = (lo + hi) >>> 1; if (s.sampleBlockValueUncached(origFinal, ix, mid, iz) > 0) lo = mid; else hi = mid; }
        return lo;
    }

    /** The rock of a new canyon, after the climate of its land: dry and hot gives red rock or sandstone, cold gives granite,
     *  the rest limestone (now and then granite). The same for the same world and place. */
    int rockFor(double x, double z, long h) {
        RandomState s = rs;
        if (s == null) return LIMESTONE;
        double t = 0, w = 0; int n = 0;
        for (int[] o : new int[][]{{0, 0}, {600, 0}, {-600, 0}, {0, 600}, {0, -600}}) {
            t += s.sampleBlockValueUncached(tempFn, (int) x + o[0], sea + 40, (int) z + o[1]);
            w += s.sampleBlockValueUncached(humidFn, (int) x + o[0], sea + 40, (int) z + o[1]); n++;
        }
        t /= n; w /= n;
        double k = rnd(h, 120);
        if (t > 0.2 && w < -0.1) return t > 0.55 && w < -0.35 && k < 0.6 ? SANDSTONE : RED_ROCK;
        if (t < -0.45) return GRANITE;
        return k < 0.2 ? GRANITE : LIMESTONE;
    }

    /** The rock of the canyon that holds (x, z), from the massifs already planned (limestone if none). */
    private final ThreadLocal<long[]> lastRock = ThreadLocal.withInitial(() -> new long[]{Long.MIN_VALUE, 0});
    int rockAt(int x, int z) {
        long key = ((long) (x >> 4) << 32) ^ ((z >> 4) & 0xffffffffL);
        long[] c = lastRock.get();
        if (c[0] == key) return (int) c[1];
        int ix = Math.floorDiv(x, cellSize()), iz = Math.floorDiv(z, cellSize()), best = LIMESTONE; double bd = Double.MAX_VALUE;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Massif m = cells.get(((long) (ix + a) << 32) ^ ((iz + b) & 0xffffffffL));
            if (m == null || m == NONE) continue;
            double d = Math.hypot(m.cx - x, m.cz - z);
            if (d < bd && d < m.R * 2) { bd = d; best = m.rock; }
        }
        c[0] = key; c[1] = best;
        return best;
    }

    Massif cell(int ix, int iz) {
        if (rs == null || WORLD_DIR == null) return NONE;
        return cells.computeIfAbsent(((long) ix << 32) ^ (iz & 0xffffffffL), k -> decide(ix, iz));
    }

    // ------------------------------------------------------------------ never change land that was already explored
    /** The world folder (set when the server starts). */
    public static volatile java.nio.file.Path WORLD_DIR;
    private Map<String, com.google.gson.JsonElement> decisions;

    /** A massif is only made where none of its land (lift and gorge) touches a region that was already generated.
     *  The massif itself is saved, so after a restart it is read back at once, exactly the same (no planning, no waiting). */
    Massif decide(int ix, int iz) {
        String key = ix + "," + iz;
        com.google.gson.JsonElement d;
        synchronized (this) {
            if (decisions == null) decisions = loadDecisions();
            d = decisions.get(key);
        }
        if (d != null) {
            if (d.isJsonPrimitive()) return NONE;
            Massif m;
            try { m = fromJson(d.getAsJsonObject()); }
            catch (Exception e) { AllayCompanions.LOG.warn("Allay Companions: could not read massif {}", key, e); return NONE; }
            if (m.style < 2 && !touchesExplored(m)) {
                // planned before, but nothing of it was generated yet: it may still get the new look
                m.style = 2; finishPath(m);
                synchronized (this) { decisions.put(key, toJson(m)); saveDecisions(); }
                AllayCompanions.LOG.info("Allay Companions: canyon at {} {} gets the new look (none of its land exists yet)", (int) m.cx, (int) m.cz);
            }
            return m;
        }
        Massif m = plan(ix, iz);                               // outside the lock: other cells can be planned at the same time
        if (m != NONE && touchesExplored(m)) {
            AllayCompanions.LOG.info("Allay Companions: Verdon massif at {} {} skipped: it would change land that was already explored", (int) m.cx, (int) m.cz);
            m = NONE;
        }
        synchronized (this) {
            decisions.put(key, m == NONE ? new com.google.gson.JsonPrimitive(0) : toJson(m));
            saveDecisions();
        }
        return m;
    }
    java.nio.file.Path decisionFile() { return WORLD_DIR.resolve("allay_companions").resolve("verdon_massifs.json"); }
    Map<String, com.google.gson.JsonElement> loadDecisions() {
        Map<String, com.google.gson.JsonElement> out = new HashMap<>();
        try {
            var f = decisionFile();
            if (java.nio.file.Files.exists(f)) {
                var o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(f)).getAsJsonObject();
                if (o.get("seed").getAsLong() == seed) {
                    for (var e : o.getAsJsonObject("cells").entrySet()) out.put(e.getKey(), e.getValue());
                    gridFromFile = o.has("grid") ? o.get("grid").getAsInt() : (out.isEmpty() ? 0 : CELL_LEGACY);
                }
            }
        } catch (Exception e) { AllayCompanions.LOG.warn("Allay Companions: could not read verdon_massifs.json", e); }
        return out;
    }
    void saveDecisions() {
        try {
            var o = new com.google.gson.JsonObject(); o.addProperty("seed", seed); o.addProperty("grid", cellSize());
            var c = new com.google.gson.JsonObject();
            for (var e : decisions.entrySet()) c.add(e.getKey(), e.getValue());
            o.add("cells", c);
            java.nio.file.Files.createDirectories(decisionFile().getParent());
            var tmp = decisionFile().resolveSibling("verdon_massifs.json.tmp");
            java.nio.file.Files.writeString(tmp, o.toString());
            java.nio.file.Files.move(tmp, decisionFile(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception e) { AllayCompanions.LOG.warn("Allay Companions: could not save verdon_massifs.json", e); }
    }

    // ------------------------------------------------------------------ planning ahead, so nobody waits
    private static final java.util.concurrent.ExecutorService AHEAD = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Allay Companions canyon planner"); t.setDaemon(true); t.setPriority(Thread.MIN_PRIORITY); return t;
    });
    private final Set<Long> queued = ConcurrentHashMap.newKeySet();
    /** Plan the massifs around a player in the background, long before their chunks are generated. */
    void planAround(int x, int z) {
        if (rs == null || WORLD_DIR == null) return;
        int ix = Math.floorDiv(x, cellSize()), iz = Math.floorDiv(z, cellSize());
        for (int r = 0; r <= 2; r++) for (int a = -r; a <= r; a++) for (int b = -r; b <= r; b++) {
            if (Math.max(Math.abs(a), Math.abs(b)) != r) continue;
            int cx = ix + a, cz = iz + b;
            long k = ((long) cx << 32) ^ (cz & 0xffffffffL);
            if (cells.containsKey(k) || !queued.add(k)) continue;
            AHEAD.submit(() -> {
                try {
                    Massif m = cell(cx, cz);
                    if (m != NONE && m.peaks.length > 0) GorgeStructure.piece(this, m, -64, 320);   // the quest site's heights too
                } catch (Throwable t) { AllayCompanions.LOG.warn("Allay Companions: planning a Verdon massif failed", t); }
            });
        }
    }
    boolean touchesExplored(Massif m) {
        Set<Long> regions = new HashSet<>();
        for (var dir : new java.nio.file.Path[]{WORLD_DIR.resolve("region"), WORLD_DIR.resolve("dimensions/minecraft/overworld/region")}) {
            if (!java.nio.file.Files.isDirectory(dir)) continue;
            try (var st = java.nio.file.Files.list(dir)) {
                st.forEach(f -> {
                    String[] p = f.getFileName().toString().split("\\.");
                    if (p.length == 4 && p[0].equals("r") && p[3].equals("mca")) {
                        try { regions.add(((long) Integer.parseInt(p[1]) << 32) ^ (Integer.parseInt(p[2]) & 0xffffffffL)); } catch (NumberFormatException ignored) {}
                    }
                });
            } catch (Exception e) { return true; }
        }
        double lift = m.R * 1.35 * 1.32 + 64;
        for (long k : regions) {
            int rx = (int) (k >> 32), rz = (int) k;
            double x0 = rx * 512.0, z0 = rz * 512.0, x1 = x0 + 512, z1 = z0 + 512;
            double dx = Math.max(0, Math.max(x0 - m.cx, m.cx - x1)), dz = Math.max(0, Math.max(z0 - m.cz, m.cz - z1));
            if (Math.hypot(dx, dz) < lift) return true;
            if (x1 >= m.minX - MAXW - 64 && x0 <= m.maxX + MAXW + 64 && z1 >= m.minZ - MAXW - 64 && z0 <= m.maxZ + MAXW + 64) {
                for (int i = 0; i < m.n; i += 4)
                    if (m.px[i] >= x0 - MAXW - 64 && m.px[i] <= x1 + MAXW + 64 && m.pz[i] >= z0 - MAXW - 64 && m.pz[i] <= z1 + MAXW + 64) return true;
            }
        }
        return false;
    }

    Massif plan(int ix, int iz) {
        long h = hash(seed, ix, iz);
        boolean old = legacy();
        if (rnd(h, 0) > (old ? 0.7 : 0.85)) return NONE;
        Massif m = new Massif();
        m.style = 2;
        if (old) {
            m.R = 3000 + rnd(h, 1) * 3000;                 // slopes over 2,000-4,000 blocks (the top is the inner third)
            m.H = 75 + rnd(h, 2) * 35;
        } else {
            m.R = (2000 + rnd(h, 1) * 1800) * Math.max(0.55, Math.min(1, cellSize() / (double) CELL_NEW));   // a closer grid: smaller massifs
            m.H = 105 + rnd(h, 2) * 40;                    // and higher
        }
        m.cx = ix * (double) cellSize() + cellSize() * (0.25 + 0.5 * rnd(h, 3));
        m.cz = iz * (double) cellSize() + cellSize() * (0.25 + 0.5 * rnd(h, 4));
        if (!old) {
            // two massifs never grow into each other: where they would, only the one with the higher draw is made
            double mine = rnd(h, 99);
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                if (a == 0 && b == 0) continue;
                long hn = hash(seed, ix + a, iz + b);
                if (rnd(hn, 0) > 0.85) continue;
                double nr = 2000 + rnd(hn, 1) * 1800;
                double ncx = (ix + a) * (double) cellSize() + cellSize() * (0.25 + 0.5 * rnd(hn, 3));
                double ncz = (iz + b) * (double) cellSize() + cellSize() * (0.25 + 0.5 * rnd(hn, 4));
                if (Math.hypot(ncx - m.cx, ncz - m.cz) < (m.R + nr) * 0.7 && rnd(hn, 99) > mine) return NONE;   // the cores would merge (slopes may meet)
            }
        }
        m.ph1 = rnd(h, 5) * 6.283; m.ph2 = rnd(h, 6) * 6.283; m.ph3 = rnd(h, 7) * 6.283; m.ph4 = rnd(h, 8) * 6.283;
        long t0 = System.currentTimeMillis();
        // not in the sea, not on mountains that would go through the build limit. In a new world a few spots in the cell
        // are tried (the first one stays the same, so the neighbours' check above still holds for most of them)
        double H0 = m.H, high = 0;
        boolean ok = false;
        for (int tryC = 0; tryC < (old ? 1 : 5) && !ok; tryC++) {
            if (tryC > 0) {
                m.cx = ix * (double) cellSize() + cellSize() * (0.2 + 0.6 * rnd(h, 40 + tryC));
                m.cz = iz * (double) cellSize() + cellSize() * (0.2 + 0.6 * rnd(h, 50 + tryC));
            }
            if (natural(m.cx, m.cz) < sea + 3) continue;
            high = 0;
            for (int a = 0; a < 12; a++) for (double f : new double[]{0.15, 0.4}) {
                double ang = a * Math.PI / 6;
                high = Math.max(high, natural(m.cx + Math.cos(ang) * m.R * f, m.cz + Math.sin(ang) * m.R * f));
            }
            m.H = Math.min(H0, 300 - high);
            ok = m.H >= (old ? 55 : 80);
        }
        if (!ok) return NONE;
        m.high = high;
        m.gen13 = VARIETY && !old;
        if (VARIETY && !old) m.rock = rockFor(m.cx, m.cz, h);
        // the river: from water, through the middle, to water
        // (a new world wants a long one: near the water at its ends the land is not lifted, so a short gorge stays low)
        List<double[]> best = null;
        double bestLen = 0, minLen = old ? 0 : 1100;
        for (int tryA = 0; tryA < (old ? 4 : 8) && (best == null || bestLen < minLen); tryA++) {
            double a0 = rnd(h, 10 + tryA) * Math.PI;
            List<double[]> fwd = trace(m, a0, h, 1), back = fwd == null ? null : trace(m, a0 + Math.PI, h, -1);
            if (fwd == null || back == null) continue;
            List<double[]> all = new ArrayList<>();
            for (int i = back.size() - 1; i >= 1; i--) all.add(back.get(i));
            all.addAll(fwd);
            double len = 0;
            for (int i = 1; i < all.size(); i++) len += Math.hypot(all.get(i)[0] - all.get(i - 1)[0], all.get(i)[1] - all.get(i - 1)[1]);
            if (best == null || len > bestLen) { best = all; bestLen = len; }
        }
        if (best != null && bestLen < minLen) { AllayCompanions.LOG.info("Allay Companions: no Verdon massif in cell {},{} (gorge only {} blocks)", ix, iz, (int) bestLen); return NONE; }
        if (best == null) { AllayCompanions.LOG.info("Allay Companions: no Verdon massif in cell {},{} (no water at both ends; {} ms)", ix, iz, System.currentTimeMillis() - t0); return NONE; }
        m.n = best.size(); m.px = new double[m.n]; m.pz = new double[m.n];
        for (int i = 0; i < m.n; i++) { m.px[i] = best.get(i)[0]; m.pz[i] = best.get(i)[1]; }
        finishPath(m);
        // the quest site: where the gorge is deepest, not far from the middle
        double bestS = -1; int c = m.n / 2;
        for (int i = 6; i < m.n - 2; i += 6) {
            if (Math.hypot(m.px[i] - m.cx, m.pz[i] - m.cz) > m.R * 0.3) continue;
            double tx = m.px[i + 1] - m.px[i - 1], tz = m.pz[i + 1] - m.pz[i - 1], l = Math.hypot(tx, tz);
            double nx = -tz / l, nz = tx / l, s = Double.MAX_VALUE;
            for (int sd : new int[]{-1, 1}) {
                double qx = m.px[i] + nx * 45 * sd, qz = m.pz[i] + nz * 45 * sd;
                s = Math.min(s, natural(qx, qz) + liftAt(m, qx, qz));
            }
            double lm = Math.max(liftMask(m.px[i] + nx * 95, m.pz[i] + nz * 95), liftMask(m.px[i] - nx * 95, m.pz[i] - nz * 95));
            if (!old && lm < 0.85) s -= 1000;              // the Wizard's peak needs land that is really lifted (no river valley, no sea)
            if (s > bestS) { bestS = s; c = i; }
        }
        if (bestS < -500) bestS += 1000;
        m.siteSurf = bestS < 0 ? sea + 60 : bestS;
        setSite(m, c);
        // a few rugged peaks along the rims, the first one (beside the quest site) holds the Wizard's lair in its snowy top
        // (each peak is kept below the build limit: its height depends on the land under it)
        List<double[]> pk = new ArrayList<>();
        {
            // the lair's peak goes on the side where the land is really lifted (not a river valley or the sea)
            double lairSide = liftMask(m.sx + m.nx * 95, m.sz + m.nz * 95) >= liftMask(m.sx - m.nx * 95, m.sz - m.nz * 95) ? 1 : -1;
            if (lairSide < 0) { m.nx = -m.nx; m.nz = -m.nz; }
            double lx = m.sx + m.nx * 95, lz = m.sz + m.nz * 95;
            double cap = 300 - natural(lx, lz) - m.H;
            pk.add(new double[]{lx, lz, 235, Math.max(30, Math.min(cap, 85 + rnd(h, 40) * 20))});
            int k = 0;
            for (int off : new int[]{-70, 70, -150, 150, -230, 230}) {
                int i = c + off;
                if (i < 2 || i >= m.n - 2) continue;
                if (Math.hypot(m.px[i] - m.cx, m.pz[i] - m.cz) > m.R * 0.6) continue;
                double ttx = m.px[i + 1] - m.px[i - 1], ttz = m.pz[i + 1] - m.pz[i - 1], ll = Math.hypot(ttx, ttz);
                double side = rnd(h, 50 + k) < 0.5 ? -1 : 1, dist = 80 + rnd(h, 60 + k) * 70;
                double qx = m.px[i] - ttz / ll * dist * side, qz = m.pz[i] + ttx / ll * dist * side;
                double cp = 300 - natural(qx, qz) - m.H;
                if (cp > 35) pk.add(new double[]{qx, qz, 180 + rnd(h, 70 + k) * 120, Math.min(cp, 50 + rnd(h, 80 + k) * 45)});
                k++;
            }
        }
        m.peaks = pk.toArray(new double[0][]);
        AllayCompanions.LOG.info("Allay Companions: Verdon massif at {} {} (radius {}, +{} high), gorge {} blocks long from {} {} to {} {}, quest site {} {} ({} ms)",
                (int) m.cx, (int) m.cz, (int) m.R, (int) m.H, m.n * 8, (int) m.ex0, (int) m.ez0, (int) m.ex1, (int) m.ez1, (int) m.sx, (int) m.sz, System.currentTimeMillis() - t0);
        return m;
    }

    /** Walk out from the middle until the river reaches water that is already there. */
    List<double[]> trace(Massif m, double a0, long h, int dir) {
        List<double[]> out = new ArrayList<>();
        double x = m.cx, z = m.cz, p1 = rnd(h, 20 + dir) * 6.283, p2 = rnd(h, 30 + dir) * 6.283;
        out.add(new double[]{x, z});
        double max = m.R + 2200;
        int hint = (int) natural(x, z);
        for (double t = 8; t <= max; t += 8) {
            double a = a0 + 0.45 * Math.sin(t / 420.0 + p1) + 0.22 * Math.sin(t / 130.0 + p2);
            x += Math.cos(a) * 8; z += Math.sin(a) * 8;
            out.add(new double[]{x, z});
            if (t <= 400 || ((int) t) % 32 != 0) continue;          // look at the land every 32 blocks
            double nat = natural(x, z, hint);
            hint = (int) nat;
            if (nat <= sea - 3) {
                // water: step back to where it really starts (at most 3 points), then a little further in while it stays water
                while (out.size() > 2) {
                    double[] prev = out.get(out.size() - 2);
                    if (natural(prev[0], prev[1], hint) > sea - 3) break;
                    out.remove(out.size() - 1);
                }
                double[] last = out.get(out.size() - 1); x = last[0]; z = last[1];
                for (int k = 0; k < 4; k++) {
                    double nx2 = x + Math.cos(a) * 8, nz2 = z + Math.sin(a) * 8;
                    if (natural(nx2, nz2, hint) > sea - 3) break;
                    x = nx2; z = nz2; out.add(new double[]{x, z});
                }
                return out;
            }
        }
        return null;
    }

    /** Everything that follows from the river line itself (also when a massif is read back from the save file). */
    void finishPath(Massif m) {
        m.wb = new double[m.n]; m.sl = new double[m.n];
        m.minX = m.minZ = 1e18; m.maxX = m.maxZ = -1e18;
        for (int i = 0; i < m.n; i++) {
            m.wb[i] = 5.5 + 1.6 * Math.sin(i * 0.045 + m.ph3) + 0.8 * Math.sin(i * 0.13 + m.ph1);
            m.sl[i] = 0.21 + 0.06 * Math.sin(i * 0.027 + m.ph4);
            m.minX = Math.min(m.minX, m.px[i]); m.maxX = Math.max(m.maxX, m.px[i]); m.minZ = Math.min(m.minZ, m.pz[i]); m.maxZ = Math.max(m.maxZ, m.pz[i]);
        }
        m.ex0 = m.px[0]; m.ez0 = m.pz[0]; m.ex1 = m.px[m.n - 1]; m.ez1 = m.pz[m.n - 1];
        if (m.style >= 2) {
            m.wb2 = new double[m.n]; m.b1 = new double[m.n]; m.b2 = new double[m.n]; m.bwA = new double[m.n]; m.bwB = new double[m.n];
            for (int i = 0; i < m.n; i++) {
                // the river: 12-18 wide, with deep green pools where it widens
                double pool = Math.pow(Math.max(0, Math.sin(i * 0.085 + m.ph4)), 6);
                m.wb2[i] = 7 + 1.8 * Math.sin(i * 0.05 + m.ph3) + 0.8 * Math.sin(i * 0.17 + m.ph1) + 7 * pool;
                // terraces: a first bench above the narrow lower gorge, a second one higher up; wide on one side, narrow on the other,
                // swapping sides along the canyon, so one wall is a sheer cliff and the other steps up in green terraces
                m.b1[i] = 26 + 14 * (0.5 + 0.5 * Math.sin(i * 0.021 + m.ph2)) + 4 * Math.sin(i * 0.11 + m.ph3);
                m.b2[i] = m.b1[i] + 34 + 14 * (0.5 + 0.5 * Math.sin(i * 0.017 + m.ph1));
                double sw = Math.sin(i * 0.028 + m.ph1);
                m.bwA[i] = 3 + 15 * (0.5 + 0.5 * sw) + 2 * Math.sin(i * 0.23 + m.ph2);
                m.bwB[i] = 3 + 15 * (0.5 - 0.5 * sw) + 2 * Math.sin(i * 0.19 + m.ph4);
            }
        }
        buildGrid(m);
    }
    /** Whether another stretch of the same canyon passes close to path point i (a loop or hairpin: two canyons side by side). */
    static boolean foldsBack(Massif m, int i) {
        for (int j = 0; j < m.n; j++) if (Math.abs(j - i) > 25 && Math.hypot(m.px[j] - m.px[i], m.pz[j] - m.pz[i]) < 130) return true;
        return false;
    }

    /** How sharply the canyon turns at path point i (radians), over about 50 blocks either way. */
    static double bend(Massif m, int i) {
        int a = Math.max(0, i - 6), b = Math.min(m.n - 1, i + 6);
        double ax = m.px[i] - m.px[a], az = m.pz[i] - m.pz[a], bx = m.px[b] - m.px[i], bz = m.pz[b] - m.pz[i];
        double la = Math.hypot(ax, az), lb = Math.hypot(bx, bz);
        if (la < 1e-6 || lb < 1e-6) return 0;
        return Math.acos(Math.max(-1, Math.min(1, (ax * bx + az * bz) / (la * lb))));
    }

    static void setSite(Massif m, int c) {
        m.site = c; m.sx = m.px[c]; m.sz = m.pz[c];
        double tx = m.px[Math.min(m.n - 1, c + 1)] - m.px[Math.max(0, c - 1)], tz = m.pz[Math.min(m.n - 1, c + 1)] - m.pz[Math.max(0, c - 1)], l = Math.hypot(tx, tz);
        m.nx = -tz / l; m.nz = tx / l;
    }
    static com.google.gson.JsonObject toJson(Massif m) {
        var o = new com.google.gson.JsonObject();
        for (var e : new Object[][]{{"cx", m.cx}, {"cz", m.cz}, {"R", m.R}, {"H", m.H}, {"ph1", m.ph1}, {"ph2", m.ph2}, {"ph3", m.ph3}, {"ph4", m.ph4}, {"high", m.high}, {"siteSurf", m.siteSurf}})
            o.addProperty((String) e[0], Math.round((Double) e[1] * 1000) / 1000.0);
        o.addProperty("site", m.site);
        o.addProperty("style", m.style);
        if (m.rock != LIMESTONE) o.addProperty("rock", m.rock);
        if (m.gen13) o.addProperty("gen", 13);
        var pts = new com.google.gson.JsonArray();
        for (int i = 0; i < m.n; i++) { pts.add(Math.round(m.px[i] * 100) / 100.0); pts.add(Math.round(m.pz[i] * 100) / 100.0); }
        o.add("path", pts);
        var pk = new com.google.gson.JsonArray();
        for (double[] p : m.peaks) { var a = new com.google.gson.JsonArray(); for (double v : p) a.add(Math.round(v * 100) / 100.0); pk.add(a); }
        o.add("peaks", pk);
        return o;
    }
    Massif fromJson(com.google.gson.JsonObject o) {
        Massif m = new Massif();
        m.cx = o.get("cx").getAsDouble(); m.cz = o.get("cz").getAsDouble(); m.R = o.get("R").getAsDouble(); m.H = o.get("H").getAsDouble();
        m.ph1 = o.get("ph1").getAsDouble(); m.ph2 = o.get("ph2").getAsDouble(); m.ph3 = o.get("ph3").getAsDouble(); m.ph4 = o.get("ph4").getAsDouble();
        m.high = o.get("high").getAsDouble(); m.siteSurf = o.get("siteSurf").getAsDouble();
        m.style = o.has("style") ? o.get("style").getAsInt() : 1;
        m.rock = o.has("rock") ? o.get("rock").getAsInt() : LIMESTONE;
        m.gen13 = o.has("gen") && o.get("gen").getAsInt() >= 13;
        var pts = o.getAsJsonArray("path");
        m.n = pts.size() / 2; m.px = new double[m.n]; m.pz = new double[m.n];
        for (int i = 0; i < m.n; i++) { m.px[i] = pts.get(2 * i).getAsDouble(); m.pz[i] = pts.get(2 * i + 1).getAsDouble(); }
        finishPath(m);
        setSite(m, o.get("site").getAsInt());
        var pk = o.getAsJsonArray("peaks");
        m.peaks = new double[pk.size()][];
        for (int i = 0; i < pk.size(); i++) { var a = pk.get(i).getAsJsonArray(); m.peaks[i] = new double[a.size()]; for (int k = 0; k < a.size(); k++) m.peaks[i][k] = a.get(k).getAsDouble(); }
        if (m.peaks.length > 0 && m.nx * (m.peaks[0][0] - m.sx) + m.nz * (m.peaks[0][1] - m.sz) < 0) { m.nx = -m.nx; m.nz = -m.nz; }   // the lair's side
        return m;
    }

    static final int MAXW = 150;
    void buildGrid(Massif m) {
        m.gx0 = (int) Math.floor((m.minX - MAXW) / 32); m.gz0 = (int) Math.floor((m.minZ - MAXW) / 32);
        m.gw = (int) Math.floor((m.maxX + MAXW) / 32) - m.gx0 + 1; m.gh = (int) Math.floor((m.maxZ + MAXW) / 32) - m.gz0 + 1;
        List<List<Integer>> g = new ArrayList<>(m.gw * m.gh);
        for (int i = 0; i < m.gw * m.gh; i++) g.add(null);
        for (int i = 0; i < m.n - 1; i++) {
            int x0 = (int) Math.floor((Math.min(m.px[i], m.px[i + 1]) - MAXW) / 32) - m.gx0, x1 = (int) Math.floor((Math.max(m.px[i], m.px[i + 1]) + MAXW) / 32) - m.gx0;
            int z0 = (int) Math.floor((Math.min(m.pz[i], m.pz[i + 1]) - MAXW) / 32) - m.gz0, z1 = (int) Math.floor((Math.max(m.pz[i], m.pz[i + 1]) + MAXW) / 32) - m.gz0;
            for (int a = x0; a <= x1; a++) for (int b = z0; b <= z1; b++) {
                int k = b * m.gw + a;
                if (g.get(k) == null) g.set(k, new ArrayList<>());
                g.get(k).add(i);
            }
        }
        m.grid = new int[m.gw * m.gh][];
        for (int i = 0; i < g.size(); i++) if (g.get(i) != null) m.grid[i] = g.get(i).stream().mapToInt(Integer::intValue).toArray();
    }

    /** Distance to the river line, and where along it (index + fraction); null if far away. */
    static double[] near(Massif m, double x, double z) {
        if (m.grid == null) return null;
        int a = (int) Math.floor(x / 32) - m.gx0, b = (int) Math.floor(z / 32) - m.gz0;
        if (a < 0 || b < 0 || a >= m.gw || b >= m.gh) return null;
        int[] segs = m.grid[b * m.gw + a];
        if (segs == null) return null;
        double bd = 1e18, bt = 0, bs = 1; int bi = -1;
        for (int i : segs) {
            double vx = m.px[i + 1] - m.px[i], vz = m.pz[i + 1] - m.pz[i], wx = x - m.px[i], wz = z - m.pz[i];
            double t = Math.max(0, Math.min(1, (wx * vx + wz * vz) / (vx * vx + vz * vz)));
            double dx = wx - vx * t, dz = wz - vz * t, d = dx * dx + dz * dz;
            if (d < bd) { bd = d; bi = i; bt = t; bs = vx * wz - vz * wx >= 0 ? 1 : -1; }
        }
        return new double[]{Math.sqrt(bd), bi, bt, bs};
    }

    // ------------------------------------------------------------------ height
    static double sstep(double e0, double e1, double v) { double t = Math.max(0, Math.min(1, (v - e0) / (e1 - e0))); return t * t * (3 - 2 * t); }

    /** Extra height of the massif here (before the valley and sea masks). */
    double liftAt(Massif m, double x, double z) {
        if (m.grid == null) return 0;
        double dx = x - m.cx, dz = z - m.cz, d = Math.hypot(dx, dz);
        if (d > m.R * 1.35) return 0;
        double ang = Math.atan2(dz, dx);
        double rr = m.R * (1 + 0.16 * Math.sin(3 * ang + m.ph1) + 0.09 * Math.sin(5 * ang + m.ph2) + 0.05 * Math.sin(9 * ang + m.ph3));
        double s = d / rr;
        double lift = m.H * sstep(1.0, 0.36, s);
        for (double[] p : m.peaks) {
            double r = Math.hypot(x - p[0], z - p[1]);
            if (r >= p[2]) continue;
            double t = 1 - r / p[2], sh = t * t * (3 - 2 * t);
            double rug = 0.5 - Math.abs(noise3(x / 38.0, 7.3, z / 38.0)) - 0.35 * Math.abs(noise3(x / 13.0, 2.1, z / 13.0));
            lift += p[3] * Math.pow(sh, 1.5) + 0.2 * p[3] * sh * rug;
        }
        // the water at both ends is never lifted
        lift *= sstep(150, 700, Math.hypot(x - m.ex0, z - m.ez0)) * sstep(150, 700, Math.hypot(x - m.ex1, z - m.ez1));
        return lift;
    }

    /** How much of the lift reaches this spot (0 in river valleys and the sea, 1 elsewhere). */
    double liftMask(double x, double z) {
        RandomState st = rs;
        if (st == null) return 1;
        float c = st.sampleBlockValueUncached(contFn, (int) x, 0, (int) z), r = st.sampleBlockValueUncached(ridgesFn, (int) x, 0, (int) z);
        double pv = -3 * (Math.abs(Math.abs(r) - 2 / 3.0) - 1 / 3.0);
        return sstep(-0.22, -0.08, c) * sstep(-0.88, -0.6, pv);
    }

    float uplift(int x, int z, DensitySampler ridges, DensitySampler cont, SamplerContext ctx) {
        int ix = Math.floorDiv(x, cellSize()), iz = Math.floorDiv(z, cellSize());
        double lift = 0;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Massif m = cell(ix + a, iz + b);
            if (m != NONE) lift += liftAt(m, x, z);
        }
        if (lift <= 0) return 0;
        // keep the sea and the river valleys at their own height (they keep their water)
        float c = cont.sampleValue(ctx, x, 0, z), r = ridges.sampleValue(ctx, x, 0, z);
        double pv = -3 * (Math.abs(Math.abs(r) - 2 / 3.0) - 1 / 3.0);
        lift *= sstep(-0.22, -0.08, c) * sstep(-0.88, -0.6, pv);
        return (float) (lift * perBlock());
    }

    // ------------------------------------------------------------------ the gorge
    double noise3(double x, double y, double z) {
        int xi = (int) Math.floor(x), yi = (int) Math.floor(y), zi = (int) Math.floor(z);
        double fx = x - xi, fy = y - yi, fz = z - zi;
        fx = fx * fx * (3 - 2 * fx); fy = fy * fy * (3 - 2 * fy); fz = fz * fz * (3 - 2 * fz);
        double v = 0;
        for (int a = 0; a <= 1; a++) for (int b = 0; b <= 1; b++) for (int c = 0; c <= 1; c++) {
            double w = (a == 1 ? fx : 1 - fx) * (b == 1 ? fy : 1 - fy) * (c == 1 ? fz : 1 - fz);
            v += w * ((hash(seed ^ 0x51ED, xi + a, (long) (yi + b) * 73856093L ^ (zi + c)) >>> 40) / (double) (1L << 24) * 2 - 1);
        }
        return v;
    }

    /** Half-width of the gorge at height y, path point i: a river channel, then steep walls widening upwards. */
    double half(Massif m, int i, double y) { return m.wb[i] + Math.max(0, y - floor) * m.sl[i]; }

    /** Half-width on this side of the river (q from near()), for either style. */
    double halfAt(Massif m, double[] q, double x, double z, double y) {
        int i = (int) q[1];
        if (m.style < 2) return half(m, i, y);
        double h2 = profile2(m, i, q.length > 3 ? q[3] : 1, y);
        // around the quest site the first profile is kept, so the Wizard's ledge, cave and nest fit exactly as designed
        double w = sstep(45, 110, Math.hypot(x - m.sx, z - m.sz));
        return w >= 1 ? h2 : half(m, i, y) * (1 - w) + h2 * w;
    }
    /** Style 2: a narrow lower gorge with green pools (Torno), then terraces, the upper walls opening out on the terraced side. */
    double profile2(Massif m, int i, double side, double y) {
        double u = Math.max(0, y - floor);
        double bw = side > 0 ? m.bwA[i] : m.bwB[i];
        double open = (bw - 3) / 17.0;                                          // 0: the sheer side, 1: the terraced side
        double h = m.wb2[i] + 0.09 * u + 3.0 * (1 - Math.exp(-u / 5.0));
        h += bw * sstep(m.b1[i], m.b1[i] + 3, u) + (0.07 + 0.16 * open) * Math.max(0, u - m.b1[i]);
        h += 0.8 * bw * sstep(m.b2[i], m.b2[i] + 3, u) + (0.05 + 0.22 * open) * Math.max(0, u - m.b2[i]);
        if (h > 120) h = 120 + 25 * (1 - Math.exp(-(h - 120) / 25.0));         // stays inside the canyon's reach (MAXW)
        return h;
    }

    /** Columns near a gorge: {massif, nearest}. */
    Object[] gorgeNear(int x, int z) {
        int ix = Math.floorDiv(x, cellSize()), iz = Math.floorDiv(z, cellSize());
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Massif m = cell(ix + a, iz + b);
            if (m == NONE || x < m.minX - MAXW || x > m.maxX + MAXW || z < m.minZ - MAXW || z > m.maxZ + MAXW) continue;
            double[] q = near(m, x, z);
            if (q != null && q[0] < MAXW) return new Object[]{m, q};
        }
        return null;
    }

    float carve(Massif m, double[] q, int x, int y, int z) {
        if (y < floor) return 1000f;
        int i = (int) q[1];
        if (m.style >= 2) {
            double hw = halfAt(m, q, x, z, y);
            double calm = sstep(22, 48, Math.hypot(x - m.sx, z - m.sz));
            // layered limestone: thin beds that stick out or are eaten back, a few big bulges and overhangs
            double bed = Math.sin((y + 2.5 * noise3(x / 23.0, 0.5, z / 23.0)) * 0.9);
            hw += calm * (2.4 * noise3(x / 17.0, y / 13.0, z / 17.0) + 0.7 * noise3(x / 6.0, y / 5.0, z / 6.0) + 0.6 * bed);
            hw += 1.6 * Math.exp(-Math.max(0, y - sea) / 3.0);                 // undercut just above the water
            return (float) Math.max(-1, Math.min(1000, (q[0] - hw) * 0.3));
        }
        double hw = half(m, i, y);
        // rough walls: big bulges and small knobs, calm near the quest site (so the ledge and the cave fit)
        double calm = sstep(22, 48, Math.hypot(x - m.sx, z - m.sz));
        hw += calm * (3.2 * noise3(x / 15.0, y / 11.0, z / 15.0) + 1.1 * noise3(x / 5.0, y / 4.0, z / 5.0));
        // undercut just above the water: the river ate into the rock
        hw += 1.6 * Math.exp(-Math.max(0, y - sea) / 3.0);
        return (float) Math.max(-1, Math.min(1000, (q[0] - hw) * 0.3));
    }

    float carveTop(Massif m, double[] q) { return carveTop(m, q, m.px[(int) q[1]], m.pz[(int) q[1]]); }
    float carveTop(Massif m, double[] q, double x, double z) {
        int i = (int) q[1];
        if (m.style >= 2) {
            // the height where the canyon is just as wide as this column is far from the river (it only widens upwards)
            // measured 5 blocks closer to the river than the column is: the rough walls can open that far, and everything opened
            // must count as open air above the surface, never as a cave the aquifers could fill with water at their own level
            double d = q[0] - 5 * sstep(22, 48, Math.hypot(x - m.sx, z - m.sz));   // not around the quest site: its ledge needs its wall
            if (d <= halfAt(m, q, x, z, floor)) return floor;
            if (d >= halfAt(m, q, x, z, floor + 400)) return 10000f;
            double lo = floor, hi = floor + 400;
            for (int k = 0; k < 18; k++) { double mid = (lo + hi) / 2; if (halfAt(m, q, x, z, mid) < d) lo = mid; else hi = mid; }
            return (float) lo;
        }
        if (q[0] <= m.wb[i]) return floor;
        return (float) (floor + (q[0] - m.wb[i]) / m.sl[i]);
    }

    // ------------------------------------------------------------------ the density functions
    static final MapCodec<Uplift> UPLIFT_CODEC = MapCodec.unit(() -> { throw new UnsupportedOperationException("Verdon uplift is not data-driven"); });
    static final MapCodec<Carve> CARVE_CODEC = MapCodec.unit(() -> { throw new UnsupportedOperationException("Verdon carve is not data-driven"); });
    static final MapCodec<CarveTop> TOP_CODEC = MapCodec.unit(() -> { throw new UnsupportedOperationException("Verdon carve is not data-driven"); });

    record Uplift(Verdon v, DensityFunction ridges, DensityFunction continents) implements DensityFunction {
        @Override public DensitySampler compileSampler(CompileContext c) {
            DensitySampler r = ridges.compileSampler(c), k = continents.compileSampler(c);
            return new DensitySampler() {
                @Override public float sampleValue(SamplerContext ctx, int x, int y, int z) { return v.uplift(x, z, r, k, ctx); }
                @Override public void sampleVolume(SamplerContext ctx, DensityBuffer buf, DensityVolume vol) {
                    for (int a = 0; a < vol.sizeX(); a++) for (int b = 0; b < vol.sizeZ(); b++) {
                        float u = v.uplift(vol.blockX(a), vol.blockZ(b), r, k, ctx);
                        for (int y = 0; y < vol.sizeY(); y++) buf.set(vol.indexUnchecked(a, y, b), u);
                    }
                }
            };
        }
        @Override public DensityFunction rewriteChildren(DfRewriteRule rule) {
            DensityFunction r = rule.rewrite(ridges), k = rule.rewrite(continents);
            return r == ridges && k == continents ? this : new Uplift(v, r, k);
        }
        @Override public Interval range() { return Interval.of(0f, 4f); }
        @Override public int domainAxes() { return AXIS_X | AXIS_Z; }
        @Override public MapCodec<? extends DensityFunction> codec() { return UPLIFT_CODEC; }
    }

    record Carve(Verdon v) implements DensityFunction {
        @Override public DensitySampler compileSampler(CompileContext c) {
            return new DensitySampler() {
                @Override public float sampleValue(SamplerContext ctx, int x, int y, int z) {
                    Object[] g = v.gorgeNear(x, z);
                    return g == null ? 1000f : v.carve((Massif) g[0], (double[]) g[1], x, y, z);
                }
                @Override public void sampleVolume(SamplerContext ctx, DensityBuffer buf, DensityVolume vol) {
                    for (int a = 0; a < vol.sizeX(); a++) for (int b = 0; b < vol.sizeZ(); b++) {
                        int x = vol.blockX(a), z = vol.blockZ(b);
                        Object[] g = v.gorgeNear(x, z);
                        for (int y = 0; y < vol.sizeY(); y++)
                            buf.set(vol.indexUnchecked(a, y, b), g == null ? 1000f : v.carve((Massif) g[0], (double[]) g[1], x, vol.blockY(y), z));
                    }
                }
            };
        }
        @Override public DensityFunction rewriteChildren(DfRewriteRule rule) { return this; }
        @Override public Interval range() { return Interval.of(-1f, 1000f); }
        @Override public int domainAxes() { return ALL_AXES; }
        @Override public MapCodec<? extends DensityFunction> codec() { return CARVE_CODEC; }
    }

    record CarveTop(Verdon v) implements DensityFunction {
        @Override public DensitySampler compileSampler(CompileContext c) {
            return new DensitySampler() {
                @Override public float sampleValue(SamplerContext ctx, int x, int y, int z) {
                    Object[] g = v.gorgeNear(x, z);
                    return g == null ? 10000f : v.carveTop((Massif) g[0], (double[]) g[1], x, z);
                }
                @Override public void sampleVolume(SamplerContext ctx, DensityBuffer buf, DensityVolume vol) {
                    for (int a = 0; a < vol.sizeX(); a++) for (int b = 0; b < vol.sizeZ(); b++) {
                        float t = sampleValue(ctx, vol.blockX(a), 0, vol.blockZ(b));
                        for (int y = 0; y < vol.sizeY(); y++) buf.set(vol.indexUnchecked(a, y, b), t);
                    }
                }
            };
        }
        @Override public DensityFunction rewriteChildren(DfRewriteRule rule) { return this; }
        @Override public Interval range() { return Interval.of(-64f, 10000f); }
        @Override public int domainAxes() { return AXIS_X | AXIS_Z; }
        @Override public MapCodec<? extends DensityFunction> codec() { return TOP_CODEC; }
    }

    /** How far up a peak this column is (0 = not on a peak, 1 = the top): rock above ~0.3, snow above ~0.55. */
    double peakFactor(int x, int z) {
        int ix = Math.floorDiv(x, cellSize()), iz = Math.floorDiv(z, cellSize());
        double f = 0;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Massif m = cell(ix + a, iz + b);
            if (m == NONE) continue;
            for (double[] p : m.peaks) {
                double r = Math.hypot(x - p[0], z - p[1]);
                if (r >= p[2]) continue;
                double t = 1 - r / p[2], sh = t * t * (3 - 2 * t);
                f = Math.max(f, Math.pow(sh, 1.5) * Math.min(1, p[3] / (legacy() ? 60.0 : 30.0)));   // a peak squeezed under the build limit is still a snowy top
            }
        }
        return f;
    }
    /** The real terrain height here (the lifted, carved terrain, before caves are told apart from the surface). */
    int surfaceAt(int x, int z) {
        RandomState s = rs;
        if (s == null || finalLifted == null) return sea;
        int y = 318;
        while (y > -60 && s.sampleBlockValueUncached(finalLifted, x, y, z) <= 0) y -= 4;
        while (y < 318 && s.sampleBlockValueUncached(finalLifted, x, y + 1, z) > 0) y++;
        return y;
    }

    String probe(int x, int z) {
        Object[] g = gorgeNear(x, z);
        RandomState st = rs;
        StringBuilder b = new StringBuilder();
        b.append("natural ").append((int) natural(x, z)).append(", real surface ").append(surfaceAt(x, z));
        if (g != null) { double[] q = (double[]) g[1]; b.append(String.format(Locale.ROOT, ", gorge d=%.1f carve@70=%.2f top=%.1f", q[0], carve((Massif) g[0], q, x, 70, z), carveTop((Massif) g[0], q))); }
        else b.append(", no gorge here");
        if (st != null && finalLifted != null) b.append(String.format(Locale.ROOT, ", final@70=%.3f final@120=%.3f", st.sampleBlockValueUncached(finalLifted, x, 70, z), st.sampleBlockValueUncached(finalLifted, x, 120, z)));
        return b.toString();
    }

    /** Massifs whose quest site lies in the given block square (for the structure). */
    List<Massif> sitesIn(int x0, int z0, int x1, int z1) {
        List<Massif> out = new ArrayList<>();
        for (int ix = Math.floorDiv(x0, cellSize()) - 1; ix <= Math.floorDiv(x1, cellSize()) + 1; ix++)
            for (int iz = Math.floorDiv(z0, cellSize()) - 1; iz <= Math.floorDiv(z1, cellSize()) + 1; iz++) {
                Massif m = cell(ix, iz);
                if (m == NONE || m.peaks.length == 0) continue;
                double mx = (m.sx + m.peaks[0][0]) / 2, mz = (m.sz + m.peaks[0][1]) / 2;
                if (mx >= x0 && mx <= x1 && mz >= z0 && mz <= z1) out.add(m);
            }
        return out;
    }
    Massif massifNear(double x, double z, double r) {
        for (int ix = Math.floorDiv((int) x, cellSize()) - 1; ix <= Math.floorDiv((int) x, cellSize()) + 1; ix++)
            for (int iz = Math.floorDiv((int) z, cellSize()) - 1; iz <= Math.floorDiv((int) z, cellSize()) + 1; iz++) {
                Massif m = cell(ix, iz);
                if (m != NONE && Math.hypot(m.sx - x, m.sz - z) < r) return m;
            }
        return null;
    }
}
