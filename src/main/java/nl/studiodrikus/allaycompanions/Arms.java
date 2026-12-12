package nl.studiodrikus.allaycompanions;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * A sword and a shield for the companion. The last two places in its bag are for them: a weapon it holds and fights with,
 * a shield it carries on its arm and blocks with. Hand it a sword (or axe, mace, trident) or a shield and it goes there;
 * take it out of the bag and it's gone from its hands. With a weapon it fights along with you: the monster you hit, the ones
 * coming for you, the ones coming for it. The item in its hands is a copy that shows what's in the bag: it never drops it
 * and nobody can take it from its hands, so nothing gets doubled.
 */
final class Arms {
    static final String VIEW = "acc_gear";
    final Companions c;
    final Map<UUID, SimpleContainer> gear = new HashMap<>();
    /** allays fighting with their weapon right now -> next strike tick */
    final Map<UUID, Integer> fighting = new HashMap<>();
    final Random rnd = new Random();
    /** allay -> tick of its last fight: sword and shield stay out a while after, then go back in its bag */
    final Map<UUID, Integer> lastFight = new HashMap<>();
    static final int PUT_AWAY = 120;
    boolean recent(Allay a) { Integer t = lastFight.get(a.getUUID()); return t != null && c.tickCount() - t < PUT_AWAY; }

    Arms(Companions c) { this.c = c; }

    static boolean isWeapon(ItemStack s) {
        return !s.isEmpty() && (s.is(ItemTags.SWORDS) || s.is(ItemTags.AXES) || s.is(Items.MACE) || s.is(Items.TRIDENT));
    }
    static boolean isShield(ItemStack s) { return !s.isEmpty() && s.is(Items.SHIELD); }
    /**
     * Only what a player can really make: no copies of its own things, no enchantment above its highest level,
     * no changed damage or speed (a command-made god sword makes it no god).
     */
    static boolean legit(ItemStack s) {
        if (s.isEmpty() || isView(s)) return false;
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        if (d != null && (d.copyTag().getBooleanOr("acc_hint", false) || d.copyTag().contains("allay_companions_bow"))) return false;
        for (var e : s.getEnchantments().entrySet()) if (e.getIntValue() > e.getKey().value().getMaxLevel()) return false;
        return Objects.equals(s.get(DataComponents.ATTRIBUTE_MODIFIERS), s.getPrototype().get(DataComponents.ATTRIBUTE_MODIFIERS));
    }
    static boolean isBow(ItemStack s) { return !s.isEmpty() && s.is(Items.BOW) && !Companions.isPipBow(s) && !isView(s); }

    /** You give it a plain bow once; it makes it its own: Infinity, Mending, Unbreaking III and Power V. */
    static ItemStack ownBow(ServerLevel lv, ItemStack plain) {
        ItemStack b = plain.copyWithCount(1);
        var reg = lv.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        b.enchant(reg.getOrThrow(Enchantments.INFINITY), 1);
        b.enchant(reg.getOrThrow(Enchantments.MENDING), 1);
        b.enchant(reg.getOrThrow(Enchantments.UNBREAKING), 3);
        b.enchant(reg.getOrThrow(Enchantments.POWER), 5);
        b.set(DataComponents.TOOLTIP_DISPLAY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT.withHidden(DataComponents.ENCHANTMENTS, true));   // it shines, but keeps its secret
        return b;
    }
    static boolean isView(ItemStack s) {
        CustomData d = s.get(DataComponents.CUSTOM_DATA);
        return d != null && d.copyTag().getBooleanOr(VIEW, false);
    }
    static ItemStack view(ItemStack s) {
        ItemStack v = s.copyWithCount(1);
        CompoundTag t = v.has(DataComponents.CUSTOM_DATA) ? v.get(DataComponents.CUSTOM_DATA).copyTag() : new CompoundTag();
        t.putBoolean(VIEW, true);
        v.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return v;
    }

    // ------------------------------------------------------------------ the two places in the bag

