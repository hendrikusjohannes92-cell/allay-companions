package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.behavior.MoveToTargetSink;
import nl.studiodrikus.allaycompanions.minds.Minds;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Brain-run mobs (piglins, hoglins...) walk where their brain says; while their mind has a movement order, that is where. */
@Mixin(MoveToTargetSink.class)
public abstract class MoveToTargetSinkMixin {
    @Inject(method = "checkExtraStartConditions(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;)Z", at = @At("HEAD"))
    private void allayCompanions$steerStart(ServerLevel level, Mob mob, CallbackInfoReturnable<Boolean> cir) { Minds.steer(mob); }

    @Inject(method = "tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/entity/Mob;J)V", at = @At("HEAD"))
    private void allayCompanions$steer(ServerLevel level, Mob mob, long time, CallbackInfo ci) { Minds.steer(mob); }
}
