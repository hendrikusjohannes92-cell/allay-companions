package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.DensityFunction;
import nl.studiodrikus.allaycompanions.VerdonHook;
import org.apache.commons.lang3.mutable.MutableObject;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

import java.util.function.Predicate;

/** The terrain itself is filled from the world's settings; this makes it use the terrain with the Verdon massifs. */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin {
    @Redirect(method = "doFill", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;finalDensity()Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;"))
    private DensityFunction allayCompanions$fill(NoiseRouter router, NoiseChunk chunk, ChunkAccess access) {
        return VerdonHook.finalFor(router, ((NoiseChunkAccessor) chunk).allayCompanions$randomState());
    }

    @Redirect(method = "iterateNoiseColumn", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseRouter;finalDensity()Lnet/minecraft/world/level/levelgen/densityfunction/DensityFunction;"))
    private DensityFunction allayCompanions$column(NoiseRouter router, LevelHeightAccessor h, RandomState rs, int x, int z, MutableObject<NoiseColumn> col, Predicate<BlockState> p) {
        return VerdonHook.finalFor(router, rs);
    }
}
