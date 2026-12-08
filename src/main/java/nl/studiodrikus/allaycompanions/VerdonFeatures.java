package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SnowLayerBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;

/** The peaks along the gorge: bare rock up the slopes (before trees grow), snow on the tops. */
final class VerdonFeatures {
    static void register() {
        add("verdon_river", River.CODEC, GenerationStep.Decoration.LAKES);
        add("verdon_rock", Rock.CODEC, GenerationStep.Decoration.LOCAL_MODIFICATIONS);
        add("verdon_gorge", VerdonGorge.CODEC, GenerationStep.Decoration.VEGETAL_DECORATION);
        add("verdon_flora", VerdonFlora.CODEC, GenerationStep.Decoration.VEGETAL_DECORATION);
        add("verdon_snow", Snow.CODEC, GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        add("verdon_site", Site.CODEC, GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
        add("verdon_village", GorgeVillage.CODEC, GenerationStep.Decoration.TOP_LAYER_MODIFICATION);
    }
    static void add(String name, MapCodec<? extends Feature> codec, GenerationStep.Decoration step) {
        Identifier id = Identifier.fromNamespaceAndPath("allay_companions", name);
        Registry.register(BuiltInRegistries.FEATURE_TYPE, id, codec);
        net.fabricmc.fabric.api.biome.v1.BiomeModifications.addFeature(net.fabricmc.fabric.api.biome.v1.BiomeSelectors.foundInOverworld(), step,
                ResourceKey.create(Registries.PLACED_FEATURE, id));
    }

    static Verdon verdon(WorldGenLevel lv) {
        try { return Verdon.of(lv.getLevel().getChunkSource().randomState()); } catch (Exception e) { return null; }
    }
    static double n2(Verdon v, int x, int z, double sc) { return v.noise3(x / sc, 11.7, z / sc); }

    static boolean soil(BlockState s) {
        return s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.DIRT) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.ROOTED_DIRT)
                || s.is(Blocks.SAND) || s.is(Blocks.RED_SAND) || s.is(Blocks.MUD) || s.is(Blocks.SNOW_BLOCK);
    }

