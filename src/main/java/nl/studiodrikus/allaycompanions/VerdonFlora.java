package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.TreeFeatures;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/**
 * The green of the gorge, as in the original Verdon gorge: grass and moss on the massif, oak, birch and
 * azalea low down, spruce and pine higher up, ferns, berries and flowers, vines and bushes on the walls. The climate is
 * the Verdon gorge biome (green grass and leaves), in the gorge and on the massif; the snowy tops keep their own.
 * Fades out with the lift towards the land around, so it blends into the biomes there.
 */
record VerdonFlora() implements Feature {
    static final MapCodec<VerdonFlora> CODEC = MapCodec.unit(new VerdonFlora());
    static final ResourceKey<Biome> BIOME = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("allay_companions", "verdon_gorge"));
    @Override public MapCodec<? extends Feature> codec() { return CODEC; }

    static double sstep(double e0, double e1, double v) { return Verdon.sstep(e0, e1, v); }

    /** How much this spot belongs to the massif: 0 outside, 1 on the plateau. */
    static double lift(Verdon v, int x, int z) {
        int ix = Math.floorDiv(x, v.cellSize()), iz = Math.floorDiv(z, v.cellSize());
        double f = 0;
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Verdon.Massif m = v.cell(ix + a, iz + b);
            if (m == Verdon.NONE || m.H <= 0) continue;
            f = Math.max(f, Math.min(1, v.liftAt(m, x, z) / m.H));
        }
        return f;
    }
    static boolean ground(BlockState s) {
        return VerdonFeatures.soil(s) || s.is(Blocks.GRAVEL) || s.getBlock().getDescriptionId().contains("terracotta")
                || s.is(Blocks.SANDSTONE) || s.is(Blocks.RED_SANDSTONE) || s.is(Blocks.STONE) || s.is(Blocks.GRANITE);
    }
    static boolean rock(BlockState s) {
        return s.is(Blocks.STONE) || s.is(Blocks.CALCITE) || s.is(Blocks.ANDESITE) || s.is(Blocks.DIORITE) || s.is(Blocks.GRANITE) || s.is(Blocks.TUFF)
                || s.is(Blocks.DEEPSLATE) || s.getBlock().getDescriptionId().contains("terracotta") || s.is(Blocks.SANDSTONE);
    }
    static BlockState leaves(Block b) { return b.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true); }
    /** Inside a canyon of the new style: its walls are already dressed by VerdonGorge. */
    static boolean inNewCanyon(Verdon v, int x, int z, int y) {
        Object[] g = v.gorgeNear(x, z);
        if (g == null) return false;
        Verdon.Massif m = (Verdon.Massif) g[0];
        return m.style >= 2 && ((double[]) g[1])[0] < v.halfAt(m, (double[]) g[1], x, z, y) + 8;
    }

    @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
        Verdon v = VerdonFeatures.verdon(lv);
        if (v == null) return false;
        int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
        double[][] w = new double[16][16]; boolean any = false;
        double c00 = lift(v, x0, z0), c11 = lift(v, x0 + 15, z0 + 15), c01 = lift(v, x0, z0 + 15), c10 = lift(v, x0 + 15, z0);
        Object[] gc = v.gorgeNear(x0 + 8, z0 + 8);
        if (Math.max(Math.max(c00, c11), Math.max(c01, c10)) < 0.08 && gc == null) return false;
        double mask = v.liftMask(x0 + 8, z0 + 8);
        // ---- how green each column is, and the height field (with a border for slopes)
        int[][] h = new int[18][18];
        for (int a = 0; a < 18; a++) for (int b = 0; b < 18; b++) h[a][b] = lv.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x0 - 1 + a, z0 - 1 + b) - 1;
        for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) {
            double fx = a / 15.0, fz = b / 15.0;
            double l = (c00 * (1 - fx) * (1 - fz) + c10 * fx * (1 - fz) + c01 * (1 - fx) * fz + c11 * fx * fz) * mask;
            int x = x0 + a, z = z0 + b;
            double g = 0;
            Object[] gn = v.gorgeNear(x, z);
            if (gn != null) { double[] q = (double[]) gn[1]; g = 1 - sstep(10, 60, q[0] - v.halfAt((Verdon.Massif) gn[0], q, x, z, h[a + 1][b + 1])); }
            double pf = v.peakFactor(x, z);
            double d = Math.max(sstep(0.08, 0.45, l), g) * (1 - sstep(0.32, 0.5, pf + 0.08 * VerdonFeatures.n2(v, x, z, 11)));
            w[a][b] = d * (0.8 + 0.4 * VerdonFeatures.n2(v, x, z, 23));                 // groves and clearings
            if (w[a][b] > 0.05 || pf >= 0.15) any = true;
        }
        if (!any) return false;
        BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
        // ---- ground and small plants
        for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) {
            double d = w[a][b];
            int x = x0 + a, z = z0 + b, y = h[a + 1][b + 1];
            double pfc = v.peakFactor(x, z);
            if (d <= 0.05 && pfc < 0.15) continue;
            int slope = 0;
            for (int[] o : new int[][]{{0, 1}, {2, 1}, {1, 0}, {1, 2}}) slope = Math.max(slope, Math.abs(h[a + o[0]][b + o[1]] - y));
            q.set(x, y, z);
            BlockState s = lv.getBlockState(q);
            if (!s.getFluidState().isEmpty() || y <= v.sea) continue;
            double hn = VerdonFeatures.n2(v, x * 2, z * 2, 7), pick = r.nextDouble();
            boolean bare = s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.ROOTED_DIRT) || s.is(Blocks.MUD) || s.is(Blocks.DIRT_PATH) || s.getBlock().getDescriptionId().contains("terracotta") || ((s.is(Blocks.SAND) || s.is(Blocks.RED_SAND)) && y > v.sea + 4 && d > 0.35);
            if (bare && d > 0.15 && slope > 2 && lv.getBlockState(q.above()).isAir()) { lv.setBlock(q, Blocks.GRASS_BLOCK.defaultBlockState(), 2); continue; }
            if (slope <= 2 && ground(s) && (bare || pick < 0.35 + 0.9 * d)) {
                boolean moss = hn > 0.42 && y > 120;
                lv.setBlock(q, (moss ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
                for (int k = 1; k <= 2; k++) { BlockPos dq = q.below(k); if (ground(lv.getBlockState(dq)) && !lv.getBlockState(dq).is(Blocks.STONE)) lv.setBlock(dq, Blocks.DIRT.defaultBlockState(), 2); }
                BlockPos up = q.above();
                if (!lv.getBlockState(up).isAir()) continue;
                double p = r.nextDouble();
                BlockState plant = null;
                if (moss) plant = p < 0.55 ? Blocks.MOSS_CARPET.defaultBlockState() : null;
                else if (p < 0.34 * d) plant = Blocks.SHORT_GRASS.defaultBlockState();
                else if (p < 0.42 * d) plant = Blocks.FERN.defaultBlockState();
                else if (p < 0.45 * d) plant = Blocks.BUSH.defaultBlockState();
                else if (p < 0.465 * d) plant = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
                else if (p < 0.49 * d) {
                    Block[] fl = {Blocks.POPPY, Blocks.CORNFLOWER, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.DANDELION, Blocks.ALLIUM};
                    plant = fl[Math.floorMod((int) (hn * 1000) + (x >> 3) * 7 + (z >> 3) * 13, fl.length)].defaultBlockState();
                }
                if (plant != null && plant.canSurvive(lv, up)) lv.setBlock(up, plant, 2);
            } else if (slope >= 3 && rock(s) && (d > 0.2 || pfc >= 0.15) && !inNewCanyon(v, x, z, y)) {
                // the walls: limestone as in the original gorge (stone with pale calcite and diorite bands, some andesite),
                // over the whole face that shows, not the badlands' coloured clay
                int low = y;
                for (int[] o : new int[][]{{0, 1}, {2, 1}, {1, 0}, {1, 2}}) low = Math.min(low, h[a + o[0]][b + o[1]]);
                for (int yy = y; yy >= Math.max(low - 2, v.floor - 4); yy--) {
                    BlockPos wq = new BlockPos(x, yy, z);
                    BlockState ws = lv.getBlockState(wq);
                    if (!rock(ws) || ws.is(Blocks.CALCITE) || ws.is(Blocks.DIORITE)) continue;
                    double band = v.noise3((x + z) / 40.0, yy / 2.6, (x - z) / 40.0) + 0.25 * v.noise3(x / 4.0, yy / 3.0, z / 4.0);
                    BlockState nb = band > 0.34 ? Blocks.CALCITE.defaultBlockState() : band < -0.42 ? Blocks.DIORITE.defaultBlockState()
                            : band < -0.3 ? Blocks.ANDESITE.defaultBlockState() : Blocks.STONE.defaultBlockState();
                    if (!ws.is(nb.getBlock())) lv.setBlock(wq, nb, 2);
                    if (yy < y && r.nextDouble() < 0.012 * d) {                          // a tuft of moss on the face
                        for (Direction dd : Direction.Plane.HORIZONTAL) { BlockPos mp = wq.relative(dd); if (lv.getBlockState(mp).isAir() && lv.getBlockState(mp.below()).isAir()) { lv.setBlock(wq, Blocks.MOSS_BLOCK.defaultBlockState(), 2); break; } }
                    }
                }
                s = lv.getBlockState(q);
                if (slope <= 6 && d > 0.2 && r.nextDouble() < 0.06 * d && lv.getBlockState(q.above()).isAir()) {
                    Block lb = r.nextFloat() < 0.4 ? Blocks.AZALEA_LEAVES : r.nextFloat() < 0.3 ? Blocks.FLOWERING_AZALEA_LEAVES : Blocks.OAK_LEAVES;
                    lv.setBlock(q.above(), leaves(lb), 2);
                    if (r.nextBoolean()) for (Direction dd : Direction.Plane.HORIZONTAL) if (r.nextFloat() < 0.35 && lv.getBlockState(q.above().relative(dd)).isAir()) lv.setBlock(q.above().relative(dd), leaves(lb), 2);
                }
                // vines: on the lower neighbour's side of this face
                if (r.nextDouble() < 0.16 * d) for (int[] o : new int[][]{{0, 1, 0}, {2, 1, 1}, {1, 0, 2}, {1, 2, 3}}) {
                    int ny = h[a + o[0]][b + o[1]];
                    if (y - ny < 4) continue;
                    int nx = x - 1 + o[0], nz = z - 1 + o[1];
                    Direction face = switch (o[2]) { case 0 -> Direction.EAST; case 1 -> Direction.WEST; case 2 -> Direction.SOUTH; default -> Direction.NORTH; };
                    int len = 3 + r.nextInt(Math.min(14, y - ny - 1));
                    for (int k = 0; k < len; k++) {
                        BlockPos vp = new BlockPos(nx, y - k, nz);
                        if (!lv.getBlockState(vp).isAir() || !lv.getBlockState(vp.relative(face)).isFaceSturdy(lv, vp.relative(face), face.getOpposite())) break;
                        lv.setBlock(vp, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(face), true), 2);
                    }
                    break;
                }
            }
        }
        // ---- trees, by height: oak, birch and azalea low down, spruce and pine up high
        var trees = lv.registryAccess().lookupOrThrow(Registries.FEATURE);
        double dc = w[8][8];
        int n = (int) Math.round(dc * 7 * (0.6 + 0.8 * Math.max(0, VerdonFeatures.n2(v, x0, z0, 70) + 0.5)));
        for (int t = 0; t < n; t++) {
            int a = 1 + r.nextInt(14), b = 1 + r.nextInt(14);
            if (r.nextDouble() > w[a][b]) continue;
            int x = x0 + a, z = z0 + b, y = h[a + 1][b + 1];
            int slope = 0;
            for (int[] o : new int[][]{{0, 1}, {2, 1}, {1, 0}, {1, 2}}) slope = Math.max(slope, Math.abs(h[a + o[0]][b + o[1]] - y));
            if (slope > 2 || y <= v.sea + 1) continue;
            BlockPos ground = new BlockPos(x, y, z);
            BlockState gs = lv.getBlockState(ground);
            if (!gs.is(Blocks.GRASS_BLOCK) && !gs.is(Blocks.MOSS_BLOCK) && !gs.is(Blocks.DIRT) && !gs.is(Blocks.COARSE_DIRT)) continue;
            double pf = v.peakFactor(x, z), u = r.nextDouble();
            ResourceKey<Feature> k;
            if (y > 175 || pf > 0.22) k = u < 0.6 ? TreeFeatures.SPRUCE : TreeFeatures.PINE;
            else if (y > 130) k = u < 0.35 ? TreeFeatures.OAK : u < 0.55 ? TreeFeatures.SPRUCE : u < 0.75 ? TreeFeatures.BIRCH : u < 0.9 ? TreeFeatures.AZALEA_TREE : TreeFeatures.FANCY_OAK;
            else k = u < 0.45 ? TreeFeatures.OAK : u < 0.65 ? TreeFeatures.FANCY_OAK : u < 0.82 ? TreeFeatures.BIRCH : TreeFeatures.AZALEA_TREE;
            var hf = trees.get(k);
            if (hf.isEmpty()) continue;
            BlockState was = lv.getBlockState(ground.above());
            if (!was.isAir() && !was.canBeReplaced()) continue;
            if (!was.isAir()) lv.setBlock(ground.above(), Blocks.AIR.defaultBlockState(), 2);
            if (gs.is(Blocks.MOSS_BLOCK) || gs.is(Blocks.COARSE_DIRT)) lv.setBlock(ground, Blocks.GRASS_BLOCK.defaultBlockState(), 2);
            try { hf.get().value().place(lv, gen, r, ground.above()); } catch (Exception e) { /* a tree that does not fit */ }
        }
        // ---- the climate: the gorge biome (green grass and leaves, its own animals) where it is green
        try {
            Holder<Biome> bio = lv.registryAccess().lookupOrThrow(Registries.BIOME).get(BIOME).orElse(null);
            ChunkAccess ch = lv.getChunk(x0 >> 4, z0 >> 4);
            if (bio != null) for (int qa = 0; qa < 4; qa++) for (int qb = 0; qb < 4; qb++) {
                if (w[qa * 4 + 2][qb * 4 + 2] < 0.28) continue;
                int top = h[qa * 4 + 3][qb * 4 + 3];
                for (int si = 0; si < ch.getSections().length; si++) {
                    LevelChunkSection sec = ch.getSections()[si];
                    int sy = (ch.getMinSectionY() + si) << 4;
                    if (sy + 16 < v.floor - 16 || sy > top + 24) continue;
                    if (sec.getBiomes() instanceof PalettedContainer<Holder<Biome>> pc)
                        for (int qy = 0; qy < 4; qy++) pc.getAndSetUnchecked(qa, qy, qb, bio);
                }
            }
        } catch (Exception e) { AllayCompanions.LOG.debug("Allay Companions: gorge biome not set", e); }
        return true;
    }
}
