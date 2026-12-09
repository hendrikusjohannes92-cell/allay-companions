package nl.studiodrikus.allaycompanions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Terrace buildings (config terraceBuildings, off by default): in a gorge village some of the cliff houses become a wooden
 * building on a wooden terrace that juts out of the wall, held by diagonal struts, with the rope bridges tied to its deck.
 * The building is one of our own designs (a tavern, a watchtower, a crane house) or a wooden structure template of another
 * mod (config terraceTemplates), rebuilt in the village's wood. Stone buildings are never used.
 */
final class Terraces {
    static volatile boolean ENABLED = false;
    static volatile double SHARE = 0.4;
    static volatile List<String> TEMPLATES = List.of();
    static volatile net.minecraft.server.MinecraftServer SERVER;
    static void apply(Config c) {
        ENABLED = c.terraceBuildings;
        SHARE = Math.max(0.1, Math.min(0.8, c.terraceShare));
        TEMPLATES = c.terraceTemplates == null ? List.of() : List.copyOf(c.terraceTemplates);
    }
    static final String[] OWN = {"own:tavern", "own:watchtower", "own:crane"};
    static final int MAX_W = 15, MAX_D = 9, MAX_H = 20;

    /** A building in its own coordinates: blocks, the layer that stands on the deck (lift) and its footprint. */
    record Tpl(int sx, int sy, int sz, int[] x, int[] y, int[] z, BlockState[] st, int lift, int fx0, int fz0, int fx1, int fz1, double wood, String why, boolean keepBelow) {}
    static final Map<String, Optional<Tpl>> CACHE = new ConcurrentHashMap<>();