    /** The river in the gorge: water up to sea level (so it joins the water at both ends), a gravel bed. */
    record River() implements Feature {
        static final MapCodec<River> CODEC = MapCodec.unit(new River());
        @Override public MapCodec<? extends Feature> codec() { return CODEC; }
        @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
            Verdon v = verdon(lv);
            if (v == null) return false;
            int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
            boolean any = false;
            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
            for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                Object[] g = v.gorgeNear(x, z);
                if (g == null) continue;
                Verdon.Massif m = (Verdon.Massif) g[0]; double[] nq = (double[]) g[1];
                if (nq[0] > v.halfAt(m, nq, x, z, v.sea) + 4) continue;
                int bed = Integer.MIN_VALUE;
                for (int y = v.floor - 3; y < v.sea; y++) {
                    q.set(x, y, z);
                    BlockState st = lv.getBlockState(q);
                    if (st.isAir()) { lv.setBlock(q, Blocks.WATER.defaultBlockState(), 2); any = true; if (bed == Integer.MIN_VALUE) bed = y - 1; }
                }
                if (bed != Integer.MIN_VALUE) {
                    q.set(x, bed, z);
                    BlockState st = lv.getBlockState(q);
                    if (soil(st) || st.is(Blocks.STONE)) lv.setBlock(q, n2(v, x, z, 5) > 0.25 ? Blocks.SAND.defaultBlockState() : Blocks.GRAVEL.defaultBlockState(), 2);
                }
            }
            return any;
        }
    }

    record Rock() implements Feature {
        static final MapCodec<Rock> CODEC = MapCodec.unit(new Rock());
        @Override public MapCodec<? extends Feature> codec() { return CODEC; }
        @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
            Verdon v = verdon(lv);
            if (v == null) return false;
            int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
            if (v.peakFactor(x0 + 8, z0 + 8) < 0.2 && v.peakFactor(x0, z0) < 0.2 && v.peakFactor(x0 + 15, z0 + 15) < 0.2) return false;
            boolean any = false;
            for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                double f = v.peakFactor(x, z) + 0.12 * n2(v, x, z, 9);
                if (f < 0.3) continue;
                int top = lv.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z) - 1;
                for (int k = 0; k < 4; k++) {
                    BlockPos q = new BlockPos(x, top - k, z);
                    BlockState was = lv.getBlockState(q);
                    if (!soil(was) && !was.getBlock().getDescriptionId().contains("terracotta")) continue;
                    double m = n2(v, x * 3 + k * 7, z * 3, 6);
                    BlockState st = m > 0.35 ? Blocks.CALCITE.defaultBlockState() : m < -0.4 ? Blocks.ANDESITE.defaultBlockState()
                            : (k == 0 && m > 0.2 && f < 0.5) ? Blocks.GRAVEL.defaultBlockState() : Blocks.STONE.defaultBlockState();
                    lv.setBlock(q, st, 2); any = true;
                }
                BlockPos above = new BlockPos(x, top + 1, z);
                if (!lv.getBlockState(above).isAir() && !lv.getBlockState(above).isSolid()) lv.setBlock(above, Blocks.AIR.defaultBlockState(), 2);
            }
            return any;
        }
    }

    /** The quest site (lair, ledge, nest), built chunk by chunk: each chunk builds the part of it that lies inside. */
    record Site() implements Feature {
        static final MapCodec<Site> CODEC = MapCodec.unit(new Site());
        @Override public MapCodec<? extends Feature> codec() { return CODEC; }
        @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
            Verdon v = verdon(lv);
            if (v == null) return false;
            int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
            int ix = Math.floorDiv(x0, v.cellSize()), iz = Math.floorDiv(z0, v.cellSize());
            boolean any = false;
            for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
                Verdon.Massif m = v.cell(ix + a, iz + b);
                if (m == Verdon.NONE || m.peaks.length == 0) continue;
                double mx = (m.sx + m.peaks[0][0]) / 2, mz = (m.sz + m.peaks[0][1]) / 2;
                if (Math.abs(mx - x0) > 220 || Math.abs(mz - z0) > 220) continue;
                GorgeStructure.Piece p = GorgeStructure.piece(v, m, lv.getMinY(), lv.getMaxY());
                net.minecraft.world.level.levelgen.structure.BoundingBox cb = new net.minecraft.world.level.levelgen.structure.BoundingBox(x0, lv.getMinY(), z0, x0 + 15, lv.getMaxY(), z0 + 15);
                if (!p.getBoundingBox().intersects(cb)) continue;
                p.postProcess(lv, null, gen, r, cb, new net.minecraft.world.level.ChunkPos(x0 >> 4, z0 >> 4), origin);
                any = true;
            }
            return any;
        }
    }

    record Snow() implements Feature {
        static final MapCodec<Snow> CODEC = MapCodec.unit(new Snow());
        @Override public MapCodec<? extends Feature> codec() { return CODEC; }
        @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
            Verdon v = verdon(lv);
            if (v == null) return false;
            int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
            if (v.peakFactor(x0 + 8, z0 + 8) < 0.4 && v.peakFactor(x0, z0) < 0.4 && v.peakFactor(x0 + 15, z0 + 15) < 0.4) return false;
            boolean any = false;
            for (int x = x0; x < x0 + 16; x++) for (int z = z0; z < z0 + 16; z++) {
                double f = v.peakFactor(x, z) + 0.1 * n2(v, x, z, 7) + 0.05 * n2(v, x, z, 2.5);
                if (f < 0.55) continue;
                int top = lv.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z) - 1;
                BlockPos q = new BlockPos(x, top, z), above = q.above();
                BlockState s = lv.getBlockState(q);
                if (!s.isSolid() || !lv.getBlockState(above).isAir()) continue;
                if (f > 0.66 && (s.is(Blocks.STONE) || s.is(Blocks.ANDESITE) || s.is(Blocks.CALCITE) || s.is(Blocks.GRAVEL) || soil(s)))
                    lv.setBlock(q, Blocks.SNOW_BLOCK.defaultBlockState(), 2);
                int layers = Math.max(1, Math.min(4, (int) Math.round((f - 0.55) * 14)));
                lv.setBlock(above, Blocks.SNOW.defaultBlockState().setValue(SnowLayerBlock.LAYERS, layers), 2);
                any = true;
            }
            return any;
        }
    }
}