    SimpleContainer gear(ServerPlayer p) { return gear(p.getUUID()); }
    SimpleContainer gear(UUID u) {
        return gear.computeIfAbsent(u, k -> {
            SimpleContainer g = new SimpleContainer(3);
            Path f = c.dirRef().resolve("bags").resolve(k + "_gear.dat");
            if (Files.exists(f)) {
                try {
                    CompoundTag tag = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
                    NonNullList<ItemStack> items = NonNullList.withSize(3, ItemStack.EMPTY);
                    ContainerHelper.loadAllItems(TagValueInput.create(ProblemReporter.DISCARDING, c.serverRef().registryAccess(), tag), items);
                    for (int i = 0; i < 3; i++) g.setItem(i, items.get(i));
                } catch (Exception e) { AllayCompanions.LOG.error("Could not read gear {}", f, e); }
            }
            return g;
        });
    }
    void save() {
        for (var e : gear.entrySet()) {
            try {
                NonNullList<ItemStack> items = NonNullList.withSize(3, ItemStack.EMPTY);
                for (int i = 0; i < 3; i++) items.set(i, e.getValue().getItem(i));
                TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, c.serverRef().registryAccess());
                ContainerHelper.saveAllItems(out, items, true);
                NbtIo.writeCompressed(out.buildResult(), c.dirRef().resolve("bags").resolve(e.getKey() + "_gear.dat"));
            } catch (Exception ex) { AllayCompanions.LOG.error("Could not save gear", ex); }
        }
    }

    /** Bag rows as set in the config: the whole bag is its own again, the gear has a window of its own (gearMenu). */
    static int bagSize(int rows) { return rows * 9; }

    /** Between its gear: its bag (click it to open the bag) and its lantern. Fixed: they stay where they are. */
    static ItemStack frame(int i) {
        ItemStack f;
        if (i == 1) {
            f = new ItemStack(Items.BUNDLE);
            if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("polymer-resource-pack"))
                f.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "allay_bag"));
            f.set(DataComponents.CUSTOM_NAME, Component.literal("Its bag (click to open)").withStyle(net.minecraft.ChatFormatting.GRAY));
        } else {
            f = new ItemStack(Items.LANTERN);
            f.set(DataComponents.CUSTOM_NAME, Component.literal("Its lantern").withStyle(net.minecraft.ChatFormatting.GRAY));
        }
        CompoundTag t = new CompoundTag(); t.putBoolean("acc_hint", true);
        f.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return f;
    }

    /** What an empty gear place shows: the outline of what goes there. It's only a picture, never a real item. */
    static ItemStack hint(int k) {
        ItemStack h = new ItemStack(Items.STAINED_GLASS_PANE.pick(net.minecraft.world.item.DyeColor.GRAY));
        String[] model = {"slot_sword", "slot_shield", "slot_bow"}, name = {"Sword, axe, mace or trident", "Shield", "Bow"};
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("polymer-resource-pack"))   // a grey outline, like an empty armour slot (sent with the pack)
            h.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", model[k]));
        h.set(DataComponents.CUSTOM_NAME, Component.literal(name[k]).withStyle(net.minecraft.ChatFormatting.GRAY));
        CompoundTag t = new CompoundTag(); t.putBoolean("acc_hint", true);
        h.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return h;
    }

    /** The gear window, a hopper's five places: sword, glass, shield, glass, bow. */
    static final int[] LAYOUT = {0, 3, 1, 3, 2};
    static final class View implements Container {
        final SimpleContainer gear;
        View(SimpleContainer gear) { this.gear = gear; }
        int kind(int i) { return LAYOUT[i]; }
        public int getContainerSize() { return LAYOUT.length; }
        public boolean isEmpty() { return gear.isEmpty(); }
        public ItemStack getItem(int i) { int k = kind(i); return k < 3 ? (gear.getItem(k).isEmpty() ? hint(k) : gear.getItem(k)) : frame(i); }
        public ItemStack removeItem(int i, int c) { int k = kind(i); return k < 3 ? gear.removeItem(k, c) : ItemStack.EMPTY; }
        public ItemStack removeItemNoUpdate(int i) { int k = kind(i); return k < 3 ? gear.removeItemNoUpdate(k) : ItemStack.EMPTY; }
        public void setItem(int i, ItemStack s) { int k = kind(i); if (k < 3) gear.setItem(k, s); }
        public void setChanged() { gear.setChanged(); }
        public boolean stillValid(Player p) { return true; }
        public void clearContent() { gear.clearContent(); }
    }

    /** A place that only takes a weapon (0), a shield (1) or its bow (2). You can take its bow out again; the magic it gave it stays behind. */
    static final class GearSlot extends Slot {
        final int kind;
        GearSlot(Container c, int i, int x, int y, int kind) { super(c, i, x, y); this.kind = kind; }
        /** really holds something (an empty place shows its picture, see hint) */
        boolean real() { return !((View) container).gear.getItem(kind).isEmpty(); }
        @Override public boolean hasItem() { return real(); }
        @Override public boolean mayPickup(Player p) { return real(); }
        @Override public boolean mayPlace(ItemStack s) { return legit(s) && (kind == 0 ? isWeapon(s) : kind == 1 ? isShield(s) : isBow(s) && !real()); }
        @Override public int getMaxStackSize() { return 1; }
        /** You can take its bow back out, but its magic stays with it: you get the plain bow you gave it. */
        @Override public void onTake(Player p, ItemStack s) { if (kind == 2) plain(s); super.onTake(p, s); }
    }
    static void plain(ItemStack s) { s.set(DataComponents.ENCHANTMENTS, net.minecraft.world.item.enchantment.ItemEnchantments.EMPTY); s.remove(DataComponents.TOOLTIP_DISPLAY); }
    /** The glass between them: nothing goes in, nothing comes out. */
    static final class FrameSlot extends Slot {
        FrameSlot(Container c, int i, int x, int y) { super(c, i, x, y); }
        @Override public boolean mayPlace(ItemStack s) { return false; }
        @Override public boolean mayPickup(Player p) { return false; }
    }

    /** The bag: a plain chest of its own places. */
    ChestMenu bagMenu(int id, Inventory inv, SimpleContainer bag) {
        int rows = bag.getContainerSize() / 9;
        MenuType<?> type = switch (rows) { case 1 -> MenuType.GENERIC_9x1; case 2 -> MenuType.GENERIC_9x2; case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4; case 5 -> MenuType.GENERIC_9x5; default -> MenuType.GENERIC_9x6; };
        return new ChestMenu(type, id, inv, bag, rows);
    }

    /** Its gear window. Shift-click a sword, shield or bow from your inventory and it goes to its place. */
    net.minecraft.world.inventory.HopperMenu gearMenu(int id, Inventory inv, SimpleContainer gear) {
        View v = new View(gear);
        int all = v.getContainerSize();
        net.minecraft.world.inventory.HopperMenu m = new net.minecraft.world.inventory.HopperMenu(id, inv, v) {
            /** An empty place holds only a picture: putting something there is done here, the picture never moves. */
            @Override public void clicked(int idx, int button, net.minecraft.world.inventory.ContainerInput how, Player pl) {
                if (idx >= 0 && idx < slots.size() && slots.get(idx) instanceof GearSlot bs && bs.kind == 2 && bs.real() && how == net.minecraft.world.inventory.ContainerInput.SWAP) {
                    if (pl.getInventory().getItem(button).isEmpty()) {             // number key on its bow: you get it plain
                        ItemStack b = bs.getItem().copy(); plain(b);
                        pl.getInventory().setItem(button, b); bs.set(ItemStack.EMPTY);
                    }
                    broadcastFullState();
                    return;
                }
                if (idx >= 0 && idx < slots.size() && slots.get(idx) instanceof GearSlot gs && !gs.real()) {
                    if (how == net.minecraft.world.inventory.ContainerInput.PICKUP && gs.mayPlace(getCarried())) {
                        ItemStack cr = getCarried(); gs.setByPlayer(cr.split(1)); setCarried(cr);
                    } else if (how == net.minecraft.world.inventory.ContainerInput.SWAP) {
                        ItemStack h = pl.getInventory().getItem(button);
                        if (gs.mayPlace(h)) { gs.setByPlayer(h.split(1)); pl.getInventory().setChanged(); }
                    } else if (how == net.minecraft.world.inventory.ContainerInput.QUICK_CRAFT) { super.clicked(idx, button, how, pl); return; }
                    broadcastFullState();
                    return;
                }
                if (idx >= 0 && idx < slots.size() && slots.get(idx) instanceof FrameSlot) {
                    if (idx == 1 && how == net.minecraft.world.inventory.ContainerInput.PICKUP && getCarried().isEmpty() && pl instanceof ServerPlayer sp) {
                        sp.level().getServer().execute(() -> c.openBag(sp));       // its bag: click it and the bag opens
                        return;
                    }
                    broadcastFullState(); return;
                }
                super.clicked(idx, button, how, pl);
            }
            @Override public ItemStack quickMoveStack(Player pl, int idx) {
                Slot from = slots.get(idx);
                if (from instanceof FrameSlot) return ItemStack.EMPTY;
                if (from instanceof GearSlot gs) {                                   // out of its gear, into your inventory (its bow plain again)
                    if (!gs.real()) return ItemStack.EMPTY;
                    ItemStack st = gs.getItem().copy();
                    if (gs.kind == 2) plain(st);
                    if (pl.getInventory().add(st)) gs.set(ItemStack.EMPTY);
                    return ItemStack.EMPTY;
                }
                if (from.hasItem()) {
                    ItemStack st = from.getItem();
                    for (int i = 0; i < all; i++)
                        if (slots.get(i) instanceof GearSlot g && !g.real() && g.mayPlace(st)) { g.setByPlayer(st.split(1)); from.setChanged(); break; }
                }
                return ItemStack.EMPTY;
            }
        };
        for (int i = 0; i < all; i++) {
            Slot old = m.slots.get(i);
            int k = v.kind(i);
            Slot s = k < 3 ? new GearSlot(v, i, old.x, old.y, k) : new FrameSlot(v, i, old.x, old.y);
            s.index = i;
            m.slots.set(i, s);
        }
        return m;
    }

    /** A sword or shield you put in an ordinary place of its bag: it takes it into its gear and uses it (axes stay: they're its tools). */
    void fromBag(ServerPlayer p) {
        SimpleContainer g = gear(p), bag = c.bag(p);
        for (int k = 0; k < 2; k++) {
            if (!g.getItem(k).isEmpty()) continue;
            for (int i = 0; i < bag.getContainerSize(); i++) {
                ItemStack st = bag.getItem(i);
                if (legit(st) && (k == 0 ? st.is(ItemTags.SWORDS) : isShield(st))) { g.setItem(k, st.split(1)); bag.setChanged(); g.setChanged(); break; }   // swords only: an axe in its bag is a tool (it chops trees with it)
            }
        }
    }

    /** Bags from before: whatever was in their last two places moves into a free place, or into the gear if it fits there. */
    void migrate(UUID u, NonNullList<ItemStack> old, SimpleContainer bag) {
        SimpleContainer g = gear(u);
        for (int i = bag.getContainerSize(); i < old.size(); i++) {
            ItemStack s = old.get(i);
            if (s.isEmpty()) continue;
            if (isWeapon(s) && g.getItem(0).isEmpty()) { g.setItem(0, s); continue; }
            if (isShield(s) && g.getItem(1).isEmpty()) { g.setItem(1, s); continue; }
            if (isBow(s) && g.getItem(2).isEmpty()) { g.setItem(2, s); continue; }
            ItemStack rest = bag.addItem(s);
            if (!rest.isEmpty()) { spill.computeIfAbsent(u, k -> new ArrayList<>()).add(rest); saveSpill(u); }   // no room: you get it back (see giveSpill)
        }
    }

    /** What didn't fit when the bag got its gear row: kept on disk until you're there to get it back. */
    final Map<UUID, List<ItemStack>> spill = new HashMap<>();
    Path spillFile(UUID u) { return c.dirRef().resolve("bags").resolve(u + "_spill.dat"); }
    void saveSpill(UUID u) {
        try {
            List<ItemStack> l = spill.getOrDefault(u, List.of());
            if (l.isEmpty()) { Files.deleteIfExists(spillFile(u)); return; }
            NonNullList<ItemStack> items = NonNullList.withSize(l.size(), ItemStack.EMPTY);
            for (int i = 0; i < l.size(); i++) items.set(i, l.get(i));
            TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, c.serverRef().registryAccess());
            ContainerHelper.saveAllItems(out, items, true);
            NbtIo.writeCompressed(out.buildResult(), spillFile(u));
        } catch (Exception e) { AllayCompanions.LOG.error("Could not save spill", e); }
    }
    void giveSpill(ServerPlayer p) {
        UUID u = p.getUUID();
        if (!spill.containsKey(u) && Files.exists(spillFile(u))) {
            try {
                CompoundTag tag = NbtIo.readCompressed(spillFile(u), NbtAccounter.unlimitedHeap());
                NonNullList<ItemStack> items = NonNullList.withSize(64, ItemStack.EMPTY);
                ContainerHelper.loadAllItems(TagValueInput.create(ProblemReporter.DISCARDING, c.serverRef().registryAccess(), tag), items);
                List<ItemStack> l = new ArrayList<>(); for (ItemStack st : items) if (!st.isEmpty()) l.add(st);
                spill.put(u, l);
            } catch (Exception e) { AllayCompanions.LOG.error("Could not read spill", e); return; }
        }
        List<ItemStack> l = spill.get(u);
        if (l == null || l.isEmpty()) return;
        for (ItemStack st : l) if (!p.getInventory().add(st)) p.spawnAtLocation((ServerLevel) p.level(), st);
        c.say(p, "My bag got a row for my sword, shield and bow, so a few things didn't fit anymore. Here, they're yours again.");
        l.clear(); saveSpill(u);
    }

    /**
     * Its things never end up with you: the copy of its sword in its hand, the picture in an empty gear place,
     * its little bow and the magic of its special bow. Should one ever land in your inventory anyway, it's gone (or plain) again.
     */
    void purge(ServerPlayer p) {
        Inventory inv = p.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            CustomData d = st.get(DataComponents.CUSTOM_DATA);
            CompoundTag t = d == null ? null : d.copyTag();
            if (t != null && (t.getBooleanOr(VIEW, false) || t.getBooleanOr("acc_hint", false) || t.contains("allay_companions_bow"))) inv.setItem(i, ItemStack.EMPTY);
            else if (st.is(Items.BOW) && st.has(DataComponents.TOOLTIP_DISPLAY) && !st.get(DataComponents.TOOLTIP_DISPLAY).shows(DataComponents.ENCHANTMENTS)
                    && st.isEnchanted()) plain(st);                                        // its special bow, somehow out: plain
        }
        ItemStack cur = p.containerMenu.getCarried();
        CustomData cd = cur.get(DataComponents.CUSTOM_DATA);
        if (cd != null && (cd.copyTag().getBooleanOr(VIEW, false) || cd.copyTag().getBooleanOr("acc_hint", false))) p.containerMenu.setCarried(ItemStack.EMPTY);
    }

    // ------------------------------------------------------------------ handing it over

    /** player -> what they offered and when: your own sword never goes over by accident, it asks first */
    final Map<UUID, Object[]> offered = new HashMap<>();
    boolean confirmed(ServerPlayer p, ItemStack held) {
        long now = System.currentTimeMillis();
        Object[] o = offered.get(p.getUUID());
        if (o != null && now - (Long) o[1] < 8000 && ItemStack.isSameItemSameComponents((ItemStack) o[0], held)) { offered.remove(p.getUUID()); return true; }
        offered.put(p.getUUID(), new Object[]{held.copyWithCount(1), now});
        String what = isBow(held) ? "bow" : isShield(held) ? "shield" : held.getHoverName().getString().toLowerCase(Locale.ROOT);
        c.say(p, "Is that " + what + " for me? Click me again with it and I'll keep it. You can always take it back: crouch and press F (swap hands).");
        return false;
    }

    /** Right-click your companion with a weapon or a shield: it takes it into its gear (and gives back what it had there). */
    boolean give(ServerPlayer p, Allay a, InteractionHand hand) {
        ItemStack held = p.getItemInHand(hand);
        boolean w = isWeapon(held), s = isShield(held), b = isBow(held);
        if (!w && !s && !b) return false;
        if (!legit(held)) { c.say(p, "Hmm, that one doesn't feel right. I'd rather not."); return true; }
        if (!confirmed(p, held)) return true;                              // first click: it asks; a second click gives it
        SimpleContainer g = gear(p);
        if (b) {                                                          // once: after that it has its own
            if (hasBow(p)) { c.say(p, "I already have my bow, thank you! Keep that one."); return true; }   // one at a time
            ServerLevel bl = (ServerLevel) a.level();
            g.setItem(2, ownBow(bl, held));
            held.shrink(1);
            g.setChanged();
            a.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
            bl.playSound(null, a.getX(), a.getY(), a.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.NEUTRAL, 1f, 1.2f);
            bl.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT, a.getX(), a.getY() + 0.6, a.getZ(), 40, 0.4, 0.5, 0.4, 0.6);
            lastBowSay.put(p.getUUID(), System.currentTimeMillis());
            c.say(p, "As long as it stays with me, it's a special bow.");
            sync(p, a);
            return true;
        }
        int slot = w ? 0 : 1;
        ItemStack before = g.getItem(slot);
        g.setItem(slot, held.copyWithCount(1));
        held.shrink(1);
        if (!before.isEmpty() && !p.getInventory().add(before)) p.spawnAtLocation((ServerLevel) p.level(), before);
        a.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        ServerLevel lv = (ServerLevel) a.level();
        lv.playSound(null, a.getX(), a.getY(), a.getZ(), w ? SoundEvents.ARMOR_EQUIP_IRON.value() : SoundEvents.ARMOR_EQUIP_GENERIC.value(), SoundSource.NEUTRAL, 0.8f, 1.3f);
        c.say(p, w ? "Thank you! It's in my bag; when there's a fight, I'll fight with you." : "A shield! I'll keep it on my arm.");
        sync(p, a);
        return true;
    }

    /** Its hands follow its gear: the shield stays on its arm; the sword only comes out in a fight (see draw). */
    void sync(ServerPlayer p, Allay a) {
        purge(p);
        giveSpill(p);
        fromBag(p);
        SimpleContainer g = gear(p);
        if (isBow(g.getItem(2)) && g.getItem(2).isEnchanted() && !g.getItem(2).has(DataComponents.TOOLTIP_DISPLAY))   // made before it kept its secret
            g.getItem(2).set(DataComponents.TOOLTIP_DISPLAY, net.minecraft.world.item.component.TooltipDisplay.DEFAULT.withHidden(DataComponents.ENCHANTMENTS, true));
        if (isBow(g.getItem(2)) && !g.getItem(2).isEnchanted()) {       // laid in its bow place by hand: it makes it its own now
            ServerLevel bl = (ServerLevel) a.level();
            g.setItem(2, ownBow(bl, g.getItem(2))); g.setChanged();
            bl.playSound(null, a.getX(), a.getY(), a.getZ(), SoundEvents.ENCHANTMENT_TABLE_USE, SoundSource.NEUTRAL, 1f, 1.2f);
            bl.sendParticles(net.minecraft.core.particles.ParticleTypes.ENCHANT, a.getX(), a.getY() + 0.6, a.getZ(), 40, 0.4, 0.5, 0.4, 0.6);
            if (System.currentTimeMillis() - lastBowSay.getOrDefault(p.getUUID(), 0L) > 10_000) {
                lastBowSay.put(p.getUUID(), System.currentTimeMillis());
                c.say(p, "As long as it stays with me, it's a special bow.");
            }
        }
        ItemStack w = g.getItem(0), sh = g.getItem(1), bw = g.getItem(2);
        ItemStack main = a.getMainHandItem();
        boolean known = (!w.isEmpty() && ItemStack.isSameItemSameComponents(view(w), main)) || (!bw.isEmpty() && ItemStack.isSameItemSameComponents(view(bw), main));
        if (isView(main) && (!known || !recent(a))) a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        a.setDropChance(EquipmentSlot.MAINHAND, 0f);
        ItemStack off = a.getOffhandItem();
        if (isView(off) && (sh.isEmpty() || !ItemStack.isSameItemSameComponents(view(sh), off) || !recent(a))) { a.setItemSlot(EquipmentSlot.OFFHAND, ItemStack.EMPTY); off = ItemStack.EMPTY; }
        if (!sh.isEmpty() && recent(a) && (off.isEmpty() || Costume.isOutfit(off))) a.setItemSlot(EquipmentSlot.OFFHAND, view(sh));
        a.setDropChance(EquipmentSlot.OFFHAND, 0f);
    }
    /** A fight is on: the shield on its arm, the sword in its hand (if it has them), and for a while after. */
    void fightOn(ServerPlayer p, Allay a) { lastFight.put(a.getUUID(), (int) c.tickCount()); }

    /** A fight: whatever it carries goes into its bag and the sword comes out. No room in the bag: false (it uses its bow). */
    boolean draw(ServerPlayer p, Allay a, ItemStack w) {
        ItemStack main = a.getMainHandItem();
        if (isView(main) && ItemStack.isSameItemSameComponents(main, view(w))) return true;
        if (isView(main)) { a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); main = ItemStack.EMPTY; }   // sword <-> bow: only copies
        if (!main.isEmpty() && !Companions.isPipBow(main)) {
            SimpleContainer bag = c.bag(p);
            if (!bag.canAddItem(main)) return false;
            ItemStack rest = bag.addItem(main.copy());
            if (!rest.isEmpty()) { a.setItemInHand(InteractionHand.MAIN_HAND, rest); return false; }
            bag.setChanged();
        }
        a.setItemInHand(InteractionHand.MAIN_HAND, view(w));
        return true;
    }
    boolean armed(ServerPlayer p) { return isWeapon(gear(p).getItem(0)); }
    boolean hasBow(ServerPlayer p) { return isBow(gear(p).getItem(2)); }

    /** Better from a distance: creepers, things that fly or burn, things in water or lava, or one it can't get to. */
    boolean bowBetter(Allay a, Mob m) {
        if (m instanceof Creeper) return true;
        var t = m.getType();
        if (t == EntityTypes.GHAST || t == EntityTypes.PHANTOM || t == EntityTypes.BLAZE || t == EntityTypes.BREEZE
                || t == EntityTypes.GUARDIAN || t == EntityTypes.ELDER_GUARDIAN) return true;
        if (m.isInWater() || m.isInLava()) return true;
        return blocked.getOrDefault(a.getUUID(), 0) >= 10;                       // its way to it is shut: shoot instead
    }

    /** allay -> holds its bow now; allay -> tick it last switched */
    final Map<UUID, Boolean> onBow = new HashMap<>();
    final Map<UUID, Integer> switched = new HashMap<>();
    /**
     * Sword or bow, like a good player: the bow for what only a bow can do (see bowBetter), for archers and things far off;
     * the sword once something gets close. It doesn't flip back and forth: it switches at 10 blocks going out and 4 coming in,
     * keeps a weapon at least a second and a half, and taking the other one out costs it a moment.
     */
    boolean chooseBow(ServerPlayer p, Allay a, Mob m, int now) {
        boolean sword = armed(p), bow = hasBow(p);
        if (!bow) return false;
        if (!sword) return true;
        boolean must = bowBetter(a, m);
        boolean cur = onBow.getOrDefault(a.getUUID(), false);
        double d = a.distanceTo(m);
        boolean archer = m instanceof net.minecraft.world.entity.monster.RangedAttackMob;
        boolean want = must || (cur ? d > 4 : d > 10 || (archer && d > 6));
        boolean close = d < 2.5 && !must;                                         // right on top of it: the sword, now
        if (want != cur && !must && !close && now - switched.getOrDefault(a.getUUID(), -100) < 30) want = cur;
        if (want != cur) {
            onBow.put(a.getUUID(), want);
            switched.put(a.getUUID(), now);
            fighting.put(a.getUUID(), Math.max(fighting.getOrDefault(a.getUUID(), 0), now + 6));   // taking the other one out
        }
        return want;
    }
    final Map<UUID, Integer> blocked = new HashMap<>();
    final Map<UUID, Long> asked = new HashMap<>(), lastBowSay = new HashMap<>();
    /** No bow yet, and one would help: it asks you for one (not more than once every five minutes). */
    void ask(ServerPlayer p) {
        long now = System.currentTimeMillis();
        if (now - asked.getOrDefault(p.getUUID(), 0L) < 300_000) return;
        asked.put(p.getUUID(), now);
        c.say(p, "I could get that one much better from a distance... Would you give me a bow? Just once, a plain one is fine, I'll make it my own.");
    }
    boolean shielded(ServerPlayer p) { return isShield(gear(p).getItem(1)); }

    // ------------------------------------------------------------------ fighting along

    /** With a weapon: the monster you just hit, else one coming for you, else one coming for it. It flies there and strikes. */
    /** @return true when it fights with its weapon (else the bow does, if anything) */
    boolean tick(ServerPlayer p, Allay a) {
        if (!c.cfg.allowDefend || "stay".equals(c.pd(p).mode) || !(armed(p) || hasBow(p))) { stop(a); return false; }
        ServerLevel lv = (ServerLevel) a.level();
        Mob target = target(p, a, hasBow(p));
        if (target == null) { stop(a); return false; }
        if (!hasBow(p) && bowBetter(a, target)) ask(p);
        boolean bow = chooseBow(p, a, target, (int) c.tickCount());
        if (!bow && target instanceof Creeper) { stop(a); return false; }              // never with a sword next to a creeper
        fightOn(p, a);
        if (!draw(p, a, gear(p).getItem(bow ? 2 : 0))) { stop(a); return false; }
        fighting.putIfAbsent(a.getUUID(), 0);
        if (!a.isNoAi()) a.setNoAi(true);
        a.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
        Vec3 aim = target.position().add(0, target.getBbHeight() * 0.6, 0);
        Vec3 from = a.position();
        Vec3 off = from.subtract(aim); off = new Vec3(off.x, 0, off.z);
        if (off.lengthSqr() < 1e-4) off = new Vec3(1, 0, 0);
        Vec3 spot = bow ? aim.add(off.normalize().scale(7)).add(0, 2.5, 0)     // with the bow: keeps its distance, a bit above
                        : aim.add(off.normalize().scale(1.1)).add(0, -0.2, 0);
        Vec3 d = spot.subtract(from);
        double len = d.length();
        boolean moved = len <= 0.5;
        if (len > 0.05) {
            Vec3 step = d.scale(Math.min(0.42, len) / len);
            Vec3 n = from.add(step);
            if (Travel.fitsAt(lv, n.x, n.y, n.z)) { a.snapTo(n.x, n.y, n.z, a.getYRot(), a.getXRot()); moved = true; }
            else if (Travel.fitsAt(lv, from.x, from.y + 0.3, from.z)) a.snapTo(from.x, from.y + 0.3, from.z, a.getYRot(), a.getXRot());
        }
        blocked.put(a.getUUID(), moved ? 0 : blocked.getOrDefault(a.getUUID(), 0) + 1);
        a.setDeltaMovement(Vec3.ZERO);
        int now = (int) c.tickCount();
        if (now < fighting.get(a.getUUID())) return true;
        if (bow) { if (a.hasLineOfSight(target) && a.distanceTo(target) < 24) shoot(p, a, target, lv, now); }
        else if (a.distanceTo(target) < 2.4) strike(p, a, target, lv, now);
        return true;
    }

    /** Its own bow: a full draw each second, the arrows are its own (Infinity), it never wears out. */
    void shoot(ServerPlayer p, Allay a, Mob target, ServerLevel lv, int now) {
        ItemStack b = gear(p).getItem(2);
        int power = b.getEnchantments().getLevel(lv.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.POWER));
        double dmg = 2.5 + (power > 0 ? 0.5 * (power + 1) : 0);
        c.arrow(p, a, target, dmg);
        a.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        fighting.put(a.getUUID(), now + 20);
    }

    Mob target(ServerPlayer p, Allay a, boolean bow) {
        double r = bow ? 20 : 12;
        List<Mob> near = p.level().getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(r), m -> m.isAlive() && m instanceof Enemy);
        net.minecraft.world.entity.LivingEntity hit = p.getLastHurtMob();
        if (hit instanceof Mob m && m instanceof Enemy && m.isAlive() && near.contains(m) && p.tickCount - p.getLastHurtMobTimestamp() < 200 && a.hasLineOfSight(m)) return m;
        Mob best = null; double bd = 1e9;
        for (Mob m : near) {
            if (m instanceof Creeper && !bow) continue;                           // it won't go and blow itself up next to you; with its bow it shoots them
            if (m.getTarget() != p && m.getTarget() != a) continue;
            if (!a.hasLineOfSight(m)) continue;
            double dd = m.distanceToSqr(p);
            if (dd < bd) { bd = dd; best = m; }
        }
        return best;
    }

    void strike(ServerPlayer p, Allay a, Mob target, ServerLevel lv, int now) {
        SimpleContainer g = gear(p);
        ItemStack w = g.getItem(0);
        double dmg = 1;
        var mods = w.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (mods != null) for (var e : mods.modifiers()) if (e.attribute().equals(Attributes.ATTACK_DAMAGE)) dmg += e.modifier().amount();
        double speed = 4;
        if (mods != null) for (var e : mods.modifiers()) if (e.attribute().equals(Attributes.ATTACK_SPEED)) speed += e.modifier().amount();
        int cooldown = Math.max(8, (int) Math.round(20 / Math.max(0.5, speed)));
        a.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, true);
        DamageSource src = a.damageSources().mobAttack(a);
        float total = net.minecraft.world.item.enchantment.EnchantmentHelper.modifyDamage(lv, w, target, src, (float) dmg);   // sharpness, smite... as with you
        boolean hurt = target.hurtServer(lv, src, total);
        if (hurt) net.minecraft.world.item.enchantment.EnchantmentHelper.doPostAttackEffectsWithItemSource(lv, target, src, w);   // fire aspect, knockback
        if (hurt) {
            target.push((target.getX() - a.getX()) * 0.25, 0.15, (target.getZ() - a.getZ()) * 0.25);
            lv.playSound(null, a.getX(), a.getY(), a.getZ(), SoundEvents.PLAYER_ATTACK_STRONG, SoundSource.NEUTRAL, 0.8f, 1.4f);
            w.hurtAndBreak(1, lv, null, item -> c.say(p, "My " + w.getHoverName().getString().toLowerCase(Locale.ROOT) + " broke!"));
            g.setChanged();
            if (target.getTarget() == p && rnd.nextInt(3) == 0) target.setTarget(a);   // now and then it draws the monster to itself
        }
        fighting.put(a.getUUID(), now + cooldown);
    }

    /** the fight is over: the sword goes back in its bag (it was only ever a copy in its hand) */
    void stop(Allay a) {
        onBow.remove(a.getUUID());
        if (fighting.remove(a.getUUID()) != null && a.isNoAi()) a.setNoAi(false);   // (sync puts the sword away once the fight is long enough over)
    }
    boolean busy(Allay a) { return fighting.containsKey(a.getUUID()); }

    // ------------------------------------------------------------------ the shield

    /** With a shield it blocks most blows and arrows from the front and the sides. */
    boolean blocks(ServerPlayer owner, Allay a, DamageSource src, float amount) {
        if (owner == null || !shielded(owner)) return false;
        if (src.getEntity() == null && src.getDirectEntity() == null) return false;     // falling, fire, suffocating: no
        if (!recent(a)) { fightOn(owner, a); return false; }                           // caught off guard: the shield comes out now
        if (rnd.nextInt(10) >= 7) return false;
        ServerLevel lv = (ServerLevel) a.level();
        lv.playSound(null, a.getX(), a.getY(), a.getZ(), SoundEvents.SHIELD_BLOCK.value(), SoundSource.NEUTRAL, 0.9f, 1.2f);
        SimpleContainer g = gear(owner);
        ItemStack sh = g.getItem(1);
        sh.hurtAndBreak(1 + (int) Math.floor(amount), lv, null, item -> c.say(owner, "My shield broke!"));
        g.setChanged();
        a.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, true);
        return true;
    }

    /** Its hands from the bag, on any click with an empty hand: no one can take the copy out of its hands. */
    static boolean holdsView(Allay a) { return isView(a.getMainHandItem()) || isView(a.getOffhandItem()); }
}