    static Block blk(String id) { return BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(id)); }
    static Block chain() { Block b = blk("iron_chain"); return b == Blocks.AIR ? blk("chain") : b; }

    // ------------------------------------------------------------------ templates of other mods
    static Optional<Tpl> get(String id) {
        if (id.startsWith("own:")) return CACHE.computeIfAbsent(id, k -> Optional.ofNullable(own(k)));
        return CACHE.computeIfAbsent(id, k -> {
            try { return Optional.ofNullable(load(k)); }
            catch (Exception e) { AllayCompanions.LOG.warn("Terrace building: could not read template {}", k, e); return Optional.empty(); }
        });
    }
    static boolean usable(Tpl t) { return t != null && t.why == null; }

    static Tpl load(String id) {
        var srv = SERVER;
        if (srv == null) return null;
        Optional<StructureTemplate> ot = srv.getStructureTemplateManager().get(Identifier.parse(id));
        if (ot.isEmpty()) return null;
        CompoundTag tag = ot.get().save(new CompoundTag());
        ListTag pal = tag.getListOrEmpty("palette");
        if (pal.isEmpty()) pal = tag.getListOrEmpty("palettes").getListOrEmpty(0);
        BlockState[] P = new BlockState[pal.size()];
        for (int i = 0; i < P.length; i++) P[i] = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, pal.getCompoundOrEmpty(i));
        ListTag bl = tag.getListOrEmpty("blocks");
        List<int[]> pos = new ArrayList<>(); List<BlockState> sts = new ArrayList<>();
        boolean bad = false;
        for (int i = 0; i < bl.size(); i++) {
            CompoundTag e = bl.getCompoundOrEmpty(i);
            ListTag p = e.getListOrEmpty("pos");
            int si = e.getIntOr("state", 0);
            if (si < 0 || si >= P.length) continue;
            BlockState s = P[si];
            if (s.is(Blocks.STRUCTURE_VOID)) continue;
            if (s.is(Blocks.JIGSAW)) s = simple(e.getCompoundOrEmpty("nbt").getStringOr("final_state", "minecraft:air"));
            if (s.is(Blocks.STRUCTURE_BLOCK) || s.is(Blocks.COMMAND_BLOCK) || s.is(Blocks.SPAWNER) || s.is(Blocks.TRIAL_SPAWNER) || s.is(Blocks.BARRIER)) { if (!s.is(Blocks.STRUCTURE_BLOCK)) bad = true; s = Blocks.AIR.defaultBlockState(); }
            pos.add(new int[]{p.getIntOr(0, 0), p.getIntOr(1, 0), p.getIntOr(2, 0)}); sts.add(s);
        }
        var size = ot.get().getSize();
        return make(size.getX(), size.getY(), size.getZ(), pos, sts, null, bad ? "spawner or command block" : null);
    }

    static BlockState simple(String s) {
        try {
            String id = s.contains("[") ? s.substring(0, s.indexOf('[')) : s;
            Block b = BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
            return b.defaultBlockState();
        } catch (Exception e) { return Blocks.AIR.defaultBlockState(); }
    }

    static boolean isWood(BlockState s) {
        return s.is(BlockTags.PLANKS) || s.is(BlockTags.LOGS) || s.is(BlockTags.WOODEN_STAIRS) || s.is(BlockTags.WOODEN_SLABS)
                || s.is(BlockTags.WOODEN_FENCES) || s.is(BlockTags.WOODEN_DOORS) || s.is(BlockTags.WOODEN_TRAPDOORS) || s.is(BlockTags.FENCE_GATES)
                || s.is(BlockTags.WOODEN_PRESSURE_PLATES) || s.is(BlockTags.WOODEN_BUTTONS);
    }
    /** building material that is not wood: stone, bricks, terracotta, concrete, metal blocks */
    static boolean isMasonry(BlockState s) {
        if (isWood(s) || s.isAir()) return false;
        String p = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
        return p.contains("stone") || p.contains("brick") || p.contains("cobble") || p.contains("deepslate") || p.contains("andesite")
                || p.contains("diorite") || p.contains("granite") || p.contains("tuff") || p.contains("basalt") || p.contains("terracotta")
                || p.contains("concrete") || p.contains("quartz") || p.contains("purpur") || p.contains("prismarine") || p.equals("mud_bricks");
    }
    static boolean ground(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT_PATH) || s.is(Blocks.GRAVEL) || s.is(Blocks.SAND) || s.is(Blocks.STONE)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.MOSSY_COBBLESTONE) || s.is(Blocks.FARMLAND);
    }

    /** Footprint (null: everything that is not air), the floor layer and the checks: wooden, not too big. */
    static Tpl make(int sx, int sy, int sz, List<int[]> pos, List<BlockState> sts, int[] foot, String why) {
        int n = pos.size();
        int[] X = new int[n], Y = new int[n], Z = new int[n]; BlockState[] S = sts.toArray(new BlockState[0]);
        for (int i = 0; i < n; i++) { X[i] = pos.get(i)[0]; Y[i] = pos.get(i)[1]; Z[i] = pos.get(i)[2]; }
        // the floor: the lowest layer that is mostly wood (a layer of dirt or cobble under a house is dropped)
        int lift = 0;
        for (int ly = 0; ly <= 2 && ly < sy; ly++) {
            int all = 0, wd = 0, gr = 0;
            for (int i = 0; i < n; i++) if (Y[i] == ly && !S[i].isAir()) { all++; if (isWood(S[i])) wd++; if (ground(S[i])) gr++; }
            if (all > 0 && gr * 2 > all) { lift = ly + 1; continue; }
            break;
        }
        if (lift >= sy) lift = 0;
        int solid = 0, wood = 0, mason = 0, fx0 = 99, fz0 = 99, fx1 = -99, fz1 = -99;
        for (int i = 0; i < n; i++) {
            if (S[i].isAir() || Y[i] < lift) continue;
            if (S[i].is(BlockTags.LEAVES) || S[i].is(BlockTags.FLOWERS) || S[i].is(BlockTags.REPLACEABLE)) continue;
            solid++; if (isWood(S[i])) wood++; if (isMasonry(S[i])) mason++;
            if (Y[i] <= lift + 1) { fx0 = Math.min(fx0, X[i]); fz0 = Math.min(fz0, Z[i]); fx1 = Math.max(fx1, X[i]); fz1 = Math.max(fz1, Z[i]); }
        }
        if (foot != null) { fx0 = foot[0]; fz0 = foot[1]; fx1 = foot[2]; fz1 = foot[3]; }
        double wf = solid == 0 ? 0 : wood / (double) solid;
        if (why == null) {
            int fw = fx1 - fx0 + 1, fd = fz1 - fz0 + 1;
            if (solid < 40) why = "too small";
            else if (wf < 0.55) why = String.format(Locale.ROOT, "not wooden enough (%.0f%% wood)", wf * 100);
            else if (mason > solid * 0.12) why = "too much stone";
            else if (Math.min(fw, fd) > MAX_D || Math.max(fw, fd) > MAX_W || Math.min(fw, fd) < 4) why = "footprint " + fw + "x" + fd;
            else if (sy - lift > MAX_H) why = "too tall (" + (sy - lift) + ")";
        }
        return new Tpl(sx, sy, sz, X, Y, Z, S, lift, fx0, fz0, fx1, fz1, wf, why, false);
    }

    // ------------------------------------------------------------------ wood
    static final String[] WOODS = {"dark_oak", "pale_oak", "mangrove", "cherry", "spruce", "birch", "jungle", "acacia", "oak"};
    static String woodOf(BlockState s) {
        var id = BuiltInRegistries.BLOCK.getKey(s.getBlock());
        if (!id.getNamespace().equals("minecraft")) return null;
        String p = id.getPath();
        if (p.startsWith("stripped_")) p = p.substring(9);
        for (String w : WOODS) if (p.startsWith(w + "_")) return w;
        return null;
    }
    static BlockState rewood(BlockState s, String from, String to) {
        var id = BuiltInRegistries.BLOCK.getKey(s.getBlock());
        if (!id.getNamespace().equals("minecraft")) return s;
        String p = id.getPath(), pre = "";
        if (p.startsWith("stripped_")) { pre = "stripped_"; p = p.substring(9); }
        if (!p.startsWith(from + "_")) return s;
        Block nb = blk(pre + to + p.substring(from.length()));
        if (nb == Blocks.AIR) return s;
        BlockState out = nb.defaultBlockState();
        for (Property<?> pr : s.getProperties()) out = copy(out, s, pr);
        return out;
    }
    static <T extends Comparable<T>> BlockState copy(BlockState to, BlockState from, Property<T> p) {
        return to.hasProperty(p) ? to.setValue(p, from.getValue(p)) : to;
    }
    static String dominant(Tpl t) {
        Map<String, Integer> c = new HashMap<>();
        for (BlockState s : t.st) { if (!isWood(s)) continue; String w = woodOf(s); if (w != null) c.merge(w, s.is(BlockTags.PLANKS) ? 3 : 1, Integer::sum); }
        return c.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse(null);
    }

    // ------------------------------------------------------------------ choosing
    /** Which of a village's house slots become terrace buildings (null: a cliff house), and with which design. */
    static String[] choose(long h, int n) {
        if (!ENABLED) return null;
        List<String> own = new ArrayList<>(Arrays.asList(OWN)), pool = new ArrayList<>();
        for (String d : TEMPLATES) if (get(d).filter(Terraces::usable).isPresent()) pool.add(d);
        java.util.SplittableRandom r = new java.util.SplittableRandom(h * 0x9E3779B97F4A7C15L ^ 0x7E77ACEL);
        int count = (int) Math.round(n * SHARE + (r.nextDouble() - 0.5));
        count = Math.max(1, Math.min(n - 1, count));
        List<Integer> slots = new ArrayList<>();
        for (int i = 0; i < n; i++) slots.add(i);
        for (int i = n - 1; i > 0; i--) Collections.swap(slots, i, r.nextInt(i + 1));
        String[] out = new String[n];
        for (int k = 0; k < count && !(pool.isEmpty() && own.isEmpty()); k++) {
            List<String> from = own.isEmpty() ? pool : pool.isEmpty() ? own : r.nextDouble() < 0.4 ? own : pool;   // our own designs about 40% of the time
            out[slots.get(k)] = from.remove(r.nextInt(from.size()));
        }
        return out;
    }

    // ------------------------------------------------------------------ building it
    /**
     * A terrace building on the wall at (ax, az), floor at y0, (sx, sz) toward the wall. Returns the same as
     * GorgeVillage.cliffHouse (the deck's middle and four spots where bridges can tie on), or null when the design does not
     * fit (the caller builds a cliff house instead).
     */
    static int[] terrace(GorgeVillage.Builder b, Verdon v, int ax, int y0, int az, int sx, int sz, long seed, String design) {
        Tpl t = get(design).orElse(null);
        if (!usable(t)) return null;
        int ux = -sz, uz = sx;
        boolean alongX = ux != 0;
        Direction toWall = GorgeVillage.dir(sx, sz), alongP = GorgeVillage.dir(ux, uz);
        final int cb = 1;                                                  // the back of the building stands a block into the wall
        // the turn of the building that fits and puts its doors toward the canyon
        Rotation best = null; double bestScore = -1e9; int bW = 0, bD = 0;
        for (Rotation rot : Rotation.values()) {
            int[] f = rotRect(t, rot);
            int ex = f[2] - f[0] + 1, ez = f[3] - f[1] + 1;
            int W = alongX ? ex : ez, D = alongX ? ez : ex;
            if (W > MAX_W || D > MAX_D) continue;
            double score = Verdon.rnd(seed, 500 + rot.ordinal()) * 0.1 + (W >= D ? 0.5 : 0);
            int aMin = -(W / 2), cf = cb - D + 1;
            int[] o = origin(ax, az, ux, uz, sx, sz, aMin, W, cf, D, f);
            for (int i = 0; i < t.st.length; i++) {
                BlockState s = t.st[i];
                if (!(s.getBlock() instanceof DoorBlock) || s.getValue(DoorBlock.HALF) != DoubleBlockHalf.LOWER) continue;
                BlockPos r = StructureTemplate.transform(new BlockPos(t.x[i], t.y[i], t.z[i]), Mirror.NONE, rot, BlockPos.ZERO);
                int wx = o[0] + r.getX(), wz = o[1] + r.getZ();
                int a = (wx - ax) * ux + (wz - az) * uz, c = (wx - ax) * sx + (wz - az) * sz;
                int dF = c - cf, dB = cb - c, dL = a - aMin, dR = aMin + W - 1 - a;
                int m = Math.min(Math.min(dF, dB), Math.min(dL, dR));
                if (m > 1) continue;                                       // an inside door
                score += m == dF ? 3 : m == dB ? -4 : 1;
            }
            if (score > bestScore) { bestScore = score; best = rot; bW = W; bD = D; }
        }
        if (best == null) return null;
        int W = bW, D = bD, aMin = -(W / 2), aMax = aMin + W - 1, cf = cb - D + 1;
        int half = Math.max(5, Math.max(-aMin, aMax) + 2);
        int front = cf - 4;                                                // the deck's outer edge
        int H = 0;
        for (int i = 0; i < t.st.length; i++) if (!t.st[i].isAir()) H = Math.max(H, t.y[i] - t.lift);
        int[] f = rotRect(t, best);
        int[] o = origin(ax, az, ux, uz, sx, sz, aMin, W, cf, D, f);
        java.util.function.BiFunction<Integer, Integer, int[]> at = (a, c) -> new int[]{ax + ux * a + sx * c, az + uz * a + sz * c};
        Block[][] woods = GorgeVillage.housePalettes(b.wood);
        Block[] w = woods[(int) Math.floorMod(seed, woods.length)];
        BlockState plank = GorgeVillage.planks(b.wood).defaultBlockState();
        BlockState logAlong = GorgeVillage.log(b.wood).defaultBlockState().setValue(RotatedPillarBlock.AXIS, alongX ? Direction.Axis.X : Direction.Axis.Z);
        BlockState logUp = GorgeVillage.log(b.wood).defaultBlockState();
        int n = 0;
        // room for the deck: rock that juts out over it goes (a light clear: bridges still win). The building itself clears
        // only what it fills (its own air), so no flat cut is left in the cliff around it.
        for (int a = -half; a <= half; a++) for (int c = front; c <= 0; c++) {
            int[] p = at.apply(a, c);
            boolean foot = a >= aMin && a <= aMax && c >= cf;
            if (foot) continue;
            for (int up = 1; up <= 3; up++) b.air(p[0], y0 + up, p[1]);
        }
        // the deck: planks and slabs over log joists, a fence round the outside, lanterns on the outer corners
        for (int a = -half; a <= half; a++) for (int c = front; c <= cb; c++) {
            int[] p = at.apply(a, c);
            b.set(p[0], y0, p[1], ((a + c) & 1) == 0 ? plank : w[3].defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP), true);
            if (Math.floorMod(c - front, 3) == 0 || c == cb) b.set(p[0], y0 - 1, p[1], logAlong, true);
            boolean rail = c == front || Math.abs(a) == half;
            if (rail) b.set(p[0], y0 + 1, p[1], w[4].defaultBlockState(), true);
            if (Math.abs(a) == half && c == front) { b.set(p[0], y0 + 1, p[1], logUp, true); b.set(p[0], y0 + 2, p[1], Blocks.LANTERN.defaultBlockState(), true); }
            if (c == front && Verdon.rnd(seed, 200 + n++) < 0.4) {                 // vines down the front of the deck
                int len = 2 + (int) (Verdon.rnd(seed, 300 + n++) * 5);
                for (int tt = 1; tt <= len; tt++) b.fill(p[0] - sx, y0 - tt, p[1] - sz, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(toWall), true));
            }
        }
        // flower boxes in the rail, clear of where the bridges come in
        for (int[] ac : new int[][]{{-half + 1, front}, {half - 1, front}, {-half, front + 4}, {half, front + 4}}) {
            int[] p = at.apply(ac[0], ac[1]);                               // on a fence post: no step-up onto it from the deck
            b.set(p[0], y0 + 1, p[1], w[4].defaultBlockState(), true);
            b.set(p[0], y0 + 2, p[1], VerdonGorge.leaves(Blocks.FLOWERING_AZALEA_LEAVES), true);
        }
        // diagonal struts from the deck's edge down and back into the cliff, a ramp of stairs on top of each
        BlockState strut = GorgeVillage.log(b.wood).defaultBlockState();
        for (int a : new int[]{-half, -half / 2, 0, half / 2, half}) {
            if (a != -half && a != half && a != 0 && W < 9) continue;
            for (int tt = 0; tt <= 14; tt++) {
                int[] p = at.apply(a, front + tt);
                if (tt <= 9) b.set(p[0], y0 - 1 - tt, p[1], strut, true);
                else b.fill(p[0], y0 - 1 - tt, p[1], strut);
                if (tt >= 1 && tt <= 9) b.set(p[0], y0 - tt, p[1], GorgeVillage.st(w[2], toWall, true), true);
            }
        }
        // the cliff behind and beside the building: fill-only rock, so it always stands in the wall, with a ragged green top
        for (int a = -half; a <= half; a++) for (int c = cb + 1; c <= cb + 9; c++) {
            int[] p = at.apply(a, c);
            double side = Math.abs(a) / (double) half;
            int topY = y0 + (int) Math.round(H * 0.55) + (c - cb) / 2 + (int) Math.round(2.5 * v.noise3(p[0] / 5.0, 3.3, p[1] / 5.0)) - (int) Math.round(8 * side * side);
            if (c == cb + 1 && v.noise3(p[0] / 2.5, 9.9, p[1] / 2.5) > 0.25) continue;   // a ragged front, not a flat face
            if (topY > y0 - 1 && topY < y0 + 3) topY = y0 + 3;               // never a one-block step up from the deck: flush below it or a wall
            int bottom = y0 - 3 - (int) Math.round((c - cb) * 0.6 + 2.5 * v.noise3(p[0] / 3.0, 11.1, p[1] / 3.0));
            for (int y = bottom; y <= topY; y++) {
                BlockState st = y == topY ? (v.noise3(p[0] / 3.0, y, p[1] / 3.0) > 0.1 ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState()
                        : y == topY - 1 ? Blocks.DIRT.defaultBlockState() : VerdonGorge.stratum(v, p[0], y, p[1]);
                b.fill(p[0], y, p[1], st);
            }
            if (topY >= y0 + 4 && Verdon.rnd(seed, 2000 + (a + 20) * 17 + c) < 0.25) b.fill(p[0], topY + 1, p[1], VerdonGorge.leaves(Blocks.AZALEA_LEAVES));
        }
        // the building itself, in the village's wood
        String from = dominant(t);
        boolean swap = from != null && !from.equals(b.wood);
        for (int i = 0; i < t.st.length; i++) {
            if (t.y[i] < t.lift && !t.keepBelow) continue;
            BlockState s = t.st[i];
            if (s.isAir() && t.y[i] == t.lift) continue;                  // the deck stays where the building has no floor
            if (t.y[i] == t.lift && ground(s) && !t.keepBelow) s = plank;
            if (swap) s = rewood(s, from, b.wood);
            s = s.rotate(best);
            BlockPos r = StructureTemplate.transform(new BlockPos(t.x[i], t.y[i], t.z[i]), Mirror.NONE, best, BlockPos.ZERO);
            int wx = o[0] + r.getX(), wy = y0 + t.y[i] - t.lift, wz = o[1] + r.getZ();
            if (s.isAir() && (wx - ax) * sx + (wz - az) * sz >= cb) continue;   // the template's air never cuts into the wall
            b.set(wx, wy, wz, s, true);
        }
        // someone living here: a villager on the deck in front of the building
        int[] vp = at.apply(0, front + 2);
        b.villagers.add(new BlockPos(vp[0], y0 + 1, vp[1]));
        AllayCompanions.LOG.info("Allay Companions: terrace building {} at {} {} {} ({}x{}, {} wood{})", design, vp[0], y0, vp[1], W, D, b.wood, swap ? ", was " + from : "");
        // the two front spots far enough apart that two bridges leaving there never share a rail
        int[][] spots = {at.apply(-half, front + 2), at.apply(half, front + 2), at.apply(-3, front), at.apply(3, front)};
        int[] mid = at.apply(0, front + 2);
        return new int[]{mid[0], y0, mid[1], spots[0][0], spots[0][1], spots[1][0], spots[1][1], spots[2][0], spots[2][1], spots[3][0], spots[3][1]};
    }

    /** the footprint after turning: {minX, minZ, maxX, maxZ} in turned template coordinates */
    static int[] rotRect(Tpl t, Rotation rot) {
        BlockPos p0 = StructureTemplate.transform(new BlockPos(t.fx0, 0, t.fz0), Mirror.NONE, rot, BlockPos.ZERO);
        BlockPos p1 = StructureTemplate.transform(new BlockPos(t.fx1, 0, t.fz1), Mirror.NONE, rot, BlockPos.ZERO);
        return new int[]{Math.min(p0.getX(), p1.getX()), Math.min(p0.getZ(), p1.getZ()), Math.max(p0.getX(), p1.getX()), Math.max(p0.getZ(), p1.getZ())};
    }
    /** world x, z of the turned template's (0, 0), so that its footprint lands on a in [aMin, aMin+W), c in [cf, cf+D) */
    static int[] origin(int ax, int az, int ux, int uz, int sx, int sz, int aMin, int W, int cf, int D, int[] f) {
        int minX = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        for (int a : new int[]{aMin, aMin + W - 1}) for (int c : new int[]{cf, cf + D - 1}) {
            minX = Math.min(minX, ax + ux * a + sx * c); minZ = Math.min(minZ, az + uz * a + sz * c);
        }
        return new int[]{minX - f[0], minZ - f[1]};
    }

    // ------------------------------------------------------------------ our own designs (built in oak and spruce, front to the north)
    static final class D {
        final Map<Long, BlockState> m = new LinkedHashMap<>();
        void p(int x, int y, int z, BlockState s) { m.put(BlockPos.asLong(x, y, z), s); }
        void p(int x, int y, int z, Block b) { p(x, y, z, b.defaultBlockState()); }
        Tpl done(int[] foot) {
            int x0 = Integer.MAX_VALUE, y0 = Integer.MAX_VALUE, z0 = Integer.MAX_VALUE, x1 = Integer.MIN_VALUE, y1 = Integer.MIN_VALUE, z1 = Integer.MIN_VALUE;
            for (long k : m.keySet()) { BlockPos q = BlockPos.of(k); x0 = Math.min(x0, q.getX()); y0 = Math.min(y0, q.getY()); z0 = Math.min(z0, q.getZ()); x1 = Math.max(x1, q.getX()); y1 = Math.max(y1, q.getY()); z1 = Math.max(z1, q.getZ()); }
            List<int[]> pos = new ArrayList<>(); List<BlockState> sts = new ArrayList<>();
            for (var e : m.entrySet()) { BlockPos q = BlockPos.of(e.getKey()); pos.add(new int[]{q.getX() - x0, q.getY() - y0, q.getZ() - z0}); sts.add(e.getValue()); }
            Tpl t = make(x1 - x0 + 1, y1 - y0 + 1, z1 - z0 + 1, pos, sts, new int[]{foot[0] - x0, foot[1] - z0, foot[2] - x0, foot[3] - z0}, null);
            return new Tpl(t.sx(), t.sy(), t.sz(), t.x(), t.y(), t.z(), t.st(), Math.max(0, -y0), t.fx0(), t.fz0(), t.fx1(), t.fz1(), t.wood(), null, true);
        }
    }
    static BlockState stair(Block b, Direction f, boolean top) { return b.defaultBlockState().setValue(StairBlock.FACING, f).setValue(StairBlock.HALF, top ? Half.TOP : Half.BOTTOM); }
    static BlockState axis(Block b, Direction.Axis a) { return b.defaultBlockState().setValue(RotatedPillarBlock.AXIS, a); }
    static void door(D d, int x, int y, int z, Direction f) {
        d.p(x, y, z, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, f).setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
        d.p(x, y + 1, z, Blocks.OAK_DOOR.defaultBlockState().setValue(DoorBlock.FACING, f).setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
    }
    static void bed(D d, int x, int y, int z, Direction toHead, Block bed) {
        d.p(x, y, z, bed.defaultBlockState().setValue(BedBlock.FACING, toHead).setValue(BedBlock.PART, BedPart.FOOT));
        d.p(x + toHead.getStepX(), y, z + toHead.getStepZ(), bed.defaultBlockState().setValue(BedBlock.FACING, toHead).setValue(BedBlock.PART, BedPart.HEAD));
    }
    static BlockState hanging() { return Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true); }
    static BlockState pane(Direction.Axis a) {
        BlockState s = Blocks.GLASS_PANE.defaultBlockState();
        var cross = CrossCollisionBlock.PROPERTY_BY_DIRECTION;
        return a == Direction.Axis.X ? s.setValue(cross.get(Direction.EAST), true).setValue(cross.get(Direction.WEST), true)
                : s.setValue(cross.get(Direction.NORTH), true).setValue(cross.get(Direction.SOUTH), true);
    }

    static Tpl own(String id) {
        return switch (id) {
            case "own:tavern" -> tavern();
            case "own:watchtower" -> watchtower();
            case "own:crane" -> crane();
            default -> null;
        };
    }

    /** A two-storey tavern: a timber-framed ground floor, an upper floor that overhangs front and back on corbels, a long
     *  roof with its ridge along the front. Tables and barrels below, beds above. 9 wide, 7 deep. */
    static Tpl tavern() {
        D d = new D();
        Block P = Blocks.OAK_PLANKS, L = Blocks.OAK_LOG, F = Blocks.DARK_OAK_LOG, R = Blocks.SPRUCE_STAIRS;
        for (int x = 0; x <= 8; x++) for (int z = 0; z <= 6; z++) d.p(x, 0, z, P);
        // ground floor
        for (int y = 1; y <= 4; y++) for (int x = 0; x <= 8; x++) for (int z = 0; z <= 6; z++) {
            boolean edgeX = x == 0 || x == 8, edgeZ = z == 0 || z == 6;
            if (!edgeX && !edgeZ) { d.p(x, y, z, Blocks.AIR); continue; }
            boolean post = (edgeX && edgeZ) || (edgeX && z == 3) || (edgeZ && (x == 4 && z == 6));
            BlockState s;
            if (post) s = L.defaultBlockState();
            else if (y == 4) s = axis(Blocks.STRIPPED_OAK_LOG, edgeZ ? Direction.Axis.X : Direction.Axis.Z);
            else if (edgeZ && (x == 2 || x == 6) && (y == 2 || y == 3)) s = pane(Direction.Axis.X);
            else if (edgeX && (z == 1 || z == 5) && (y == 2 || y == 3)) s = pane(Direction.Axis.Z);
            else s = P.defaultBlockState();
            d.p(x, y, z, s);
        }
        door(d, 4, 1, 0, Direction.NORTH);
        // upper floor, one block out front and back, on upside-down stairs
        for (int x = 0; x <= 8; x++) for (int z = -1; z <= 7; z++) d.p(x, 5, z, Blocks.SPRUCE_PLANKS);
        for (int x = 0; x <= 8; x += 2) { d.p(x, 4, -1, stair(R, Direction.SOUTH, true)); d.p(x, 4, 7, stair(R, Direction.NORTH, true)); }
        for (int y = 6; y <= 8; y++) for (int x = 0; x <= 8; x++) for (int z = -1; z <= 7; z++) {
            boolean edgeX = x == 0 || x == 8, edgeZ = z == -1 || z == 7;
            if (!edgeX && !edgeZ) { d.p(x, y, z, Blocks.AIR); continue; }
            boolean post = (edgeX && edgeZ) || (edgeZ && x == 4) || (edgeX && z == 3);
            BlockState s;
            if (post) s = F.defaultBlockState();
            else if (y == 8) s = axis(F, edgeZ ? Direction.Axis.X : Direction.Axis.Z);
            else if (edgeZ && (x == 2 || x == 6) && y == 7) s = pane(Direction.Axis.X);
            else if (edgeX && (z == 1 || z == 5) && y == 7) s = pane(Direction.Axis.Z);
            else s = P.defaultBlockState();
            d.p(x, y, z, s);
        }
        // roof: ridge along x, eaves overhanging all round
        for (int k = 0; k <= 5; k++) {
            int y = 9 + k;
            for (int x = -1; x <= 9; x++) {
                int zf = -2 + k, zb = 8 - k;
                if (zf < zb) { d.p(x, y, zf, stair(R, Direction.SOUTH, false)); d.p(x, y, zb, stair(R, Direction.NORTH, false)); }
                else d.p(x, y, zf, Blocks.SPRUCE_SLAB);
                if (k >= 1 && zf < zb && x >= 0 && x <= 8) { d.p(x, y - 1, zf, stair(R, Direction.NORTH, true)); d.p(x, y - 1, zb, stair(R, Direction.SOUTH, true)); }
                if (zf + 1 <= zb - 1) for (int z = zf + 1; z <= zb - 1; z++) {
                    if (x == 0 || x == 8) d.p(x, y, z, (k == 2 && z == 3) ? pane(Direction.Axis.Z) : P.defaultBlockState());
                    else if (x > 0 && x < 8) d.p(x, y, z, Blocks.AIR);
                }
            }
        }
        // inside: tables with stools, barrels, a counter, a ladder up; upstairs beds and a chest
        for (int[] tb : new int[][]{{2, 2}, {6, 2}}) {
            d.p(tb[0], 1, tb[1], Blocks.OAK_FENCE); d.p(tb[0], 2, tb[1], Blocks.OAK_PRESSURE_PLATE);
            d.p(tb[0] - 1, 1, tb[1], stair(Blocks.OAK_STAIRS, Direction.WEST, false)); d.p(tb[0] + 1, 1, tb[1], stair(Blocks.OAK_STAIRS, Direction.EAST, false));
        }
        d.p(1, 1, 5, Blocks.BARREL); d.p(2, 1, 5, Blocks.BARREL); d.p(1, 2, 5, Blocks.BARREL);
        d.p(4, 1, 5, Blocks.SMOKER); d.p(5, 1, 4, Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP)); d.p(6, 1, 4, Blocks.SPRUCE_SLAB.defaultBlockState().setValue(SlabBlock.TYPE, SlabType.TOP));
        d.p(4, 4, 3, hanging());
        for (int y = 1; y <= 5; y++) d.p(7, y, 5, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        bed(d, 1, 6, 0, Direction.SOUTH, blk("red_bed")); bed(d, 3, 6, 0, Direction.SOUTH, blk("brown_bed"));
        d.p(6, 6, 6, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.NORTH));
        d.p(5, 6, 0, Blocks.OAK_FENCE); d.p(5, 7, 0, Blocks.LANTERN);
        // lanterns under the overhang, either side of the door
        d.p(2, 3, -1, hanging()); d.p(6, 3, -1, hanging());
        return d.done(new int[]{0, 0, 8, 6});
    }

    /** A watchtower: a planked shaft with arrow slits, a ladder inside, a lookout deck on top with a bell and a pointed roof. */
    static Tpl watchtower() {
        D d = new D();
        Block P = Blocks.OAK_PLANKS, L = Blocks.OAK_LOG, R = Blocks.SPRUCE_STAIRS;
        for (int x = 0; x <= 4; x++) for (int z = 0; z <= 4; z++) d.p(x, 0, z, P);
        for (int y = 1; y <= 9; y++) for (int x = 0; x <= 4; x++) for (int z = 0; z <= 4; z++) {
            boolean edgeX = x == 0 || x == 4, edgeZ = z == 0 || z == 4;
            if (!edgeX && !edgeZ) { d.p(x, y, z, y == 5 ? P.defaultBlockState() : Blocks.AIR.defaultBlockState()); continue; }
            BlockState s;
            if (edgeX && edgeZ) s = L.defaultBlockState();
            else if ((y == 5 || y == 9)) s = axis(Blocks.STRIPPED_OAK_LOG, edgeZ ? Direction.Axis.X : Direction.Axis.Z);
            else if ((y == 3 || y == 7) && (x == 2 || z == 2)) s = edgeZ ? pane(Direction.Axis.X) : pane(Direction.Axis.Z);
            else s = P.defaultBlockState();
            d.p(x, y, z, s);
        }
        door(d, 2, 1, 0, Direction.NORTH);
        for (int y = 1; y <= 10; y++) d.p(2, y, 3, Blocks.LADDER.defaultBlockState().setValue(LadderBlock.FACING, Direction.NORTH));
        // lookout deck
        for (int x = -1; x <= 5; x++) for (int z = -1; z <= 5; z++) {
            if (x == 2 && z == 3) continue;
            d.p(x, 10, z, Blocks.SPRUCE_PLANKS);
            boolean edge = x == -1 || x == 5 || z == -1 || z == 5;
            boolean corner = (x == -1 || x == 5) && (z == -1 || z == 5);
            if (corner) { d.p(x, 11, z, L); d.p(x, 12, z, L); }
            else if (edge) d.p(x, 11, z, Blocks.OAK_FENCE);
            else { d.p(x, 11, z, Blocks.AIR); d.p(x, 12, z, Blocks.AIR); }
        }
        for (int x = 0; x <= 4; x += 4) for (int z = 0; z <= 4; z += 4) d.p(x, 10, z, L);
        for (int x : new int[]{-1, 5}) { d.p(x, 9, -1, stair(R, x < 0 ? Direction.EAST : Direction.WEST, true)); d.p(x, 9, 5, stair(R, x < 0 ? Direction.EAST : Direction.WEST, true)); }
        // a ceiling and a pointed roof
        for (int x = -1; x <= 5; x++) for (int z = -1; z <= 5; z++) d.p(x, 13, z, Blocks.DARK_OAK_PLANKS);
        for (int k = 0; k <= 3; k++) {
            int lo = -2 + k, hi = 6 - k, y = 13 + k;
            for (int x = lo; x <= hi; x++) for (int z = lo; z <= hi; z++) {
                if (x != lo && x != hi && z != lo && z != hi) continue;
                Direction f = z == lo ? Direction.SOUTH : z == hi ? Direction.NORTH : x == lo ? Direction.EAST : Direction.WEST;
                d.p(x, y, z, stair(R, f, false));
            }
            if (k > 0) for (int x = lo + 1; x <= hi - 1; x++) for (int z = lo + 1; z <= hi - 1; z++) d.p(x, y, z, Blocks.DARK_OAK_PLANKS);
        }
        d.p(2, 17, 2, Blocks.SPRUCE_SLAB); d.p(2, 18, 2, Blocks.SPRUCE_FENCE);
        d.p(2, 12, 2, Blocks.BELL.defaultBlockState().setValue(BellBlock.ATTACHMENT, BellAttachType.CEILING));
        d.p(0, 12, 0, hanging()); d.p(4, 12, 4, hanging());
        d.p(1, 6, 1, Blocks.BARREL); d.p(3, 6, 1, Blocks.CARTOGRAPHY_TABLE); d.p(1, 1, 3, Blocks.BARREL); d.p(3, 4, 1, hanging());
        return d.done(new int[]{0, 0, 4, 4});
    }

    /** A crane house: a little hut with a heavy beam running out from its roof over the canyon, a brace under it, and a
     *  chain with a load hanging from the end. */
    static Tpl crane() {
        D d = new D();
        Block P = Blocks.OAK_PLANKS, L = Blocks.OAK_LOG, R = Blocks.SPRUCE_STAIRS, B = Blocks.DARK_OAK_LOG;
        for (int x = 0; x <= 4; x++) for (int z = 0; z <= 5; z++) d.p(x, 0, z, P);
        for (int y = 1; y <= 3; y++) for (int x = 0; x <= 4; x++) for (int z = 0; z <= 5; z++) {
            boolean edgeX = x == 0 || x == 4, edgeZ = z == 0 || z == 5;
            if (!edgeX && !edgeZ) { d.p(x, y, z, Blocks.AIR); continue; }
            BlockState s;
            if (edgeX && edgeZ) s = L.defaultBlockState();
            else if (y == 3) s = axis(Blocks.STRIPPED_OAK_LOG, edgeZ ? Direction.Axis.X : Direction.Axis.Z);
            else if (edgeX && (z == 2 || z == 3) && y == 2) s = pane(Direction.Axis.Z);
            else s = P.defaultBlockState();
            d.p(x, y, z, s);
        }
        door(d, 2, 1, 0, Direction.NORTH);
        // gable roof, ridge running back toward the wall
        for (int k = 0; k <= 2; k++) {
            int y = 4 + k;
            for (int z = -1; z <= 6; z++) {
                d.p(-1 + k, y, z, stair(R, Direction.EAST, false)); d.p(5 - k, y, z, stair(R, Direction.WEST, false));
                if (z == 0 || z == 5) for (int x = k; x <= 4 - k; x++) d.p(x, y, z, P);
                else for (int x = k; x <= 4 - k; x++) d.p(x, y, z, Blocks.AIR);
            }
        }
        for (int z = -1; z <= 6; z++) d.p(2, 7, z, Blocks.SPRUCE_SLAB);
        // the beam: out over the deck and past its edge, with a brace under it
        for (int z = -9; z <= 6; z++) d.p(2, 7, z, axis(B, Direction.Axis.Z));
        for (int k = 1; k <= 3; k++) { d.p(2, 3 + k, -k, B.defaultBlockState()); d.p(2, 3 + k, -k + 1, k == 1 ? P.defaultBlockState() : stair(Blocks.DARK_OAK_STAIRS, Direction.SOUTH, true)); }
        d.p(2, 8, -9, Blocks.DARK_OAK_FENCE); d.p(2, 8, 6, Blocks.DARK_OAK_FENCE);
        d.p(2, 6, -6, hanging());
        // the chain and its load, hanging past the deck
        Block ch = chain();
        for (int y = 6; y >= -6; y--) d.p(2, y, -9, ch);
        d.p(2, -7, -9, Blocks.BARREL); d.p(2, -8, -9, Blocks.HAY_BLOCK);
        // inside: the winch and stores
        d.p(1, 1, 4, axis(Blocks.STRIPPED_OAK_LOG, Direction.Axis.X)); d.p(2, 1, 4, axis(Blocks.STRIPPED_OAK_LOG, Direction.Axis.X)); d.p(3, 1, 4, Blocks.HAY_BLOCK);
        d.p(1, 1, 1, Blocks.BARREL); d.p(3, 1, 1, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST)); d.p(2, 3, 3, hanging());
        return d.done(new int[]{0, 0, 4, 5});
    }

    // ------------------------------------------------------------------ dev tools
    /** Every template whose id contains the filter, with its size and why it is or is not usable; written to a file. */
    static String listTemplates(String filter) {
        var srv = SERVER;
        if (srv == null) return "no server";
        List<String> lines = new ArrayList<>();
        int ok = 0, all = 0;
        for (Identifier id : srv.getStructureTemplateManager().listTemplates().filter(i -> i.toString().contains(filter)).sorted(Comparator.comparing(Identifier::toString)).toList()) {
            all++;
            Tpl t = get(id.toString()).orElse(null);
            if (t == null) { lines.add(id + "\tunreadable"); continue; }
            if (t.why == null) ok++;
            lines.add(String.format(Locale.ROOT, "%s\t%dx%dx%d\tfoot %dx%d\tlift %d\twood %.0f%%\t%s", id, t.sx, t.sy, t.sz, t.fx1 - t.fx0 + 1, t.fz1 - t.fz0 + 1, t.lift, t.wood * 100, t.why == null ? "OK" : t.why));
        }
        try { java.nio.file.Files.write(srv.getServerDirectory().resolve("terrace_templates.txt"), lines); }
        catch (Exception e) { return "could not write the list: " + e; }
        return ok + " usable of " + all + " templates (terrace_templates.txt)";
    }

    /** For finding steps: the height you stand at in each column around a point (in half blocks above y-4), as a grid. */
    static String heights(net.minecraft.server.level.ServerLevel lv, int x, int y, int z, int r) {
        StringBuilder sb = new StringBuilder("heights around " + x + " " + y + " " + z + " (x across, z down, half blocks above " + (y - 4) + "):\n");
        for (int dz = -r; dz <= r; dz++) {
            for (int dx = -r; dx <= r; dx++) {
                String cell = " .";
                for (int yy = y + 4; yy >= y - 4; yy--) {
                    BlockPos q = new BlockPos(x + dx, yy, z + dz);
                    if (!lv.getBlockState(q).getCollisionShape(lv, q).isEmpty()) continue;
                    BlockPos d = q.below();
                    var sh = lv.getBlockState(d).getCollisionShape(lv, d);
                    if (sh.isEmpty()) continue;
                    double f = d.getY() + sh.max(Direction.Axis.Y);
                    int hv = (int) Math.round((f - (y - 4)) * 2);
                    cell = String.format(Locale.ROOT, "%2d", hv);
                    break;
                }
                sb.append(cell).append(dx == 0 && dz == 0 ? "*" : " ");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /** Builds designs side by side against a block of cliff, for looking at them: x y z, then "all", "own" or ids. */
    static String gallery(net.minecraft.server.level.ServerLevel lv, int x, int y, int z, String wood, List<String> which) {
        Verdon v = VerdonFeatures.verdon(lv);
        if (v == null) return "no Verdon here";
        List<String> list = new ArrayList<>();
        for (String w : which) {
            if (w.equals("own") || w.equals("all")) list.addAll(Arrays.asList(OWN));
            if (w.equals("all")) list.addAll(TEMPLATES);
            if (!w.equals("own") && !w.equals("all")) list.add(w);
        }
        GorgeVillage.Builder b = new GorgeVillage.Builder();
        b.wood = wood;
        StringBuilder r = new StringBuilder();
        int i = 0;
        for (String d : list) {
            int ax = x + i * 28;
            for (int gx = ax - 13; gx <= ax + 13; gx++) for (int gz = z + 2; gz <= z + 10; gz++) for (int gy = y - 22; gy <= y + 26; gy++)
                b.fill(gx, gy, gz, VerdonGorge.stratum(v, gx, gy, gz));
            int[] bal = terrace(b, v, ax, y, z, 0, 1, Verdon.hash(7, i, 3), d);
            r.append(d).append(bal == null ? " (does not fit)" : " @" + ax).append("; ");
            i++;
        }
        GorgeVillage.Plan p = b.done();
        for (var lst : p.byChunk.values()) for (long[] e : lst) {
            BlockPos q = BlockPos.of(e[0]);
            BlockState s = GorgeVillage.PALETTE.get((int) e[1]);
            if (e[2] == 1 && !lv.getBlockState(q).isAir()) continue;
            lv.setBlock(q, s, 2);
        }
        return r.toString();
    }
}
