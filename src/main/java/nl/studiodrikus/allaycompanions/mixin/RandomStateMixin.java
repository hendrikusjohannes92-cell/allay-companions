package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.core.HolderGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.NormalNoise;
import nl.studiodrikus.allaycompanions.VerdonHook;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The overworld's terrain gets the Verdon massifs and gorges (see Verdon). */
@Mixin(RandomState.class)
public abstract class RandomStateMixin {
    @Inject(method = "create(Lnet/minecraft/core/HolderGetter;JZLnet/minecraft/world/level/block/state/BlockState;ILnet/minecraft/world/level/levelgen/NoiseRouter;)Lnet/minecraft/world/level/levelgen/RandomState;",
            at = @At("HEAD"), cancellable = true)
    private static void allayCompanions$verdon(HolderGetter<NormalNoise> noises, long seed, boolean aquifers, BlockState fluid, int sea, NoiseRouter router,
                                               CallbackInfoReturnable<RandomState> cir) {
        RandomState rs = VerdonHook.create(noises, seed, aquifers, fluid, sea, router);
        if (rs != null) cir.setReturnValue(rs);
    }
}
