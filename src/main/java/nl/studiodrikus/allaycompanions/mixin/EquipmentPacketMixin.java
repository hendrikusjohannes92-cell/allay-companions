package nl.studiodrikus.allaycompanions.mixin;

import com.mojang.datafixers.util.Pair;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import nl.studiodrikus.allaycompanions.ColourRig;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A coloured allay draws its sword and shield in its own hands; players see no second copy floating in front of it. */
@Mixin(ClientboundSetEquipmentPacket.class)
public class EquipmentPacketMixin {
    @Shadow @Final private int entity;
    @Shadow @Final @Mutable private List<Pair<EquipmentSlot, ItemStack>> slots;

    @Inject(method = "<init>(ILjava/util/List;)V", at = @At("RETURN"))
    private void acc$hideHands(int id, List<Pair<EquipmentSlot, ItemStack>> list, CallbackInfo ci) {
        if (!ColourRig.HIDE_HANDS.contains(entity)) return;
        List<Pair<EquipmentSlot, ItemStack>> l = new ArrayList<>();
        for (var p : slots) l.add(p.getFirst() == EquipmentSlot.MAINHAND || p.getFirst() == EquipmentSlot.OFFHAND ? Pair.of(p.getFirst(), ItemStack.EMPTY) : p);
        slots = l;
    }
}
