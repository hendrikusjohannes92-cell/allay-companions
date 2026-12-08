package nl.studiodrikus.allaycompanions;

import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RotatedPillarBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;

import java.util.ArrayList;
import java.util.List;

/**
 * The griffon vultures' nest on the canyon rim: a round, woven bowl of branches and dry grass about seven blocks
 * across, the hollow lined with down. Every nest is a little different (the pattern comes from its position).
 * The centre of the hollow is always a brown carpet: that is where the little one sits, and how the quest finds the nest.
 */
public final class Nest {
    private Nest() {}

    /** One block of the nest: offset from the centre of the hollow (y 0 = the hollow's floor), and what goes there. */
    public record Part(int dx, int dy, int dz, BlockState state) {}

    static double rnd(long seed, int a, int b, int k) { return (Verdon.hash(seed, a * 31L + b, k) >>> 11) / (double) (1L << 53); }

    /** @param seed anything that differs per nest, e.g. its x*31+z */
    public static List<Part> design(long seed) {
        List<Part> out = new ArrayList<>();
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            double r = Math.hypot(dx, dz) + (rnd(seed, dx, dz, 1) - 0.5) * 0.5;      // a slightly uneven edge
            if (r > 3.5) continue;
            boolean rim = r > 2.2;
            // the bed it rests on, so it never hangs in the air at the cliff edge (only where the ground is missing)
            for (int y = -4; y <= -2; y++) out.add(new Part(dx, y, dz, null));                  // null = fill if empty
            out.add(new Part(dx, -1, dz, r <= 2.2 ? Blocks.PACKED_MUD.defaultBlockState()
                    : (rnd(seed, dx, dz, 2) < 0.5 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.ROOTED_DIRT.defaultBlockState())));
            if (rim) {
                // the woven wall: dry grass and branches laid along the rim
                double k = rnd(seed, dx, dz, 3);
                Direction.Axis along = Math.abs(dx) >= Math.abs(dz) ? Direction.Axis.Z : Direction.Axis.X;
                BlockState wall = k < 0.42 ? Blocks.HAY_BLOCK.defaultBlockState()
                        : k < 0.72 ? Blocks.STRIPPED_SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, along)
                        : k < 0.9 ? Blocks.SPRUCE_LOG.defaultBlockState().setValue(RotatedPillarBlock.AXIS, along)
                        : Blocks.MUDDY_MANGROVE_ROOTS.defaultBlockState();
                out.add(new Part(dx, 0, dz, wall));
                // loose twigs sticking up here and there, leaning outwards
                double t = rnd(seed, dx, dz, 4);
                Direction outward = Math.abs(dx) >= Math.abs(dz) ? (dx > 0 ? Direction.EAST : Direction.WEST) : (dz > 0 ? Direction.SOUTH : Direction.NORTH);
                BlockState top = t < 0.38 && r < 3.2 ? Blocks.SPRUCE_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, outward).setValue(TrapDoorBlock.HALF, Half.BOTTOM)
                        : t < 0.48 ? Blocks.DARK_OAK_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.FACING, outward).setValue(TrapDoorBlock.HALF, Half.BOTTOM).setValue(TrapDoorBlock.OPEN, true)
                        : Blocks.AIR.defaultBlockState();
                out.add(new Part(dx, 1, dz, top));
            } else {
                // the hollow, lined with soft down; a few white feathers
                double f = rnd(seed, dx, dz, 5);
                BlockState lining = (dx == 0 && dz == 0) || f < 0.7 ? Blocks.CARPET.brown().defaultBlockState()
                        : f < 0.88 ? Blocks.CARPET.lightGray().defaultBlockState() : Blocks.CARPET.white().defaultBlockState();
                out.add(new Part(dx, 0, dz, lining));
                out.add(new Part(dx, 1, dz, Blocks.AIR.defaultBlockState()));
            }
            for (int y = 2; y <= 4; y++) out.add(new Part(dx, y, dz, Blocks.AIR.defaultBlockState()));
        }
        // a couple of feathers blown out onto the ground next to it
        for (int i = 0; i < 3; i++) {
            double a = rnd(seed, i, 7, 6) * Math.PI * 2, d = 4.6 + rnd(seed, i, 7, 7) * 1.6;
            out.add(new Part((int) Math.round(Math.cos(a) * d), 0, (int) Math.round(Math.sin(a) * d), Blocks.CARPET.white().defaultBlockState()));
        }
        return out;
    }
}
