package nl.studiodrikus.allaycompanions;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.material.Fluids;

/**
 * The inside of the canyons planned since 1.1 (style 2), modelled on a hand-made limestone gorge and on the
 * Torrente Torno: layered pale limestone walls (no ore showing), wet green streaks, ivy hanging down the faces, moss and
 * grass on every ledge, bushes spilling over the edges, mossy boulders and deep green pools in the river, springs that
 * fall from the walls, and water instead of lava wherever the rock opens. Canyons of the first style are left alone.
 */
record VerdonGorge() implements Feature {
    static final MapCodec<VerdonGorge> CODEC = MapCodec.unit(new VerdonGorge());
    @Override public MapCodec<? extends Feature> codec() { return CODEC; }

    static final Block WHITE_CLAY = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("white_terracotta"));
    static final Direction[] H4 = {Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};

    static boolean wallRock(BlockState s) {
        if (VerdonFlora.rock(s) || s.is(Blocks.CALCITE) || s.is(Blocks.SMOOTH_STONE) || s.is(WHITE_CLAY)) return true;
        if (s.is(Blocks.DRIPSTONE_BLOCK) || s.is(Blocks.PACKED_ICE) || s.is(Blocks.ICE) || s.is(Blocks.BLUE_ICE) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.POWDER_SNOW)
                || s.is(Blocks.COBBLESTONE) || s.is(Blocks.SMOOTH_BASALT) || s.is(Blocks.AMETHYST_BLOCK) || s.is(Blocks.BUDDING_AMETHYST)) return true;
        String id = s.getBlock().getDescriptionId();
        if (id.endsWith("_ore") || id.contains("limestone") || id.contains("marble")) return true;
        // any other natural rock the world put here (sulfur, cinnabar, blackstone, basalt, clay, sandstone of other biomes...):
        // a plain full block that is not made by hand
        if (!s.isSolidRender() || s.hasBlockEntity() || VerdonFeatures.soil(s)) return false;
        for (String made : new String[]{"brick", "plank", "log", "wood", "glass", "wool", "tile", "polished", "chiseled", "cut_", "smooth_quartz", "concrete", "lamp", "leaves", "hay", "bookshelf", "_block_of", "copper"})
            if (id.contains(made)) return false;
        return true;
    }
    static boolean plantLike(BlockState s) {
        return s.isAir() || s.is(Blocks.SNOW) || s.is(Blocks.POINTED_DRIPSTONE) || s.is(Blocks.SHORT_GRASS) || s.is(Blocks.FERN) || s.is(Blocks.GLOW_LICHEN);
    }
    static BlockState leaves(Block b) { return b.defaultBlockState().setValue(LeavesBlock.PERSISTENT, true); }

    static Block blk(String id) { return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(id)); }
    static final Block RED_CLAY = blk("red_terracotta"), ORANGE_CLAY = blk("orange_terracotta"), YELLOW_CLAY = blk("yellow_terracotta"), BROWN_CLAY = blk("brown_terracotta"), PLAIN_CLAY = blk("terracotta");

    /** The rock of the walls, after the canyon's rock (see Verdon.rockFor). */
    static BlockState stratum(Verdon v, int x, int y, int z) { return stratum(v, v.rockAt(x, z), x, y, z); }
    static boolean dry(int rock) { return rock == Verdon.RED_ROCK || rock == Verdon.SANDSTONE; }
    static BlockState stratum(Verdon v, int rock, int x, int y, int z) {
        if (rock == Verdon.LIMESTONE) return limestone(v, x, y, z);
        double band = v.noise3((x + z) / 40.0, y / 2.6, (x - z) / 40.0) + 0.1 * v.noise3(x / 9.0, y / 4.0, z / 9.0);
        double bedLine = (y + 3 * v.noise3(x / 30.0, 1.7, z / 30.0)) % 7.0;
        if (bedLine < 0) bedLine += 7;
        if (rock == Verdon.RED_ROCK) {                                  // red rock: bands of red, orange and brown clay with sandstone ledges
            if (bedLine < 0.8 && band > -0.15) return Blocks.SMOOTH_RED_SANDSTONE.defaultBlockState();
            if (band > 0.32) return WHITE_CLAY.defaultBlockState();
            if (band > 0.12) return ORANGE_CLAY.defaultBlockState();
            if (band < -0.40) return BROWN_CLAY.defaultBlockState();
            if (band < -0.22) return Blocks.RED_SANDSTONE.defaultBlockState();
            return RED_CLAY.defaultBlockState();
        }
        if (rock == Verdon.SANDSTONE) {                                 // sandstone: pale slot canyon walls with yellow and white beds
            if (bedLine < 0.8) return Blocks.SMOOTH_SANDSTONE.defaultBlockState();
            if (band > 0.34) return WHITE_CLAY.defaultBlockState();
            if (band > 0.18) return YELLOW_CLAY.defaultBlockState();
            if (band < -0.42) return PLAIN_CLAY.defaultBlockState();
            return Blocks.SANDSTONE.defaultBlockState();
        }
        // granite: pink granite and grey stone, dark tuff in the lower beds
        if (bedLine < 0.7 && band > 0.0) return Blocks.TUFF.defaultBlockState();
        if (band > 0.25) return Blocks.GRANITE.defaultBlockState();
        if (band < -0.40) return Blocks.ANDESITE.defaultBlockState();
        if (band < -0.25 && y < v.sea + 25) return Blocks.TUFF.defaultBlockState();
        return Blocks.STONE.defaultBlockState();
    }
    /** The limestone of the walls: pale beds of calcite and white clay between grey stone, as in the original gorge. */
    static BlockState limestone(Verdon v, int x, int y, int z) {
        double band = v.noise3((x + z) / 40.0, y / 2.6, (x - z) / 40.0) + 0.1 * v.noise3(x / 9.0, y / 4.0, z / 9.0);
        double bedLine = (y + 3 * v.noise3(x / 30.0, 1.7, z / 30.0)) % 9.0;
        if (bedLine < 0) bedLine += 9;
        if (bedLine < 0.9 && band > -0.1) return Blocks.SMOOTH_STONE.defaultBlockState();
        if (band > 0.30) return Blocks.CALCITE.defaultBlockState();
        if (band > 0.17) return WHITE_CLAY.defaultBlockState();
        if (band < -0.46) return Blocks.DIORITE.defaultBlockState();
        if (band < -0.36) return Blocks.ANDESITE.defaultBlockState();
        return Blocks.STONE.defaultBlockState();
    }

    @Override public boolean place(WorldGenLevel lv, ChunkGenerator gen, RandomSource r, BlockPos origin) {
        Verdon v = VerdonFeatures.verdon(lv);
        if (v == null) return false;
        int x0 = origin.getX() & ~15, z0 = origin.getZ() & ~15;
        Object[] probe = null;
        for (int[] c : new int[][]{{0, 0}, {15, 0}, {0, 15}, {15, 15}, {8, 8}}) { probe = v.gorgeNear(x0 + c[0], z0 + c[1]); if (probe != null) break; }
        if (probe == null) return false;
        boolean any = false;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos(), n = new BlockPos.MutableBlockPos();
        for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) {
            int x = x0 + a, z = z0 + b;
            Object[] g = v.gorgeNear(x, z);
            if (g == null) continue;
            Verdon.Massif m = (Verdon.Massif) g[0];
            if (m.style < 2) continue;
            final int rock = m.rock; final boolean dry = dry(rock);
            double[] q = (double[]) g[1];
            int top = lv.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x, z);
            // ---- the water level: every opening below the river's surface near the canyon (caves, undercuts, pockets) is full,
            // so nothing drains, nothing hangs and the river is level all the way to the sea
            // Around that, a ring of rock closes every cave that runs on, and rock under the flooded zone closes what lies below:
            // water never stands next to air below the river's surface, so there are no walls of water and nothing drains away.
            double reach = v.halfAt(m, q, x, z, v.sea) + 30;
            if (q[0] < reach + 6) {
                boolean ring = q[0] >= reach;
                for (int y = v.floor - 20; y < v.sea; y++) {
                    BlockState w = lv.getBlockState(p.set(x, y, z));
                    boolean open = w.isAir() || !w.getFluidState().isEmpty() || w.canBeReplaced();
                    if (!open) continue;
                    if (ring || y < v.floor - 14) {
                        // only caves are closed: water that was already there (the sea or lake the river runs into) stays open
                        if (w.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) continue;
                        lv.setBlock(p, stratum(v, rock, x, y, z), 2);
                    } else if (!(w.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && w.getFluidState().isSource())) {
                        lv.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
                    } else continue;
                    any = true;
                }
            }
            if (q[0] > v.halfAt(m, q, x, z, top) + 6) continue;                 // outside the canyon (its rock only needed the water work above)
            double green = (0.6 + 0.4 * v.noise3(x / 30.0, 4.4, z / 30.0)) * (dry ? 0.35 : 1);   // greener and barer stretches (dry rock: barer)
            double streak = v.noise3(x / 5.5, 9.1, z / 5.5) + 0.35 * v.noise3(x / 2.0, 3.3, z / 2.0);   // where water seeps down: vertical green streaks
            for (int y = v.floor - 3; y <= top; y++) {
                p.set(x, y, z);
                BlockState s = lv.getBlockState(p);
                // ---- no lava in the canyon (and no stray water above the river either): lava becomes rock, and water
                // above the river's level that is not one of the planned springs is sealed, so the water level is always right
                if (s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) || (y >= v.sea && s.getFluidState().is(net.minecraft.tags.FluidTags.WATER) && s.getFluidState().isSource())) {
                    lv.setBlock(p, s.getFluidState().is(net.minecraft.tags.FluidTags.LAVA) || !lv.getBlockState(p.above()).isAir() ? stratum(v, rock, x, y, z) : Blocks.AIR.defaultBlockState(), 2);
                    any = true; continue;
                }
                if (s.is(Blocks.SNOW) || s.is(Blocks.POINTED_DRIPSTONE)) { lv.setBlock(p, Blocks.AIR.defaultBlockState(), 2); continue; }
                if (!wallRock(s) && !VerdonFeatures.soil(s) && !s.is(Blocks.GRAVEL)) continue;
                boolean loose = VerdonFeatures.soil(s) || s.is(Blocks.GRAVEL);
                // which faces are open
                boolean upOpen = plantLike(lv.getBlockState(n.set(x, y + 1, z))) && !lv.getBlockState(n).getFluidState().is(net.minecraft.tags.FluidTags.WATER);
                boolean downOpen = lv.getBlockState(n.set(x, y - 1, z)).isAir();
                Direction side = null;
                for (Direction d : H4) { if (lv.getBlockState(n.set(x + d.getStepX(), y, z + d.getStepZ())).isAir()) { side = d; break; } }
                if (!upOpen && side == null && !downOpen) continue;
                any = true;
                if (y <= v.sea) {                                                  // the river bed and the water's edge
                    if (wallRock(s) && !s.is(Blocks.GRAVEL)) lv.setBlock(p, !dry && r.nextFloat() < 0.35 ? Blocks.MOSSY_COBBLESTONE.defaultBlockState() : stratum(v, rock, x, y, z), 2);
                    continue;
                }
                if (loose && side != null && y > v.sea) {
                    // soil or sand on the edge of a step: a mossy top, rock below it, never a brown side
                    lv.setBlock(p, upOpen && !dry ? Blocks.MOSS_BLOCK.defaultBlockState() : stratum(v, rock, x, y, z), 2);
                    if (upOpen && !dry && lv.getBlockState(p.above()).isAir() && r.nextFloat() < 0.4) lv.setBlock(p.above(), Blocks.MOSS_CARPET.defaultBlockState(), 2);
                    continue;
                }
                if (upOpen) {
                    // ---- a ledge or bench: soil, moss and plants on flat ground; the edges of the steps stay rock (no dirt
                    // showing on the sides), with moss and bushes hanging over them
                    boolean edge = side != null;
                    if (edge) {
                        if (wallRock(s)) lv.setBlock(p, stratum(v, rock, x, y, z), 2);
                        BlockPos up = p.above();
                        double k = r.nextDouble();
                        if (k < 0.10 * green + 0.05) {
                            Block lb = r.nextFloat() < 0.45 ? Blocks.OAK_LEAVES : r.nextFloat() < 0.5 ? Blocks.AZALEA_LEAVES : Blocks.FLOWERING_AZALEA_LEAVES;
                            lv.setBlock(up, leaves(lb), 2);
                            for (int t = 0; t < 3; t++) {
                                BlockPos o = up.relative(side).below(t);
                                if (!lv.getBlockState(o).isAir() || (t > 0 && r.nextFloat() < 0.4)) break;
                                lv.setBlock(o, leaves(lb), 2);
                            }
                        } else if (k < 0.45 && lv.getBlockState(up).isAir()) lv.setBlock(up, Blocks.MOSS_CARPET.defaultBlockState(), 2);
                        if (r.nextDouble() < 0.5 * green) {
                            n.set(x + side.getStepX(), y, z + side.getStepZ());
                            if (lv.getBlockState(n).isAir()) lv.setBlock(n, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(side.getOpposite()), true), 2);
                        }
                        continue;
                    }
                    double pick = r.nextDouble();
                    if (pick < 0.85 * green + 0.1) {
                        boolean moss = v.noise3(x / 7.0, y / 7.0, z / 7.0) > 0.25 || streak > 0.55;
                        lv.setBlock(p, (moss ? Blocks.MOSS_BLOCK : Blocks.GRASS_BLOCK).defaultBlockState(), 2);
                        BlockPos below = p.below();
                        if (wallRock(lv.getBlockState(below))) lv.setBlock(below, (r.nextFloat() < 0.3 ? Blocks.ROOTED_DIRT : Blocks.DIRT).defaultBlockState(), 2);
                        BlockPos up = p.above();
                        if (!lv.getBlockState(up).isAir()) lv.setBlock(up, Blocks.AIR.defaultBlockState(), 2);
                        double k = r.nextDouble();
                        BlockState plant = null;
                        if (edge && k < 0.16) {
                            // bushes spilling over the edge
                            Block lb = r.nextFloat() < 0.45 ? Blocks.OAK_LEAVES : r.nextFloat() < 0.5 ? Blocks.AZALEA_LEAVES : Blocks.FLOWERING_AZALEA_LEAVES;
                            lv.setBlock(up, leaves(lb), 2);
                            for (int t = 0; t < 3; t++) {
                                BlockPos o = up.relative(side).below(t);
                                if (!lv.getBlockState(o).isAir()) break;
                                if (t > 0 && r.nextFloat() < 0.4) break;
                                lv.setBlock(o, leaves(lb), 2);
                            }
                            continue;
                        }
                        if (moss) plant = k < 0.5 ? Blocks.MOSS_CARPET.defaultBlockState() : k < 0.62 ? Blocks.FERN.defaultBlockState() : null;
                        else if (k < 0.34) plant = Blocks.SHORT_GRASS.defaultBlockState();
                        else if (k < 0.45) plant = Blocks.FERN.defaultBlockState();
                        else if (k < 0.50) plant = Blocks.BUSH.defaultBlockState();
                        else if (k < 0.54) plant = Blocks.LEAF_LITTER.defaultBlockState();
                        else if (k < 0.56) plant = Blocks.AZALEA.defaultBlockState();
                        else if (k < 0.575) plant = Blocks.SWEET_BERRY_BUSH.defaultBlockState();
                        else if (k < 0.6) {
                            Block[] fl = {Blocks.POPPY, Blocks.CORNFLOWER, Blocks.AZURE_BLUET, Blocks.OXEYE_DAISY, Blocks.DANDELION, Blocks.LILY_OF_THE_VALLEY};
                            plant = fl[r.nextInt(fl.length)].defaultBlockState();
                        } else if (k < 0.66 && !edge) {
                            Block lb = r.nextFloat() < 0.5 ? Blocks.AZALEA_LEAVES : Blocks.OAK_LEAVES;
                            lv.setBlock(up, leaves(lb), 2);
                        }
                        if (plant != null && plant.canSurvive(lv, up)) lv.setBlock(up, plant, 2);
                        continue;
                    }
                }
                if (!wallRock(s)) continue;
                if (upOpen && side == null) { if (!VerdonFlora.rock(s)) lv.setBlock(p, rock == Verdon.LIMESTONE ? Blocks.STONE.defaultBlockState() : stratum(v, rock, x, y, z), 2); continue; }
                // ---- a face of the wall: layered limestone, darker and green where water seeps down
                BlockState wall = stratum(v, rock, x, y, z);
                if (!dry && streak > 0.62 && y < top - 2) wall = (v.noise3(x / 3.0, y / 6.0, z / 3.0) > 0.1 ? Blocks.MOSS_BLOCK : Blocks.MOSSY_COBBLESTONE).defaultBlockState();
                lv.setBlock(p, wall, 2);
                // ivy: hangs in curtains where the seep lines run, and in loose strands elsewhere
                if (side != null) {
                    double ivy = (streak > 0.2 ? 0.75 : 0.18) * green;
                    if (r.nextDouble() < ivy) {
                        n.set(x + side.getStepX(), y, z + side.getStepZ());
                        if (lv.getBlockState(n).isAir())
                            lv.setBlock(n, Blocks.VINE.defaultBlockState().setValue(VineBlock.getPropertyForFace(side.getOpposite()), true), 2);
                    } else if (y < v.sea + 22 && r.nextDouble() < 0.02) {
                        n.set(x + side.getStepX(), y, z + side.getStepZ());
                        if (lv.getBlockState(n).isAir()) lv.setBlock(n, Blocks.GLOW_LICHEN.defaultBlockState()
                                .setValue(net.minecraft.world.level.block.MultifaceBlock.getFaceProperty(side.getOpposite()), true), 2);
                    }
                }
                // roots hanging from overhangs
                if (downOpen && r.nextDouble() < 0.12 * green) lv.setBlock(p.below(), Blocks.HANGING_ROOTS.defaultBlockState(), 2);
            }
            // ---- mossy boulders in the river
            if (q[0] < v.halfAt(m, q, x, z, v.sea) - 2 && r.nextDouble() < 0.0035) {
                int hgt = 1 + r.nextInt(2);
                for (int dx = 0; dx <= 1; dx++) for (int dz = 0; dz <= 1; dz++) {
                    if (r.nextFloat() < 0.25 && (dx | dz) != 0) continue;
                    int bed = v.sea;
                    while (bed > v.floor - 4 && lv.getBlockState(p.set(x + dx, bed, z + dz)).getFluidState().is(net.minecraft.tags.FluidTags.WATER)) bed--;
                    for (int y = bed + 1; y <= v.sea + hgt - (dx + dz) / 2; y++)
                        lv.setBlock(p.set(x + dx, y, z + dz), (y > v.sea ? Blocks.MOSS_BLOCK : r.nextFloat() < 0.5 ? Blocks.MOSSY_COBBLESTONE : Blocks.STONE).defaultBlockState(), 2);
                }
                any = true;
            }
        }
        any |= springs(v, lv, (Verdon.Massif) probe[0], x0, z0);
        return any;
    }

    /** Springs that fall from the walls into the river: one every few hundred blocks, at the lip of a terrace or high on the cliff. */
    static boolean springs(Verdon v, WorldGenLevel lv, Verdon.Massif m, int x0, int z0) {
        if (m.style < 2) return false;
        boolean any = false;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 9; i < m.n - 9; i += 23) {
            long h = Verdon.hash(v.seed ^ 0x5B1E, (long) m.cx * 31 + i, (long) m.cz);
            if (Verdon.rnd(h, 1) > 0.55) continue;
            double tx = m.px[i + 1] - m.px[i - 1], tz = m.pz[i + 1] - m.pz[i - 1], l = Math.hypot(tx, tz);
            double side = Verdon.rnd(h, 2) < 0.5 ? -1 : 1;
            double nx = -tz / l * side, nz = tx / l * side;                      // near()'s side: cross(v, w) > 0
            double u = Verdon.rnd(h, 3) < 0.5 ? m.b1[i] - 2 : m.b2[i] + 10 + Verdon.rnd(h, 4) * 30;
            int y = (int) Math.round(v.floor + u);
            // walk out from where the profile says the wall is, until the rock (only this chunk's own blocks are looked at:
            // the chunk that holds the spring makes it)
            double[] q = {0, i, 0, side};
            double d0 = Math.max(4, v.halfAt(m, q, m.px[i], m.pz[i], y) - 8);
            if (Math.abs(m.px[i] + nx * (d0 + 20) - (x0 + 8)) > 40 || Math.abs(m.pz[i] + nz * (d0 + 20) - (z0 + 8)) > 40) continue;
            boolean inside = false;
            for (double d = d0; d < d0 + 40; d += 1) {
                int x = (int) Math.floor(m.px[i] + nx * d), z = (int) Math.floor(m.pz[i] + nz * d);
                if (x < x0 || x > x0 + 15 || z < z0 || z > z0 + 15) { if (inside) break; continue; }
                inside = true;
                BlockState s = lv.getBlockState(p.set(x, y, z));
                if (s.isAir() || !s.getFluidState().isEmpty()) continue;
                if (!wallRock(s) && !VerdonFeatures.soil(s)) break;
                // a notch with rock on three sides and above, so the spring pours out of the wall
                int ox = (int) Math.signum(Math.round(nx)), oz = (int) Math.signum(Math.round(nz));
                if (x + ox < x0 || x + ox > x0 + 15 || z + oz < z0 || z + oz > z0 + 15 || x + 1 > x0 + 15 || z + 1 > z0 + 15) break;
                if (lv.getBlockState(p.set(x, y + 1, z)).isAir() || lv.getBlockState(p.set(x + ox, y, z + oz)).isAir()) break;
                for (int w = 0; w < 2; w++) {
                    int wx = x + (oz != 0 ? w : 0), wz = z + (ox != 0 ? w : 0);
                    p.set(wx, y, wz);
                    lv.setBlock(p, Blocks.WATER.defaultBlockState(), 2);
                    lv.scheduleTick(p.immutable(), Fluids.WATER, 0);
                }
                any = true;
                break;
            }
        }
        return any;
    }
}
