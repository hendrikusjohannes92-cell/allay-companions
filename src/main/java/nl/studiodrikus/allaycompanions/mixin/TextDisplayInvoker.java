package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.TextDisplay.class)
public interface TextDisplayInvoker {
    @Invoker("setText") void acc$text(Component c);
    @Invoker("setBackgroundColor") void acc$background(int argb);
}
