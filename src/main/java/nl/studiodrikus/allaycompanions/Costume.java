package nl.studiodrikus.allaycompanions;

import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

import java.util.*;

/**
 * The companion's outfit: a leather shoulder bag with its strap across the chest, and a little lantern in its left hand.
 * It is one item in the allay's off hand with its own model (it comes with the server's resource pack), so the game
 * draws it on the allay's body itself: it moves along with every bob, tilt and turn and never lags behind.
 * While the allay holds something in its main hand (its bow, a torch, an axe) its arms come up: then it wears
 * the bag without the lantern (a model turned the other way, so the bag stays where it is).
 */
public class Costume {
    static final EquipmentSlot OFF = EquipmentSlot.OFFHAND;
    static final Identifier FULL = Identifier.fromNamespaceAndPath("allay_companions", "allay_outfit");
    static final Identifier BUSY = Identifier.fromNamespaceAndPath("allay_companions", "allay_outfit_busy");
    final Companions c;
    final Set<UUID> worn = new HashSet<>();

    Costume(Companions c) { this.c = c; }

    static boolean isOutfit(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBooleanOr("acc_costume", false);
    }
    static boolean isFull(ItemStack s) { return isOutfit(s) && s.is(Items.LANTERN); }

    /** The 16 dye colours an allay's whole body can take (config colorBody); any other colour word only tints its glow. */
    static final java.util.List<String> DYES = java.util.List.of("white", "light_gray", "gray", "black", "brown", "red", "orange", "yellow",
            "lime", "green", "cyan", "light_blue", "blue", "purple", "magenta", "pink", "rainbow");
    static String dye(String color) {
        if (color == null) return null;
        String k = color.toLowerCase(java.util.Locale.ROOT).trim().replace(' ', '_').replace("grey", "gray")
                .replace("lichtblauw", "light_blue").replace("lichtgrijs", "light_gray").replace("roze", "pink").replace("rood", "red")
                .replace("oranje", "orange").replace("geel", "yellow").replace("groen", "green").replace("blauw", "blue").replace("paars", "purple")
                .replace("wit", "white").replace("zwart", "black").replace("bruin", "brown").replace("grijs", "gray").replace("limoen", "lime").replace("regenboog", "rainbow");
        if (k.equals("light_green")) k = "lime";
        k = switch (k) { case "light_purple", "rose", "rosa" -> "pink"; case "dark_purple" -> "purple"; case "aqua" -> "light_blue"; case "dark_aqua", "teal", "turquoise" -> "cyan"; case "gold", "amber" -> "orange"; case "dark_green" -> "green"; case "dark_red", "crimson" -> "red"; case "dark_blue", "navy" -> "blue"; case "dark_gray" -> "gray"; case "silver" -> "light_gray"; default -> k; };
        if (k.equals("violet")) k = "purple";
        return DYES.contains(k) ? k : null;
    }
    static ItemStack outfit(boolean lantern, String dye) {
        ItemStack s = outfit(lantern);
        if (dye != null) s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("allay_companions", (lantern ? "allay_outfit_" : "allay_outfit_busy_") + dye));
        return s;
    }

    static ItemStack outfit(boolean lantern) {
        ItemStack s = new ItemStack(lantern ? Items.LANTERN : Items.PAPER);        // a lantern item: shaders light it like a lantern
        CompoundTag t = new CompoundTag(); t.putBoolean("acc_costume", true);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        s.set(DataComponents.ITEM_MODEL, lantern ? FULL : BUSY);
        return s;
    }

    void tick() {
        Set<UUID> seen = new HashSet<>();
        for (Companions.PlayerData d : c.data.values()) {                 // every companion out in the world (also the self-test's player)
            Allay a = d.bonded && !d.away ? c.byId(d) : null;
            if (a == null || !a.isAlive() || !c.cfg.costume) continue;
            seen.add(a.getUUID());
            if (wears(a)) a.setItemSlot(OFF, ItemStack.EMPTY);          // the old outfit is gone: companions wear their bag and lantern in their own body (ColourRig)
        }
        for (Iterator<UUID> it = worn.iterator(); it.hasNext(); ) {       // no longer a companion (or the outfit is turned off): undressed
            UUID id = it.next();
            if (seen.contains(id)) continue;
            undress(id);
            it.remove();
        }
        worn.addAll(seen);
        if (c.tickCount() % 200 == 7) sweep();
    }

    /** The outfit in its off hand: only ours (marked), never dropped, never given away. Something else there: left alone. */
    void dress(Allay a, boolean handsFree, String dye) {
        ItemStack held = a.getItemBySlot(OFF);
        if (!held.isEmpty() && !isOutfit(held)) return;
        ItemStack want = outfit(handsFree, dye);
        if (isOutfit(held) && isFull(held) == handsFree && java.util.Objects.equals(held.get(DataComponents.ITEM_MODEL), want.get(DataComponents.ITEM_MODEL))) return;
        a.setItemSlot(OFF, want);
        a.setDropChance(OFF, 0f);
    }

    void undress(UUID allay) {
        for (ServerLevel lv : c.serverRef().getAllLevels())
            if (lv.getEntity(allay) instanceof Allay a) { if (isOutfit(a.getItemBySlot(OFF))) a.setItemSlot(OFF, ItemStack.EMPTY); return; }
    }

    /** The floating bag displays of the first 1.0.5 test builds: gone wherever they are still found. */
    void sweep() {
        for (var p : c.serverRef().getPlayerList().getPlayers())
            for (Entity e : ((ServerLevel) p.level()).getEntitiesOfClass(Display.ItemDisplay.class, p.getBoundingBox().inflate(96), x -> x.entityTags().contains("acc_costume")))
                e.discard();
    }

    /** On shutdown the outfits stay on (they are saved with the allay) and are checked again on the next tick. */
    void removeAll() { worn.clear(); }

    public int worn() { return worn.size(); }
    public boolean wears(Allay a) { return isOutfit(a.getItemBySlot(OFF)); }
    public boolean hasLantern(Allay a) { return isFull(a.getItemBySlot(OFF)); }
}
