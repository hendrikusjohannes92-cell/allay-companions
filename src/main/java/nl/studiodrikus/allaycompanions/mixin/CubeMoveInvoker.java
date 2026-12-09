package nl.studiodrikus.allaycompanions.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "net.minecraft.world.entity.monster.cubemob.AbstractCubeMob$CubeMobMoveControl")
public interface CubeMoveInvoker {
    @Invoker("setDirection") void allayCompanions$setDirection(float yRot, boolean aggressive);
    @Invoker("setWantedMovement") void allayCompanions$setWantedMovement(double speed);
}
