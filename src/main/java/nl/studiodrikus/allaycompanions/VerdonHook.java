package nl.studiodrikus.allaycompanions;

import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;

public final class VerdonHook {
    /** The final density the terrain is filled with: the lifted and carved one when this world has Verdon massifs. */
    public static net.minecraft.world.level.levelgen.densityfunction.DensityFunction finalFor(NoiseRouter settingsRouter, RandomState rs) {
        Verdon v = Verdon.of(rs);
        return v != null && v.finalLifted != null && v.origFinal == settingsRouter.finalDensity() ? v.finalLifted : settingsRouter.finalDensity();
    }

    private static final ThreadLocal<Boolean> BUSY = ThreadLocal.withInitial(() -> false);

    /** A RandomState with the Verdon massifs, or null to let the game make its own (other dimensions, turned off). */
    public static RandomState create(HolderGetter<NormalNoise> noises, long seed, boolean legacy, BlockState block, int sea, NoiseRouter router) {
        // only the overworld: stone, the sea at 63
        if (BUSY.get() || !GorgeStructure.ENABLED || legacy || sea != 63 || !block.is(net.minecraft.world.level.block.Blocks.STONE)) return null;
        BUSY.set(true);
        try {
            Verdon v = new Verdon(seed, sea, router);
            NoiseRouter r2 = v.wrap(router);
            if (v.replaced == 0) { AllayCompanions.LOG.warn("Allay Companions: this world's terrain has no 'depth' to lift; no Verdon massifs"); return null; }
            RandomState rs = RandomState.create(noises, seed, legacy, block, sea, r2);
            v.rs = rs;
            Verdon.BY_STATE.put(rs, v);
            return rs;
        } catch (Throwable t) {
            AllayCompanions.LOG.error("Allay Companions: could not add the Verdon massifs to the terrain", t);
            return null;
        } finally { BUSY.set(false); }
    }
}
