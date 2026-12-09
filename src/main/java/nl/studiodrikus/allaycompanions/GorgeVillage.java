package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * A gorge village (canyons of the new style only, and only when gorgeVillages is on): wooden cliff houses on natural rock
 * balconies in both walls, joined by sagging rope bridges that hang across the water, each house with a bed, a job block
 * and a villager. The wood follows the land around the canyon.
 * The whole village is worked out once from the canyon's own plan (not from the blocks that happen to be there), so every
 * chunk builds exactly its own part of the same village and it always comes out whole: the huts carve their own room, a rock
 * pier ties each hut to the wall behind it, and the bridges clear their own way.
 */
record GorgeVillage() implements Feature {
    static final MapCodec<GorgeVillage> CODEC = MapCodec.unit(new GorgeVillage());
    @Override public MapCodec<? extends Feature> codec() { return CODEC; }

    static volatile boolean ENABLED = true;
    static final int R = 5;                                       // hut radius

    /** The planned blocks of one village, by chunk. */
    static final class Plan { BlockPos first, mid; double tx, tz; String wood; final List<BlockPos> villagers = new ArrayList<>(); final Map<Long, List<long[]>> byChunk = new HashMap<>(); int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minZ = Integer.MAX_VALUE, maxZ = Integer.MIN_VALUE; }
    static final Map<String, Plan> PLANS = new ConcurrentHashMap<>();
    static final List<BlockState> PALETTE = Collections.synchronizedList(new ArrayList<>());
    static final Map<BlockState, Integer> PAL_IDX = new ConcurrentHashMap<>();
    static int idx(BlockState s) { return PAL_IDX.computeIfAbsent(s, k -> { synchronized (PALETTE) { PALETTE.add(k); return PALETTE.size() - 1; } }); }

    static final int AIR_IF_SOLID = -1;   // marker handled via palette (air)

