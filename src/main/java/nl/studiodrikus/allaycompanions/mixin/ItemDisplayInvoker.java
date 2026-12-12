package nl.studiodrikus.allaycompanions.mixin;

import net.minecraft.world.entity.Display;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.ItemDisplay.class)
public interface ItemDisplayInvoker {
    @Invoker("setItemStack") void acc$item(ItemStack s);
    @Invoker("setItemTransform") void acc$context(ItemDisplayContext c);
    @Invoker("getItemStack") ItemStack acc$getItem();
}
