package nl.studiodrikus.allaycompanions.mixin;

import com.mojang.math.Transformation;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The display setters are private; the coloured allay's pieces set them directly every tick (no command parsing). */
@Mixin(Display.class)
public interface DisplayInvoker {
    @Invoker("setTransformation") void acc$transformation(Transformation t);
    @Invoker("setTransformationInterpolationDuration") void acc$interpolation(int ticks);
    @Invoker("setTransformationInterpolationDelay") void acc$interpolationStart(int ticks);
    @Invoker("setBrightnessOverride") void acc$brightness(Brightness b);
    @Invoker("setViewRange") void acc$viewRange(float r);
    @Invoker("setShadowRadius") void acc$shadowRadius(float r);
    @Invoker("setShadowStrength") void acc$shadowStrength(float s);
    @Invoker("setBillboardConstraints") void acc$billboard(Display.BillboardConstraints b);
}
