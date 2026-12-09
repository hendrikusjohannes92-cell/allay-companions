package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.world.entity.monster.Phantom;
import nl.studiodrikus.allaycompanions.minds.Minds;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Phantoms dive while you look away; turn to one and it pulls out of the dive. */
@Mixin(targets = "net.minecraft.world.entity.monster.Phantom$PhantomSweepAttackGoal")
public abstract class PhantomSweepMixin {
    @Shadow @Final Phantom this$0;

    @Inject(method = "canUse", at = @At("HEAD"), cancellable = true)
    private void allayCompanions$waitUse(CallbackInfoReturnable<Boolean> cir) { if (Minds.watched(this$0)) cir.setReturnValue(false); }

    @Inject(method = "canContinueToUse", at = @At("HEAD"), cancellable = true)
    private void allayCompanions$waitGo(CallbackInfoReturnable<Boolean> cir) { if (Minds.watched(this$0)) cir.setReturnValue(false); }
}
