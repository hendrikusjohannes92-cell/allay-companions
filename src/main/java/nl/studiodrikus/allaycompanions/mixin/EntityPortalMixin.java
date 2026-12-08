package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.animal.allay.Allay;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A companion (entity tag "ac") never drifts through a portal on its own: it only crosses when it follows its player (Travel does that). */
@Mixin(Entity.class)
public abstract class EntityPortalMixin {
    @Inject(method = "canUsePortal", at = @At("HEAD"), cancellable = true)
    private void allayCompanions$noStrayPortals(boolean allowPassengers, CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof Allay a && a.entityTags().contains("ac")) cir.setReturnValue(false);
    }
}