    static final class Builder {
        final Plan p = new Plan();
        final Map<Long, Integer> blocks = new LinkedHashMap<>();   // later writes win
        final Set<Long> keep = new HashSet<>();                      // hut and bridge blocks: never overwritten by clearing
        final Set<Long> fillOnly = new HashSet<>();                  // the pier: only fills open space, never replaces rock
        String wood = "spruce";                                       // the village's wood, after the biome it stands in
        boolean raisedBoxes;                                           // flower boxes on a fence post (villages with terraces: no step-up onto them)
        final Map<Long, Integer> walk = new HashMap<>();              // bridge walkway column -> highest deck block (kept open at the end)
        final List<BlockPos> villagers = new ArrayList<>();             // one villager per house, spawned with its chunk
        static long key(int x, int y, int z) { return BlockPos.asLong(x, y, z); }
        void set(int x, int y, int z, BlockState s, boolean solidPart) {
            long k = key(x, y, z);
            if (!solidPart && keep.contains(k)) return;
            fillOnly.remove(k);
            blocks.put(k, idx(s));
            if (solidPart) keep.add(k);
        }
        /** Fills open space only: never replaces rock (stops support legs on the ground). */
        void fill(int x, int y, int z, BlockState st) {
            long k = key(x, y, z);
            if (blocks.containsKey(k)) return;
            blocks.put(k, idx(st)); fillOnly.add(k);
        }
        void air(int x, int y, int z) { set(x, y, z, Blocks.AIR.defaultBlockState(), false); }
        /** Air that wins over everything built before it (a walkway must stay open, whatever got built in it). */
        void open(int x, int y, int z) { set(x, y, z, Blocks.AIR.defaultBlockState(), true); }
        /** fences and panes as a player would see them placed: joined to their neighbours (worldgen sets no shapes itself) */
        void joinUp() {
            var cross = net.minecraft.world.level.block.CrossCollisionBlock.PROPERTY_BY_DIRECTION;
            for (var e : new ArrayList<>(blocks.entrySet())) {
                BlockState st = PALETTE.get(e.getValue());
                boolean fence = st.getBlock() instanceof net.minecraft.world.level.block.FenceBlock;
                boolean pane = st.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock;
                if (!fence && !pane) continue;
                BlockPos at = BlockPos.of(e.getKey());
                BlockState out = st;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    Integer n = blocks.get(BlockPos.asLong(at.getX() + d.getStepX(), at.getY(), at.getZ() + d.getStepZ()));
                    boolean join = false;
                    if (n != null) {
                        BlockState ns = PALETTE.get(n);
                        if (fence) join = ns.getBlock() instanceof net.minecraft.world.level.block.FenceBlock && ns.is(net.minecraft.tags.BlockTags.WOODEN_FENCES) == st.is(net.minecraft.tags.BlockTags.WOODEN_FENCES)
                                || ns.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock || ns.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) && !(ns.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock);
                        else join = ns.getBlock() instanceof net.minecraft.world.level.block.IronBarsBlock || ns.isCollisionShapeFullBlock(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO) && !(ns.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock);
                    } else if (pane) join = st.getValue(cross.get(d));                   // a pane keeps what it was told (it sits in a wall)
                    out = out.setValue(cross.get(d), join);
                }
                if (out != st) blocks.put(e.getKey(), idx(out));
            }
        }
        Plan done() {
            joinUp();
            for (var e : blocks.entrySet()) {
                BlockPos b = BlockPos.of(e.getKey());
                long ck = (((long) (b.getX() >> 4)) << 32) ^ ((b.getZ() >> 4) & 0xffffffffL);
                p.byChunk.computeIfAbsent(ck, k -> new ArrayList<>()).add(new long[]{e.getKey(), e.getValue(), fillOnly.contains(e.getKey()) ? 1 : 0});
                p.minX = Math.min(p.minX, b.getX()); p.maxX = Math.max(p.maxX, b.getX()); p.minZ = Math.min(p.minZ, b.getZ()); p.maxZ = Math.max(p.maxZ, b.getZ());
            }
            p.villagers.addAll(villagers);
            return p;
        }
    }

    /** Where this canyon's village goes (path index), or -1: away from the quest site and the ends, where the gorge is wide enough. */
    static String why = "";
    // ------------------------------------------------------------------ wood that suits the biome
    static Block blk(String id) { return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(id)); }
    static Block log(String w) { return blk(w + "_log"); }
    static Block stripped(String w) { return blk("stripped_" + w + "_log"); }
    static Block planks(String w) { return blk(w + "_planks"); }
    static Block stairs(String w) { return blk(w + "_stairs"); }
    static Block slab(String w) { return blk(w + "_slab"); }
    static Block fence(String w) { return blk(w + "_fence"); }
    static Block trapdoor(String w) { return blk(w + "_trapdoor"); }

    /** The wood of a village, from the biome at its middle (vanilla and modded biomes, by name). Spruce where nothing fits. */
    static String woodFor(Verdon v, Verdon.Massif m, net.minecraft.world.level.LevelReader bs, double x, double z) {
        if (!m.gen13) return woodFor(v, bs, x, z);                    // canyons planned before 1.3: exactly as before
        if (bs == null) return "spruce";
        // since 1.3: the land's wood where its biomes name one; where they don't, each village takes a wood that suits
        // its canyon, so villages differ from canyon to canyon
        long h = Verdon.hash(v.seed, (long) Math.floor(m.cx), (long) Math.floor(m.cz));
        double k = Verdon.rnd(h, 130);
        String fallback = switch (m.rock) {
            case Verdon.RED_ROCK, Verdon.SANDSTONE -> k < 0.55 ? "acacia" : k < 0.8 ? "jungle" : "oak";
            case Verdon.GRANITE -> k < 0.55 ? "spruce" : k < 0.85 ? "dark_oak" : "birch";
            default -> k < 0.35 ? "oak" : k < 0.55 ? "birch" : k < 0.75 ? "spruce" : k < 0.92 ? "dark_oak" : "cherry";
        };
        Map<String, Integer> votes = new HashMap<>();
        for (int ring = 90; ring <= 210; ring += 60) for (int j = 0; j < 12; j++) {
            double a = j * Math.PI / 6;
            String n;
            try {
                n = bs.getUncachedNoiseBiome(net.minecraft.core.QuartPos.fromBlock((int) (x + Math.cos(a) * ring)), net.minecraft.core.QuartPos.fromBlock(v.sea + 60),
                        net.minecraft.core.QuartPos.fromBlock((int) (z + Math.sin(a) * ring))).getRegisteredName();
            } catch (Exception e) { continue; }
            if (n.contains("verdon") || n.contains("river") || n.contains("ocean") || n.contains("beach")) continue;
            String w = woodNamed(n);
            if (w != null) votes.merge(w, 1, Integer::sum);
        }
        // a wood the land names clearly (a third of the points or more) wins; otherwise the canyon's own
        return votes.entrySet().stream().filter(e -> e.getValue() >= 12).max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(fallback);
    }
    /** The wood a biome's name stands for, or null when it names none (1.3 and later). */
    static String woodNamed(String n) {
        if (n.contains("cherry") || n.contains("sakura") || n.contains("blossom")) return "cherry";
        if (n.contains("mangrove") || n.contains("swamp") || n.contains("bayou")) return "mangrove";
        if (n.contains("jungle") || n.contains("tropical") || n.contains("rainforest")) return "jungle";
        if (n.contains("savanna") || n.contains("acacia") || n.contains("badlands") || n.contains("arid") || n.contains("mesa") || n.contains("desert") || n.contains("oasis")) return "acacia";
        if (n.contains("dark_forest") || n.contains("pale")) return "dark_oak";
        if (n.contains("birch")) return "birch";
        if (n.contains("taiga") || n.contains("snow") || n.contains("spruce") || n.contains("frozen") || n.contains("glacial") || n.contains("ice")) return "spruce";
        return null;
    }

    static String woodFor(Verdon v, net.minecraft.world.level.LevelReader bs, double x, double z) {
        if (bs == null) return "spruce";
        // the canyon has a biome of its own: look at the land around it (rings of points), and take the most common wood there
        Map<String, Integer> votes = new HashMap<>();
        for (int ring = 90; ring <= 210; ring += 60) for (int k = 0; k < 12; k++) {
            double a = k * Math.PI / 6;
            String n;
            try {
                n = bs.getUncachedNoiseBiome(net.minecraft.core.QuartPos.fromBlock((int) (x + Math.cos(a) * ring)), net.minecraft.core.QuartPos.fromBlock(v.sea + 60),
                        net.minecraft.core.QuartPos.fromBlock((int) (z + Math.sin(a) * ring))).getRegisteredName();
            } catch (Exception e) { continue; }
            if (n.contains("verdon") || n.contains("river") || n.contains("ocean") || n.contains("beach")) continue;
            votes.merge(woodOf(n), 1, Integer::sum);
        }
        return votes.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("spruce");
    }

    static String woodOf(String n) {
        if (n.contains("cherry") || n.contains("sakura") || n.contains("blossom")) return "cherry";
        if (n.contains("mangrove") || n.contains("swamp") || n.contains("bayou")) return "mangrove";
        if (n.contains("jungle") || n.contains("tropical")) return "jungle";
        if (n.contains("savanna") || n.contains("acacia") || n.contains("badlands") || n.contains("arid")) return "acacia";
        if (n.contains("dark_forest") || n.contains("pale")) return "dark_oak";
        if (n.contains("birch")) return "birch";
        if (n.contains("taiga") || n.contains("snow") || n.contains("grove") || n.contains("spruce") || n.contains("alpine") || n.contains("frozen")) return "spruce";
        if (n.contains("forest") || n.contains("plains") || n.contains("meadow") || n.contains("orchard")) return "oak";
        return "spruce";
    }

    /** House palettes per wood: {frame log, wall planks, roof stairs, roof slab, fence}. A darker roof keeps every house readable. */
    static Block[][] housePalettes(String w) {
        String roofA = w.equals("dark_oak") ? "spruce" : "dark_oak", roofB = w.equals("spruce") ? "dark_oak" : "spruce";
        return new Block[][]{
                {log(w), planks(w), stairs(roofA), slab(roofA), fence(w)},
                {stripped(w), planks(w), stairs(roofB), slab(roofB), fence(w)},
                {log(w), planks(w.equals("birch") ? "oak" : w), stairs(roofA), slab(roofA), fence(w)},
                {log(w.equals("dark_oak") ? "spruce" : "dark_oak"), planks(w), stairs(roofB), slab(roofB), fence(w)}};
    }

    static int spot(Verdon v, Verdon.Massif m) {
        if (m.style < 2 || m.n < 80) return -1;
        long h = Verdon.hash(v.seed ^ 0x7111A6E, (long) (m.cx * 7), (long) m.cz);
        if (Verdon.rnd(h, 0) > 0.9) { why = "dice"; return -1; }                      // nine in ten canyons have one
        double len = Math.hypot(m.ex1 - m.ex0, m.ez1 - m.ez0);
        double endGap = Math.min(400, len * 0.18);                     // keep away from the canyon's ends (shorter canyons: less)
        // try every stretch of the canyon, starting at a seeded point, first with the ideal width, then a little more lenient
        int start = (int) (Verdon.rnd(h, 10) * m.n);
        int nSite = 0, nEnd = 0, nWall = 0, nWidth = 0;
        for (double[] wr : new double[][]{{30, 70, 45, 48}, {26, 78, 30, 36}, {24, 84, 24, 26}}) {
            for (int o = 0; o < m.n; o++) {
                int i = 20 + Math.floorMod(start + o, Math.max(1, m.n - 40));
                if (Math.abs(i - m.site) < wr[2]) { nSite++; continue; }
                if (Math.hypot(m.px[i] - m.ex0, m.pz[i] - m.ez0) < endGap || Math.hypot(m.px[i] - m.ex1, m.pz[i] - m.ez1) < endGap) { nEnd++; continue; }
                boolean ok = true;
                for (int k = -6; k <= 5 && ok; k++) {
                    int j = Math.max(1, Math.min(m.n - 2, i + k));
                    for (int lvl : new int[]{12, 22, 32}) {
                        double w = v.profile2(m, j, 1, v.sea + lvl) + v.profile2(m, j, -1, v.sea + lvl);
                        if (w < wr[0] || w > wr[1]) { ok = false; break; }
                    }
                }
                if (!ok) { nWidth++; continue; }
                if (!tallWalls(v, m, i, (int) wr[3])) { nWall++; continue; }     // only where the canyon is deep: houses need a cliff behind them
                return i;
            }
        }
        why = "n=" + m.n + " site=" + nSite + " end=" + nEnd + " wall=" + nWall + " width=" + nWidth;
        return -1;
    }

    /** Both rims stand at least ~55 blocks above the water around this stretch, so every house level has a real wall. */
    static boolean tallWalls(Verdon v, Verdon.Massif m, int i, int minAbove) {
        for (int k = -6; k <= 6; k += 3) {
            int j = Math.max(1, Math.min(m.n - 2, i + k));
            double tx = m.px[j + 1] - m.px[j - 1], tz = m.pz[j + 1] - m.pz[j - 1], tl = Math.hypot(tx, tz);
            double nx = -tz / tl, nz = tx / tl;
            for (int side : new int[]{-1, 1}) {
                double r = v.profile2(m, j, side, v.sea + 40) + 25;
                { double qx = m.px[j] + nx * side * r, qz = m.pz[j] + nz * side * r; if (v.natural(qx, qz, v.sea + 20) + v.liftAt(m, qx, qz) < v.sea + minAbove) return false; }
            }
        }
        return true;
    }

    static final Map<String, Integer> SPOTS = new ConcurrentHashMap<>();
    static final Map<String, String> WHY = new ConcurrentHashMap<>();

    static Plan plan(Verdon v, Verdon.Massif m, net.minecraft.world.level.LevelReader bs) {
        String key = v.seed + ":" + (int) m.cx + ":" + (int) m.cz + ":" + m.style;
        Integer cached = SPOTS.get(key);                                // decided once per canyon (computed outside any map lock)
        if (cached == null) { int r = spot(v, m); if (r < 0) WHY.put(key, why); SPOTS.putIfAbsent(key, r); cached = SPOTS.get(key); }
        int i = cached;
        if (i < 0) why = WHY.getOrDefault(key, why);
        if (i < 0) return null;
        String pk = v.seed + ":" + (int) m.cx + ":" + (int) m.cz;
        Plan pl = PLANS.get(pk);
        if (pl == null) { PLANS.putIfAbsent(pk, build(v, m, i, woodFor(v, m, bs, m.px[i], m.pz[i]))); pl = PLANS.get(pk); }   // deterministic, so a duplicate build is harmless
        return pl;
    }

    static Plan build(Verdon v, Verdon.Massif m, int i, String wood) {
        Builder b = new Builder();
        b.wood = wood;
        double tx = m.px[i + 1] - m.px[i - 1], tz = m.pz[i + 1] - m.pz[i - 1], tl = Math.hypot(tx, tz);
        tx /= tl; tz /= tl;
        double nx = -tz, nz = tx;                                    // side +1 (near(): cross(v, w) > 0)
        long h = Verdon.hash(v.seed ^ 0xB0B, i, (long) m.cx);
        // cliff houses in a zig-zag up the canyon: sides alternate, each a few blocks higher than the last; rope bridges join their
        // balconies across the water. Houses stand square to the compass (the closest one to the canyon's own direction).
        double[] along = {-36, -20, -4, 12, 28};
        int[] lvl = {v.sea + 12, v.sea + 15, v.sea + 18, v.sea + 21, v.sea + 24};   // a gentle climb: every bridge walkable without jumping
        int firstSide = Verdon.rnd(h, 1) < 0.5 ? 1 : -1;
        int[][] bal = new int[along.length][];
        int[][] house = new int[along.length][];
        String[] terr = Terraces.choose(h, along.length);   // some houses become terrace buildings (config terraceBuildings)
        b.raisedBoxes = terr != null;
        for (int k = 0; k < along.length; k++) {
            int side = (k % 2 == 0) ? firstSide : -firstSide;
            double cx0 = m.px[i] + tx * along[k], cz0 = m.pz[i] + tz * along[k];
            double[] q = Verdon.near(m, cx0, cz0);
            int j = q == null ? i : (int) q[1];
            double wall = v.profile2(m, j, side, lvl[k]);
            // toward the wall, snapped to the compass
            double wx = nx * side, wz = nz * side;
            int sx = Math.abs(wx) >= Math.abs(wz) ? (int) Math.signum(wx) : 0, sz = sx == 0 ? (int) Math.signum(wz) : 0;
            int ax = (int) Math.round(cx0 + wx * wall), az = (int) Math.round(cz0 + wz * wall);   // a point on the wall face
            house[k] = new int[]{ax, lvl[k] - 2, az, sx, sz};
            int[] tb = terr != null && terr[k] != null ? Terraces.terrace(b, v, ax, lvl[k] - 2, az, sx, sz, h ^ k, terr[k]) : null;
            bal[k] = tb != null ? tb : cliffHouse(b, v, ax, lvl[k] - 2, az, sx, sz, h ^ k);
        }
        // bridges from veranda to veranda: each takes the pair of free spots on the two decks that lie closest together,
        // so two bridges never come in at the same place
        boolean[][] used = new boolean[along.length][4];
        for (int k = 0; k + 1 < along.length; k++) {
            int bi = 0, bj = 0; double bd = 1e18;
            // with terrace buildings the decks lie in other places: a pair that close would make the bridge too steep to walk
            double minLen = b.raisedBoxes ? Math.abs(bal[k][1] - bal[k + 1][1]) / 0.28 : 0;
            for (int pass = 0; pass < 2 && bd == 1e18; pass++)
                for (int si = 0; si < 4; si++) for (int sj = 0; sj < 4; sj++) {
                    if (used[k][si] || used[k + 1][sj]) continue;
                    double d = Math.hypot(bal[k][3 + 2 * si] - bal[k + 1][3 + 2 * sj], bal[k][4 + 2 * si] - bal[k + 1][4 + 2 * sj]);
                    if (pass == 0 && d < minLen) continue;
                    if (d < bd) { bd = d; bi = si; bj = sj; }
                }
            used[k][bi] = true; used[k + 1][bj] = true;
            bridge(b, v, bal[k][3 + 2 * bi], bal[k][1], bal[k][4 + 2 * bi], bal[k + 1][3 + 2 * bj], bal[k + 1][1], bal[k + 1][4 + 2 * bj]);
        }
        // every walkway open at the end, after all bridges: no rail of one bridge ends up across another
        for (var e : b.walk.entrySet()) {
            BlockPos q = BlockPos.of(e.getKey());
            for (int up = 1; up <= 3; up++) b.open(q.getX(), e.getValue() + up, q.getZ());
        }
        // no dock: nothing below the houses reaches down to the water
        int[][] hut = {{bal[0][0], bal[0][1] + 2, bal[0][2]}};
        AllayCompanions.LOG.info("Allay Companions: gorge village planned at {} {} {}", hut[0][0], hut[0][1], hut[0][2]);
        Plan p = b.done(); p.first = new BlockPos(hut[0][0], hut[0][1], hut[0][2]);
        p.mid = new BlockPos((int) m.px[i], v.sea, (int) m.pz[i]); p.tx = tx; p.tz = tz; p.wood = b.wood;
        return p;
    }

    static BlockState st(Block b, Direction f, boolean top) {
        return b.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, f)
                .setValue(net.minecraft.world.level.block.StairBlock.HALF, top ? net.minecraft.world.level.block.state.properties.Half.TOP : net.minecraft.world.level.block.state.properties.Half.BOTTOM);
    }
    /** a glass pane joined to the wall on both sides (worldgen sets no neighbour shapes, so it is told here) */
    static BlockState pane(Direction along) {
        var bp = net.minecraft.world.level.block.CrossCollisionBlock.PROPERTY_BY_DIRECTION;
        return Blocks.GLASS_PANE.defaultBlockState().setValue(bp.get(along), true).setValue(bp.get(along.getOpposite()), true);
    }
    static Direction dir(int dx, int dz) { return dx > 0 ? Direction.EAST : dx < 0 ? Direction.WEST : dz > 0 ? Direction.SOUTH : Direction.NORTH; }

    /**
     * A cosy cliff house built into the canyon wall (as in fWhip's villager cliff houses): a timber frame of logs with plank
     * walls, glowing windows with flower boxes, a steep gabled roof with leaves growing over its eaves, a balcony with a
     * lantern on each corner, vines hanging below and log brackets into the rock. (ax, y0, az): a point of the wall face at
     * floor level; (sx, sz): toward the wall. Returns the middle of the balcony's outer edge (where a bridge ties on).
     */
    static int[] cliffHouse(Builder b, Verdon v, int ax, int y0, int az, int sx, int sz, long seed) {
        int ux = -sz, uz = sx;                                           // along the wall
        Block[][] woods = housePalettes(b.wood);
        Block[] w = woods[(int) Math.floorMod(seed, woods.length)];
        BlockState log = w[0].defaultBlockState().setValue(RotatedPillarBlock.AXIS, Direction.Axis.Y);
        BlockState plank = w[1].defaultBlockState();
        Direction toWall = dir(sx, sz), toRiver = toWall.getOpposite(), alongP = dir(ux, uz), alongN = alongP.getOpposite();
        int H = 4;                                                       // wall height above the floor
        // local (a: along -3..3, c: toward the wall -4..3 with c=-4 the front wall) -> world
        java.util.function.BiFunction<Integer, Integer, int[]> at = (a, c) -> new int[]{ax + ux * a + sx * c, az + uz * a + sz * c};
        int n = 0;
        for (int a = -3; a <= 3; a++) for (int c = -4; c <= 3; c++) {
            int[] p = at.apply(a, c);
            boolean edgeA = Math.abs(a) == 3, front = c == -4, back = c == 3;
            // floor and foundation
            b.set(p[0], y0, p[1], plank, true);
            b.set(p[0], y0 - 1, p[1], w[0].defaultBlockState().setValue(RotatedPillarBlock.AXIS, Math.abs(ux) > 0 ? Direction.Axis.X : Direction.Axis.Z), true);
            for (int y = y0 + 1; y <= y0 + H; y++) {
                BlockState s;
                if (edgeA || front || back) {
                    boolean post = (edgeA && (front || back)) || (front && a == 0 && false);
                    if (post || y == y0 + H) s = post ? log : w[0].defaultBlockState().setValue(RotatedPillarBlock.AXIS, edgeA ? (Math.abs(sx) > 0 ? Direction.Axis.X : Direction.Axis.Z) : (Math.abs(ux) > 0 ? Direction.Axis.X : Direction.Axis.Z));
                    else if (front && a == 0 && y <= y0 + 2)                                          // a real door: shuts the night out
                        s = blk(b.wood + "_door").defaultBlockState().setValue(net.minecraft.world.level.block.DoorBlock.FACING, toRiver)
                                .setValue(net.minecraft.world.level.block.DoorBlock.HALF, y == y0 + 1 ? net.minecraft.world.level.block.state.properties.DoubleBlockHalf.LOWER : net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER);
                    else if (front && Math.abs(a) == 2 && (y == y0 + 2 || y == y0 + 3)) s = pane(alongP);
                    else if (edgeA && c == -1 && (y == y0 + 2 || y == y0 + 3)) s = pane(toWall);
                    else s = plank;
                } else s = Blocks.AIR.defaultBlockState();
                b.set(p[0], y, p[1], s, true);
            }
        }
        // a home for a villager: a bed against the back wall, a job block in the other corner, and the villager itself
        {
            int[] foot = at.apply(-2, 1), head = at.apply(-2, 2);
            Block bed = blk(new String[]{"red_bed", "white_bed", "brown_bed", "green_bed", "light_blue_bed", "yellow_bed"}[(int) Math.floorMod(seed >> 3, 6L)]);
            b.set(foot[0], y0 + 1, foot[1], bed.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING, toWall)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.FOOT), true);
            b.set(head[0], y0 + 1, head[1], bed.defaultBlockState().setValue(net.minecraft.world.level.block.BedBlock.FACING, toWall)
                    .setValue(net.minecraft.world.level.block.BedBlock.PART, net.minecraft.world.level.block.state.properties.BedPart.HEAD), true);
            String[] jobs = {"composter", "barrel", "lectern", "cartography_table", "fletching_table", "smoker", "loom", "brewing_stand"};
            int[] job = at.apply(2, 2);
            b.set(job[0], y0 + 1, job[1], blk(jobs[(int) Math.floorMod(seed >> 7, (long) jobs.length)]).defaultBlockState(), true);
            int[] mid = at.apply(0, 0);
            b.villagers.add(new BlockPos(mid[0], y0 + 1, mid[1]));
        }
        // a door frame lantern and window boxes under the front windows
        for (int a : new int[]{-2, 2}) {
            int[] p = at.apply(a, -5);
            b.set(p[0], y0 + 1, p[1], trapdoor(b.wood).defaultBlockState()
                    .setValue(net.minecraft.world.level.block.TrapDoorBlock.FACING, toWall)
                    .setValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN, true), true);
        }
        int[] lamp = at.apply(0, 0);
        b.set(lamp[0], y0 + H, lamp[1], Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), true);
        // a barrel and a crafting table by the front wall, clear of the bed, the job block and the way to the door
        int[] bar = at.apply(-2, -3);
        b.set(bar[0], y0 + 1, bar[1], Blocks.BARREL.defaultBlockState(), true);
        int[] tab = at.apply(2, -3);
        b.set(tab[0], y0 + 1, tab[1], Blocks.CRAFTING_TABLE.defaultBlockState(), true);
        // the roof: a gable with its ridge running into the wall, eaves overhanging one block, leaves growing over them
        for (int k = 0; k <= 4; k++) {
            int y = y0 + H + 1 + k;
            for (int c = -5; c <= 4; c++) {
                for (int sgn : new int[]{-1, 1}) {
                    int a = sgn * (4 - k);
                    int[] p = at.apply(a, c);
                    if (k < 4) {
                        b.set(p[0], y, p[1], st(w[2], sgn > 0 ? alongN : alongP, false), true);
                        if (k > 0) { int[] in = at.apply(a - sgn, c); if (c > -5 && c < 4) b.set(in[0], y, in[1], st(w[2], sgn > 0 ? alongP : alongN, true), true); }
                        if (k == 0 && Verdon.rnd(seed, 50 + n++) < 0.5)                    // leaves over the eaves
                            b.set(p[0] + ux * sgn, y, p[1] + uz * sgn, VerdonGorge.leaves(Verdon.rnd(seed, 70 + n++) < 0.5 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES), true);
                    }
                }
                if (k == 4) { int[] p = at.apply(0, c); b.set(p[0], y - 1, p[1], w[3].defaultBlockState(), true); }
                // the gable ends: planks, with a little round window in the front one
                if ((c == -4 || c == 3) && k < 4) for (int a = -(3 - k); a <= 3 - k; a++) {
                    int[] p = at.apply(a, c);
                    b.set(p[0], y, p[1], (c == -4 && a == 0 && k == 1) ? Blocks.GLASS_PANE.defaultBlockState() : plank, true);
                }
                if (c > -4 && c < 3 && k < 4) for (int a = -(3 - k); a <= 3 - k; a++) { int[] p = at.apply(a, c); b.set(p[0], y, p[1], Blocks.AIR.defaultBlockState(), true); }
            }
        }
        // the veranda: a wide wooden deck in front of the house where the bridges come in, a fence round it, a lantern on
        // each outer corner and vines below its front edge
        for (int a = -5; a <= 5; a++) for (int c = -10; c <= -5; c++) {
            int[] p = at.apply(a, c);
            b.set(p[0], y0, p[1], ((a + c) & 1) == 0 ? plank : w[3].defaultBlockState().setValue(net.minecraft.world.level.block.SlabBlock.TYPE, net.minecraft.world.level.block.state.properties.SlabType.TOP), true);
            for (int up = 1; up <= 3; up++) b.air(p[0], y0 + up, p[1]);
            boolean rail = c == -10 || Math.abs(a) == 5;
            if (rail) b.set(p[0], y0 + 1, p[1], w[4].defaultBlockState(), true);
            if (Math.abs(a) == 5 && c == -10) b.set(p[0], y0 + 2, p[1], Blocks.LANTERN.defaultBlockState(), true);
            if (c == -10 && Verdon.rnd(seed, 200 + n++) < 0.45) {
                int len = 2 + (int) (Verdon.rnd(seed, 300 + n++) * 5);
                for (int t = 1; t <= len; t++)
                    b.set(p[0] - sx, y0 - t, p[1] - sz, Blocks.VINE.defaultBlockState().setValue(net.minecraft.world.level.block.VineBlock.getPropertyForFace(toWall), true), true);
            }
        }
        // flower boxes along the balcony rail
        // flower boxes set into the railing (never on the deck, where you would have to climb over them)
        for (int[] ac : new int[][]{{-4, -10}, {4, -10}, {-5, -6}, {5, -6}}) {
            int[] p = at.apply(ac[0], ac[1]);
            if (b.raisedBoxes) { b.set(p[0], y0 + 1, p[1], w[4].defaultBlockState(), true); b.set(p[0], y0 + 2, p[1], VerdonGorge.leaves(Blocks.FLOWERING_AZALEA_LEAVES), true); }
            else b.set(p[0], y0 + 1, p[1], VerdonGorge.leaves(Blocks.FLOWERING_AZALEA_LEAVES), true);
        }
        // diagonal log struts under the overhang: from the balcony edge down and back into the cliff, never down to the water
        for (int a : new int[]{-5, 0, 5}) for (int t = 0; t <= 12; t++) {
            int[] p = at.apply(a, -10 + t);
            if (t <= 8) b.set(p[0], y0 - 1 - t, p[1], log, true);
            else b.fill(p[0], y0 - 1 - t, p[1], log);                     // the last part only where there is no rock yet
            if (t >= 1 && t <= 8) b.set(p[0], y0 - t, p[1], st(w[2], toWall, true), true);   // smooths the diagonal into a ramp
        }
        // a natural ledge: a lip of the cliff grows out under and beside the house, so it stands on a rock balcony that tapers
        // down into the wall. Fill-only (never replaces rock that is there) and never at or below the water.
        java.util.Map<Integer, Integer> front = new java.util.HashMap<>();
        for (int a = -7; a <= 7; a++) for (int c = -9; c <= 4; c++) {
            int[] p = at.apply(a, c);
            boolean underHouse = Math.abs(a) <= 5 && c >= -10;
            int top = underHouse ? y0 - 1 : y0 + (c >= -1 ? 1 : 0);
            // not a slab of rock but a lump that hangs from the wall: deepest in the middle and toward the wall, thinning to
            // a rough point under the front, with an uneven belly (no flat bottom, no flat front)
            double lob = 1 - Math.abs(a) / 8.0, back = (c + 9) / 13.0;
            int maxDep = (int) Math.round(2 + 7 * lob * lob + 3 * back + 2.5 * v.noise3(p[0] / 3.0, 7.7, p[1] / 3.0));
            for (int dy = 0; dy <= maxDep; dy++) {
                int y = top - dy;
                if (y <= v.sea + 2) break;
                double nz = v.noise3(p[0] / 3.0, y / 3.0, p[1] / 3.0);
                double dep = (underHouse ? dy : dy + 1);
                if (c < -9 + dep * 0.7 + nz * 2.5) continue;                  // the front leans back toward the wall, lumpy
                if (Math.abs(a) > 7 - dep * 0.5 + nz * 2.0) continue;          // and narrows
                if (!underHouse && dy == 0 && Math.abs(a) <= 7 && nz < -0.55) continue;   // a ragged top edge
                BlockState st;
                if (dy == 0 && !underHouse) st = nz > 0.2 ? Blocks.MOSS_BLOCK.defaultBlockState() : Blocks.GRASS_BLOCK.defaultBlockState();
                else if (dy == 1 && !underHouse) st = Blocks.DIRT.defaultBlockState();
                else if (nz > 0.5) st = Blocks.MOSS_BLOCK.defaultBlockState();                 // green patches down the faces
                else st = VerdonGorge.stratum(v, p[0], y, p[1]);
                b.fill(p[0], y, p[1], st);
                int key = a * 64 + (y - y0 + 32);
                front.merge(key, c, Math::min);
                if (dy == maxDep && y - 1 > v.sea + 2) {                         // the underside: roots and a little greenery hanging off it
                    double r = Verdon.rnd(seed, 2600 + (a + 8) * 31 + (c + 10));
                    if (r < 0.18) b.fill(p[0], y - 1, p[1], Blocks.HANGING_ROOTS.defaultBlockState());
                    else if (r < 0.26) b.fill(p[0], y - 1, p[1], VerdonGorge.leaves(Blocks.AZALEA_LEAVES));
                }
                if (dy == 0 && !underHouse) {                                // plants on top of the ledge
                    double r = Verdon.rnd(seed, 900 + (a + 8) * 31 + (c + 10));
                    if (r < 0.22) b.fill(p[0], y + 1, p[1], VerdonGorge.leaves(r < 0.07 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES));
                    else if (r < 0.50) b.fill(p[0], y + 1, p[1], Blocks.SHORT_GRASS.defaultBlockState());
                    else if (r < 0.58) b.fill(p[0], y + 1, p[1], (r < 0.54 ? Blocks.AZURE_BLUET : Blocks.OXEYE_DAISY).defaultBlockState());
                }
            }
        }
        // vines trailing down the front of the ledge, hooked onto the rock behind them
        for (var e : front.entrySet()) {
            int a = Math.floorDiv(e.getKey(), 64), y = Math.floorMod(e.getKey(), 64) - 32 + y0;
            if (Verdon.rnd(seed, 1500 + e.getKey() + 4096) > 0.35) continue;
            int[] p = at.apply(a, e.getValue() - 1);
            b.fill(p[0], y, p[1], Blocks.VINE.defaultBlockState().setValue(net.minecraft.world.level.block.VineBlock.getPropertyForFace(toWall), true));
        }
        // a rock pier behind and under the house: it is always held by the wall, wherever the rock happens to stand back
        for (int a = -5; a <= 5; a++) for (int c = -3; c <= 9; c++) {
            int[] p = at.apply(a, c);
            // a ragged top that slopes up toward the wall, so it reads as cliff rather than a box
            int topY = y0 + H + 1 + (c - 4) / 2 + (int) Math.round(2 * v.noise3(p[0] / 5.0, 3.3, p[1] / 5.0)) - (Math.abs(a) >= 5 ? 2 : 0);
            // the underside is no flat floor: it hangs deeper toward the wall and in the middle, lumpy, and its front face
            // under the house juts in and out instead of being one plane
            double un = v.noise3(p[0] / 3.0, 11.1, p[1] / 3.0);
            int bottom = y0 - 2 - (int) Math.round(Math.max(0, c + 3) * 0.55 + (5 - Math.abs(a)) * 0.6 + 2.5 * un);
            int faceC = (int) Math.round(1.6 * v.noise3(p[0] / 2.5, 5.5, p[1] / 2.5));
            for (int y = bottom; y <= topY; y++) {
                if (c < 4 && y >= y0 - 1) continue;                       // the house itself
                if (c < faceC && y < y0 - 1) continue;                    // not under the overhang (struts and ledge there)
                BlockState st = y == topY ? (v.noise3(p[0] / 3.0, y, p[1] / 3.0) > 0.1 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState()
                        : y == topY - 1 ? Blocks.DIRT.defaultBlockState() : VerdonGorge.stratum(v, p[0], y, p[1]);
                b.fill(p[0], y, p[1], st);
                if (y == topY && Verdon.rnd(seed, 2000 + (a + 6) * 17 + c) < 0.3)
                    b.fill(p[0], y + 1, p[1], VerdonGorge.leaves(Blocks.AZALEA_LEAVES));
            }
        }
        // where bridges can come in: the middle of each side and two spots along the front of the veranda
        int[][] spots = {at.apply(-5, -8), at.apply(5, -8), at.apply(-2, -10), at.apply(2, -10)};
        int[] mid = at.apply(0, -8);
        return new int[]{mid[0], y0, mid[1], spots[0][0], spots[0][1], spots[1][0], spots[1][1], spots[2][0], spots[2][1], spots[3][0], spots[3][1]};
    }

    /** A rope bridge: a sagging slatted deck, chunky stair rails, ribs that stick out, azalea draped along and under it,
     *  and squat anchor posts at both ends. No towers or overhead cables. It is a real path: the deck rises and falls in
     *  half-block steps (players walk it without jumping, villagers path over it), and the three-wide walkway, from one
     *  balcony to the other, is kept open: no post, rail or flower box of the houses ends up in it. */
    static void bridge(Builder b, Verdon v, int ax, int ay, int az, int cx, int cy, int cz) {
        double dx = cx - ax, dz = cz - az, len = Math.hypot(dx, dz);
        double ux = dx / len, uz = dz / len, px = -uz, pz = ux;
        // the sag, kept so shallow that the steepest bit (at the ends) still climbs at most half a block per block
        // (villages with terrace buildings: gentler still, as their bridges often run on the diagonal, where a step is longer)
        double sag = Math.max(0, Math.min(Math.min(4, len / 10.0), ((b.raisedBoxes ? 0.3 : 0.45) * len - Math.abs(cy - ay)) / 4.0));
        int steps = (int) Math.ceil(len * 3);
        var SLAB = net.minecraft.world.level.block.SlabBlock.TYPE;
        var TOP = net.minecraft.world.level.block.state.properties.SlabType.TOP; var BOTTOM = net.minecraft.world.level.block.state.properties.SlabType.BOTTOM;
        Direction.Axis across = Math.abs(px) > Math.abs(pz) ? Direction.Axis.X : Direction.Axis.Z;
        Map<Long, Integer> walk = b.walk;                                  // walkway column -> the highest deck block in it
        // anchor posts first (a step onto the bridge from each balcony, beside the deck), so the walkway is cleared after them
        for (int side : new int[]{-1, 1})
            for (int[] e : new int[][]{{ax, ay, az, 1}, {cx, cy, cz, -1}}) {
                int ex = (int) Math.round(e[0] + ux * e[3] * 1.5 + px * side * 2.5), ez = (int) Math.round(e[2] + uz * e[3] * 1.5 + pz * side * 2.5);
                for (int up = -2; up <= 1; up++) b.set(ex, e[1] + up, ez, stripped(b.wood).defaultBlockState(), true);
                b.set(ex, e[1] + 2, ez, Blocks.LANTERN.defaultBlockState(), true);
            }
        for (int s = 0; s <= steps; s++) {
            double t = s / (double) steps;
            double x = ax + dx * t, z = az + dz * t;
            // walking surface in half blocks: the balconies' top slabs are at ay/cy, so the surface there is ay+1
            double surf = (ay + 1) + (cy - ay) * t - sag * 4 * t * (1 - t);
            int h = (int) Math.round(surf * 2);
            boolean half = (h & 1) == 1;
            int y = half ? (h - 1) / 2 : h / 2 - 1;                         // the deck block: a bottom slab (half) or a top slab/slat
            int ix = (int) Math.round(x), iz = (int) Math.round(z);
            BlockState slatTop = ((s / 3) % 2 == 0)
                    ? trapdoor(b.wood).defaultBlockState().setValue(net.minecraft.world.level.block.TrapDoorBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP)
                    : slab(b.wood).defaultBlockState().setValue(SLAB, TOP);
            BlockState deck = half ? slab(b.wood).defaultBlockState().setValue(SLAB, BOTTOM) : slatTop;
            BlockState edge = slab(b.wood).defaultBlockState().setValue(SLAB, half ? BOTTOM : TOP);
            b.set(ix, y, iz, deck, true);
            walk.merge(Builder.key(ix, 0, iz), y, Math::max);
            for (int side : new int[]{-1, 1}) {
                int wx = (int) Math.round(x + px * side), wz = (int) Math.round(z + pz * side);
                b.set(wx, y, wz, edge, true);
                walk.merge(Builder.key(wx, 0, wz), y, Math::max);
                // the rail: a beam along each edge, a light fence on it with a clump of leaves now and then
                int ex = (int) Math.round(x + px * side * 2), ez = (int) Math.round(z + pz * side * 2);
                b.set(ex, y, ez, slab(b.wood).defaultBlockState().setValue(SLAB, TOP), true);   // always a top slab: the fence sits on it, never floats
                boolean leafy = Math.floorMod(s * 5 + side * 3 + ax, 13) == 0;
                b.set(ex, y + 1, ez, leafy ? VerdonGorge.leaves(Math.floorMod(s + az, 3) == 0 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES)
                        : fence(b.wood).defaultBlockState(), true);
            }
            // ribs: a log under the deck that sticks out past both rails
            if (s % 6 == 0 && s > 0 && s < steps)
                for (int side = -3; side <= 3; side++)
                    b.set((int) Math.round(x + px * side), y - 1, (int) Math.round(z + pz * side),
                            stripped(b.wood).defaultBlockState().setValue(RotatedPillarBlock.AXIS, across), true);
            // azalea draped under the outside of the rails, so it hangs from the bridge instead of floating beside it
            if (s % 3 == 1 && t > 0.06 && t < 0.94) {
                int side = ((s / 4) & 1) == 0 ? 1 : -1;
                int gx = (int) Math.round(x + px * side * 2), gz = (int) Math.round(z + pz * side * 2);
                boolean flower = Math.floorMod(s * 7 + ax, 5) == 0;
                b.set(gx, y - 1, gz, (flower ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.AZALEA_LEAVES).defaultBlockState()
                        .setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true), true);
                if (Math.floorMod(s * 13 + az, 3) == 0)
                    b.set(gx, y - 2, gz, Blocks.AZALEA_LEAVES.defaultBlockState().setValue(net.minecraft.world.level.block.LeavesBlock.PERSISTENT, true), true);
            }
            if (s == steps / 2) {                                          // one lantern per bridge, hanging under the middle
                int side = ((ax + az) & 1) == 0 ? 1 : -1;
                b.set((int) Math.round(x + px * side * 3), y - 2, (int) Math.round(z + pz * side * 3),
                        Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true), true);
            }
        }
    }

    /** A ladder down the wall from the first house's balcony to a small dock on the water. */
    static void dock(Builder b, Verdon v, int[] bal, int[] house) {
        int sx = house[3], sz = house[4];
        int ux = -sz, uz = sx;
        int x = bal[0] + ux * 4, z = bal[2] + uz * 4;                   // beside the balcony
        Direction face = dir(sx, sz);
        for (int y = v.sea; y <= bal[1] + 1; y++) {
            b.set(x + sx, y, z + sz, planks(b.wood).defaultBlockState(), true);
            b.set(x, y, z, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, face.getOpposite()), true);
        }
        b.air(x, bal[1] + 1, z); b.air(x, bal[1] + 2, z);
        for (int a = -2; a <= 2; a++) for (int c = 0; c <= 3; c++) {
            int dx = x + ux * a - sx * c, dz = z + uz * a - sz * c;
            if (a == 0 && c == 0) continue;
            b.set(dx, v.sea - 1, dz, planks(b.wood).defaultBlockState(), true);
            for (int up = 0; up <= 2; up++) b.air(dx, v.sea + up, dz);
            if ((a == -2 || a == 2) && c == 3) {
                b.set(dx, v.sea, dz, fence(b.wood).defaultBlockState(), true);
                if (a == 2) b.set(dx, v.sea + 1, dz, Blocks.LANTERN.defaultBlockState(), true);
            }
        }
    }

    /** The last step in a new canyon's river: trees and huge mushrooms of the land around may have grown in the channel
     *  (their features run in the same step as ours, in an order we do not choose). What stands in the water goes: water below
     *  sea level, air above it, so the river is always open water. */
    static void clearRiver(WorldGenLevel lv, Verdon v, int x0, int z0) {
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
            Object[] g = v.gorgeNear(x, z);
            if (g == null) continue;
            Verdon.Massif m = (Verdon.Massif) g[0]; double[] nq = (double[]) g[1];
            if (m.style < 2 || nq[0] > v.halfAt(m, nq, x, z, v.sea) + 1) continue;
            for (int y = v.floor - 14; y <= v.sea + 10; y++) {
                q.set(x, y, z);
                BlockState st = lv.getBlockState(q);
                boolean plant = st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.LEAVES)
                        || st.is(Blocks.BROWN_MUSHROOM_BLOCK) || st.is(Blocks.RED_MUSHROOM_BLOCK) || st.is(Blocks.MUSHROOM_STEM);
                if (!plant) continue;
                lv.setBlock(q, y < v.sea ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), 2);
            }
        }
    }

    @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
        Verdon v = VerdonFeatures.verdon(lv);
        if (v == null) return false;
        int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
        clearRiver(lv, v, x0, z0);
        if (!ENABLED) return false;
        Object[] g = null;
        for (int[] c : new int[][]{{8, 8}, {0, 0}, {15, 15}, {0, 15}, {15, 0}}) { g = v.gorgeNear(x0 + c[0], z0 + c[1]); if (g != null) break; }
        if (g == null) return false;
        Verdon.Massif m = (Verdon.Massif) g[0];
        Plan p = plan(v, m, lv);
        if (p == null || x0 + 15 < p.minX || x0 > p.maxX || z0 + 15 < p.minZ || z0 > p.maxZ) return false;
        List<long[]> mine = p.byChunk.get((((long) (x0 >> 4)) << 32) ^ ((z0 >> 4) & 0xffffffffL));
        if (mine == null) return false;
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        for (long[] e : mine) {
            q.set(BlockPos.getX(e[0]), BlockPos.getY(e[0]), BlockPos.getZ(e[0]));
            BlockState s = PALETTE.get((int) e[1]);
            BlockState was = lv.getBlockState(q);
            // the pier only fills open space (it never replaces rock that is already there); everything else is placed as planned
            if (s.isAir() && was.isAir()) continue;
            if (e[2] == 1 && !was.isAir() && was.getFluidState().isEmpty()) continue;
            lv.setBlock(q, s, 2);
        }
        // the villagers whose house floor lies in this chunk
        for (BlockPos vp : p.villagers) {
            if (vp.getX() < x0 || vp.getX() > x0 + 15 || vp.getZ() < z0 || vp.getZ() > z0 + 15) continue;
            try {
                var vil = net.minecraft.world.entity.EntityTypes.VILLAGER.create(lv.getLevel(), net.minecraft.world.entity.EntitySpawnReason.STRUCTURE);
                if (vil == null) continue;
                vil.snapTo(vp.getX() + 0.5, vp.getY(), vp.getZ() + 0.5);
                vil.finalizeSpawn(lv, lv.getCurrentDifficultyAt(vp), net.minecraft.world.entity.EntitySpawnReason.STRUCTURE, null);
                vil.setPersistenceRequired();
                lv.addFreshEntityWithPassengers(vil);
            } catch (Exception ex) { AllayCompanions.LOG.warn("Gorge village: could not place a villager at {}", vp.toShortString(), ex); }
        }
        return true;
    }

    /** height you stand at in a block column: the top of what you stand on */
    static double floorAt(net.minecraft.server.level.ServerLevel lv, BlockPos q) {
        var hs = lv.getBlockState(q);
        var here = hs.getCollisionShape(lv, q);
        boolean through = hs.getBlock() instanceof net.minecraft.world.level.block.DoorBlock                                       // you walk through a door
                || hs.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock && hs.getValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN);   // and past an open trapdoor
        if (!here.isEmpty() && !through) return q.getY() + here.max(Direction.Axis.Y);
        var below = lv.getBlockState(q.below()).getCollisionShape(lv, q.below());
        return below.isEmpty() ? q.getY() - 1 : q.getY() - 1 + below.max(Direction.Axis.Y);
    }
    static String around(net.minecraft.server.level.ServerLevel lv, BlockPos q) {
        StringBuilder sb = new StringBuilder();
        for (int dy = -1; dy <= 2; dy++) { var st = lv.getBlockState(q.above(dy)); sb.append(dy).append('=').append(st.getBlock().getDescriptionId()); if (dy < 2) sb.append(' '); }
        return sb.toString();
    }
    /**
     * Walks the village as a villager would: a path from each house to the next. Returns {stops, jumps}: where a path
     * stops short (with the blocks there), and every place along the way where the floor rises more than half a block.
     */
    public static List<String>[] walkReport(net.minecraft.server.level.ServerLevel lv, Plan p) {
        @SuppressWarnings("unchecked") List<String>[] out = new List[]{new ArrayList<String>(), new ArrayList<String>()};
        // the whole village loaded first: the pathfinder treats a chunk that is not loaded yet as empty air
        for (int cx = (p.minX - 16) >> 4; cx <= (p.maxX + 16) >> 4; cx++) for (int cz = (p.minZ - 16) >> 4; cz <= (p.maxZ + 16) >> 4; cz++) lv.getChunk(cx, cz);
        for (int k = 0; k + 1 < p.villagers.size(); k++) {
            BlockPos a = p.villagers.get(k), bpos = p.villagers.get(k + 1);
            // a test villager on the house floor, with the navigation villagers use (doors open, it walks)
            var walker = net.minecraft.world.entity.EntityTypes.VILLAGER.create(lv, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            if (walker == null) continue;
            walker.snapTo(a.getX() + .5, a.getY(), a.getZ() + .5, 0, 0);
            walker.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.FOLLOW_RANGE).setBaseValue(96);
            walker.setOnGround(true);
            var path = walker.getNavigation().createPath(bpos, 1);
            if (path == null) out[0].add("house " + (k + 1) + " -> " + (k + 2) + ": no path (from " + walker.blockPosition().toShortString() + ", on ground " + walker.onGround() + ")");
            else {
                double prev = Double.NaN; BlockPos pq = null;
                for (int i = 0; i < path.getNodeCount(); i++) {
                    BlockPos q = path.getNode(i).asBlockPos();
                    double hh = floorAt(lv, q);
                    if (!Double.isNaN(prev) && hh - prev > 0.6) out[1].add(q.toShortString() + " [" + around(lv, q) + "] from " + pq.toShortString() + " [" + around(lv, pq) + "] " + prev + " -> " + hh);
                    prev = hh; pq = q;
                }
                if (!path.canReach()) {
                    BlockPos e = path.getEndNode().asBlockPos();
                    StringBuilder way = new StringBuilder();
                    for (int i = 0; i < path.getNodeCount(); i++) { BlockPos q = path.getNode(i).asBlockPos(); way.append(q.getX() - a.getX()).append(',').append(q.getY() - a.getY()).append(',').append(q.getZ() - a.getZ()).append(' '); }
                    out[0].add("house " + (k + 1) + " -> " + (k + 2) + ": stops at " + e.toShortString() + " [" + around(lv, e) + "] from " + a.toShortString() + " via " + way.toString().trim());
                }
            }
        }
        return out;
    }
}
