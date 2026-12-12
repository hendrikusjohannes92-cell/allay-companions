package nl.studiodrikus.allaycompanions;

import com.mojang.math.Transformation;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.level.LightLayer;
import nl.studiodrikus.allaycompanions.mixin.DisplayInvoker;
import nl.studiodrikus.allaycompanions.mixin.ItemDisplayInvoker;
import nl.studiodrikus.allaycompanions.mixin.TextDisplayInvoker;
import org.joml.Matrix4f;

import java.util.*;

/**
 * A coloured companion. A vanilla client has one allay skin, so the allay itself goes invisible and a copy of it is
 * drawn in its place, piece by piece (head, body, cloak, arms, three-piece wings, glowing eyes): item_displays riding
 * the allay, so they move with it every frame. The pieces are the vanilla model and animation (RigMath) plus more
 * life. Lean on purpose: one grey texture and one model per piece for every colour (the game tints it, so any colour
 * works), pieces only send a pose when it changed, 10 times a second (the client smooths in between), and nothing
 * at all when no player is near. The shoulder bag hangs on a strap looped over the shoulder and the lantern from its
 * handle; both swing with what the body does (Gear). Held items (bow, sword, what it carries) are still drawn by the
 * game from the allay's own hands.
 */
public class ColourRig {
    static final String TAG = "acc_rig";
    /** entity ids whose hands are drawn by the rig: the game's own hand items are not sent for them (EquipmentPacketMixin) */
    public static final java.util.Set<Integer> HIDE_HANDS = java.util.concurrent.ConcurrentHashMap.newKeySet();
    static final Map<String, Integer> DYES = new LinkedHashMap<>();
    static final int VANILLA = 0x5ED3F9;   // the allay's own blue: only a plain (vanilla) allay looks like that, so no colour comes near it
    static {   // bright and soft, like the allay's own glow
        String[][] t = {{"white", "F2FFFD"}, {"orange", "FF963F"}, {"magenta", "F074E6"}, {"light_blue", "A9B8FF"},
            {"yellow", "FFDF5A"}, {"lime", "A7F044"}, {"pink", "FFA2BE"}, {"gray", "878D8F"}, {"light_gray", "BFBFB6"},
            {"cyan", "2EC4A2"}, {"purple", "B658E8"}, {"blue", "4A5EF0"}, {"brown", "CE8F62"}, {"green", "A1CA3D"},
            {"red", "E4554C"}, {"black", "69696F"}, {"rainbow", "FFFFFF"}, {"standard", "5ED3F9"}};   // standard: a companion nobody gave a colour
        for (String[] e : t) DYES.put(e[0], Integer.parseInt(e[1], 16));
    }
    static final int STRAPS = 5;
    static final int EVERY = 2;              // a new pose every 2 ticks; the client interpolates in between
    final Companions c;
    final Map<UUID, Rig> rigs = new HashMap<>();

    static final class Rig {
        UUID allay; String colour;
        final UUID[] parts = new UUID[RigMath.PARTS.length];
        final UUID[] straps = new UUID[STRAPS];
        UUID bag, flap, handle, lantern, name, held, shield;
        boolean handsHidden;
        float ws, wp; double px, py, pz; boolean seen;
        int hold, dance, spin;
        final Gear gear = new Gear();
        final Map<UUID, float[]> sent = new HashMap<>();
        int sky = -1, tint = -1;
        String nameText;
        List<UUID> all() {
            List<UUID> l = new ArrayList<>(Arrays.asList(parts)); l.addAll(Arrays.asList(straps));
            l.add(bag); l.add(flap); l.add(handle); l.add(lantern); l.add(name); l.add(held); l.add(shield);
            return l;
        }
    }

    ColourRig(Companions c) { this.c = c; }

    static String dye(String colour) { return colour != null && DYES.containsKey(colour) ? colour : null; }

    /** the dye for a colour word (Dutch or English) or a team colour name */
    static String dyeOf(String word, String team) {
        Map<String, String> m = Map.ofEntries(
            Map.entry("wit", "white"), Map.entry("oranje", "orange"), Map.entry("roze", "pink"), Map.entry("rose", "pink"),
            Map.entry("lichtblauw", "light_blue"), Map.entry("geel", "yellow"), Map.entry("lichtgroen", "lime"),
            Map.entry("grijs", "gray"), Map.entry("grey", "gray"), Map.entry("lichtgrijs", "light_gray"), Map.entry("paars", "purple"),
            Map.entry("blauw", "blue"), Map.entry("bruin", "brown"), Map.entry("groen", "green"), Map.entry("rood", "red"),
            Map.entry("zwart", "black"), Map.entry("regenboog", "rainbow"), Map.entry("turquoise", "cyan"),
            Map.entry("light_purple", "pink"), Map.entry("dark_purple", "purple"), Map.entry("aqua", "light_blue"),
            Map.entry("dark_aqua", "cyan"), Map.entry("gold", "orange"), Map.entry("dark_green", "green"), Map.entry("dark_red", "red"),
            Map.entry("dark_blue", "blue"), Map.entry("dark_gray", "gray"));
        for (String w : new String[]{word, team}) {
            if (w == null) continue;
            String d = dye(w); if (d != null) return d;
            d = m.get(w); if (d != null) return d;
        }
        return null;
    }

    /** its pieces come with the server's resource pack (Polymer); without it, companions stay plain vanilla allays */
    static final boolean PACK = net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("polymer-resource-pack");

    public boolean coloured(Allay a) { return rigs.containsKey(a.getUUID()); }

    void tick() {
        Set<UUID> seen = new HashSet<>();
        if (c.cfg.costume && PACK) {                                    // every companion wears this body; wild allays stay vanilla
            for (Companions.PlayerData d : c.data.values()) {
                Allay a = d.bonded && !d.away ? c.byId(d) : null;
                String dye = c.cfg.colorBody ? dye(d.body) : null;
                if (dye == null) dye = "standard";                         // no colour asked (or colours off): the allay's own blue
                if (a == null || !a.isAlive() || dye == null || c.hiding.containsKey(a.getUUID())) continue;   // hiding: no body at all
                seen.add(a.getUUID());
                Rig r = rigs.computeIfAbsent(a.getUUID(), k -> { Rig n = new Rig(); n.allay = k; return n; });
                try { update(a, r, dye); } catch (Exception e) { if (c.tickCount() % 200 == 0) AllayCompanions.LOG.error("Allay Companions: coloured body", e); }
            }
        }
        for (Iterator<Map.Entry<UUID, Rig>> it = rigs.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            if (seen.contains(e.getKey())) continue;
            drop(e.getValue(), true);
            it.remove();
        }
        if (c.tickCount() % 200 == 13) sweep();
    }

    void update(Allay a, Rig r, String dye) {
        ServerLevel lv = (ServerLevel) a.level();
        if (!a.isInvisible()) a.setInvisible(true);
        if (a.hasGlowingTag()) a.setGlowingTag(false);
        long now = c.tickCount();

        // the client would work these out for the allay itself: keep them every tick
        double dx = a.getX() - r.px, dy = a.getY() - r.py, dz = a.getZ() - r.pz;
        boolean jumped = r.seen && dx * dx + dy * dy + dz * dz > 16;
        if (jumped) { r.gear.reset(); dx = dy = dz = 0; }
        float target = r.seen ? (float) Math.min(Math.sqrt(dx * dx + dy * dy + dz * dz) * 4, 1) : 0;
        r.ws += (target - r.ws) * 0.4f; r.wp += r.ws;
        r.px = a.getX(); r.py = a.getY(); r.pz = a.getZ(); r.seen = true;
        r.hold = Math.max(0, Math.min(5, r.hold + (!a.getMainHandItem().isEmpty() && !Arms.isView(a.getMainHandItem()) ? 1 : -1)));
        if (a.isDancing()) { r.dance++; r.spin = Math.max(0, Math.min(15, r.spin + (r.dance % 55 < 15 ? 1 : -1))); }
        else { r.dance = 0; r.spin = 0; }

        // nobody close enough to see it: no pieces, no traffic
        ServerPlayer near = null; double best = 1e9;
        for (ServerPlayer p : lv.players()) { double d2 = p.distanceToSqr(a); if (d2 < best) { best = d2; near = p; } }
        if ((near == null || best > 64 * 64) && SelfTest.active == null) { drop(r, false); return; }   // (the self-test's fake players aren't in the level's list)

        boolean fresh = false;
        for (int i = 0; i < r.parts.length; i++) {
            String model = i == RigMath.EYES ? "rig_eyes" : "rig_" + RigMath.PARTS[i];
            UUID old = r.parts[i];
            r.parts[i] = ensureItem(lv, a, r.parts[i], model, i == RigMath.EYES ? Items.GLOWSTONE : Items.PAPER, i == RigMath.BODY ? 0.4f : 0f);
            fresh |= !Objects.equals(old, r.parts[i]);
        }
        for (int i = 0; i < STRAPS; i++) r.straps[i] = ensureItem(lv, a, r.straps[i], "rig_strap_seg", Items.PAPER, 0f);
        r.bag = ensureItem(lv, a, r.bag, "rig_bag", Items.PAPER, 0f);
        r.flap = ensureItem(lv, a, r.flap, "rig_bag_flap", Items.PAPER, 0f);
        r.handle = ensureItem(lv, a, r.handle, "rig_lantern_handle", Items.LANTERN, 0f);
        r.lantern = ensureItem(lv, a, r.lantern, "rig_lantern", Items.LANTERN, 0f);   // a lantern item: shaders light it like one
        r.name = ensureName(lv, a, r.name);
        // its sword and shield: in its hands like a player holds them (the game's own copy in front of it is hidden)
        ItemStack mh = a.getMainHandItem(), oh = a.getOffhandItem();
        boolean drawMain = Arms.isView(mh), drawOff = Arms.isView(oh);
        r.held = handItem(lv, a, r.held, drawMain ? mh : null, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
        r.shield = handItem(lv, a, r.shield, drawOff ? oh : null, ItemDisplayContext.THIRD_PERSON_LEFT_HAND);
        hideHands(lv, a, r, drawMain || drawOff);

        // colour: one tint for all pieces; the rainbow runs through them, a little behind each other
        if (!dye.equals(r.colour) || fresh) { r.colour = dye; r.tint = -1; }
        if ("rainbow".equals(dye)) { if (now % 4 == 0) for (int i = 0; i < RigMath.EYES; i++) tint(lv, r.parts[i], rainbow(now, i)); }
        else if (r.tint != DYES.get(dye)) { r.tint = DYES.get(dye); for (int i = 0; i < RigMath.EYES; i++) tint(lv, r.parts[i], r.tint); }

        RigMath.State st = new RigMath.State();
        st.walkSpeed = r.ws; st.walkPos = r.wp; st.age = a.tickCount; st.hold = r.hold / 5f;
        st.dancing = a.isDancing(); st.spinning = r.dance % 55 < 15; st.spin = r.spin / 15f;
        double[] orient = c.tricks == null ? null : c.tricks.orient(a);
        if (orient != null) { st.yaw = 0; st.orient = orient; } else st.yaw = a.yBodyRot;
        st.attack = a.getSwingAnimation(1f);
        st.headX = a.getXRot();
        st.headY = net.minecraft.util.Mth.wrapDegrees(a.getYHeadRot() - a.yBodyRot);
        Entity any = lv.getEntity(r.parts[RigMath.BODY]);
        if (any == null) return;
        double ox = any.getX() - a.getX(), oy = any.getY() - a.getY(), oz = any.getZ() - a.getZ();
        double[][] m = RigMath.bones(st, ox, oy, oz);
        double[] origin = {a.getX() + ox, a.getY() + oy, a.getZ() + oz};

        // bag and lantern physics run every tick (smooth swings), only their poses are sent less often
        boolean busy = st.hold > 0.3 || r.shield != null;     // a bow, sword or item in its hand: the lantern hangs from its belt
        Gear.Out g = r.gear.step(m[RigMath.BODY], m[RigMath.LARM], origin, busy, -oy);
        if (now % EVERY != 0 && !jumped) return;
        int sky = lv.getBrightness(LightLayer.SKY, BlockPos.containing(a.getEyePosition()));
        boolean light = sky != r.sky; r.sky = sky;
        int sl = light ? sky : -1;
        for (int i = 0; i < r.parts.length; i++) pose(lv, r, r.parts[i], m[i], sl);
        for (int i = 0; i < STRAPS; i++) pose(lv, r, r.straps[i], g.straps[i], sl);
        pose(lv, r, r.bag, g.bag, sl);
        pose(lv, r, r.flap, g.flap, sl);
        pose(lv, r, r.handle, g.handle, sl);
        pose(lv, r, r.lantern, g.lantern, sl);
        if (r.held != null) pose(lv, r, r.held, hand(m[RigMath.RARM], 1), sl);
        if (r.shield != null) pose(lv, r, r.shield, hand(m[RigMath.LARM], -1), sl);

        // name tag: same text, same place as the allay's own
        if (lv.getEntity(r.name) instanceof Display.TextDisplay td) {
            Component nm = a.getCustomName();
            boolean show = nm != null && a.isCustomNameVisible();
            String txt = show ? nm.getString() + "|" + nm.getStyle() : "";
            if (!txt.equals(r.nameText)) {
                ((TextDisplayInvoker) td).acc$text(show ? nm : Component.empty());
                ((TextDisplayInvoker) td).acc$background(show ? 0x40000000 : 0);
                ((DisplayInvoker) td).acc$transformation(new Transformation(new Matrix4f().translation(0, (float) (0.6 + 0.5 - 0.25 - oy), 0)));
                r.nameText = txt;
            }
        }
    }

    /** where an item sits in its hand, as ItemInHandLayer puts it for a player (scaled to the allay's short arm) */
    static double[] hand(double[] arm, int side) {
        double[] w = RigMath.mul(arm, RigMath.s(1, -1, -1));                    // the arm in blocks
        w = RigMath.mul(w, RigMath.rx(Math.toRadians(-90)));
        w = RigMath.mul(w, RigMath.ry(Math.PI));
        w = RigMath.mul(w, RigMath.t(side * 0.01, 0.06, -0.2));
        w = RigMath.mul(w, RigMath.s(0.6, 0.6, 0.6));
        return RigMath.mul(w, RigMath.ry(Math.PI));                              // undo ItemDisplayRenderer's turn
    }

    UUID handItem(ServerLevel lv, Allay a, UUID id, ItemStack want, ItemDisplayContext ctx) {
        Entity e = id == null ? null : lv.getEntity(id);
        if (want == null) { if (e != null) e.discard(); return null; }
        if (e instanceof Display.ItemDisplay d && d.isAlive() && d.getVehicle() == a) {
            if (!ItemStack.isSameItemSameComponents(((ItemDisplayInvoker) d).acc$getItem(), want)) ((ItemDisplayInvoker) d).acc$item(want.copyWithCount(1));
            return id;
        }
        if (e != null) e.discard();
        Display.ItemDisplay d = EntityTypes.ITEM_DISPLAY.create(lv, EntitySpawnReason.COMMAND);
        if (d == null) return null;
        d.snapTo(a.getX(), a.getY(), a.getZ(), 0, 0);
        d.addTag(TAG);
        ((ItemDisplayInvoker) d).acc$item(want.copyWithCount(1));
        ((ItemDisplayInvoker) d).acc$context(ctx);
        DisplayInvoker di = (DisplayInvoker) d;
        di.acc$viewRange(1.0f);
        di.acc$transformation(new Transformation(new Matrix4f().scaling(0)));
        lv.addFreshEntity(d);
        d.startRiding(a, true, false);
        return d.getUUID();
    }

    /** tell the players around what to show in its hands, once, whenever that changes */
    void hideHands(ServerLevel lv, Allay a, Rig r, boolean hide) {
        if (hide == r.handsHidden) return;
        r.handsHidden = hide;
        if (hide) HIDE_HANDS.add(a.getId()); else HIDE_HANDS.remove(a.getId());
        lv.getChunkSource().sendToTrackingPlayers(a, new net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket(a.getId(), java.util.List.of(
                com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.MAINHAND, a.getMainHandItem().copy()),
                com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.OFFHAND, a.getOffhandItem().copy()))));
    }

    static int rainbow(long t, int piece) {
        float h = ((t * 0.006f) + piece * 0.035f) % 1f;
        java.awt.Color col = java.awt.Color.getHSBColor(h, 0.55f, 1f);
        return col.getRGB() & 0xFFFFFF;
    }

    // ---- displays ----

    UUID ensureItem(ServerLevel lv, Allay a, UUID id, String model, net.minecraft.world.item.Item base, float shadow) {
        Entity e = id == null ? null : lv.getEntity(id);
        if (e instanceof Display.ItemDisplay d && d.isAlive() && d.getVehicle() == a) return id;
        if (e != null) e.discard();
        Display.ItemDisplay d = EntityTypes.ITEM_DISPLAY.create(lv, EntitySpawnReason.COMMAND);
        if (d == null) return null;
        d.snapTo(a.getX(), a.getY(), a.getZ(), 0, 0);
        d.addTag(TAG);
        ItemStack s = new ItemStack(base);
        s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("allay_companions", model));
        ((ItemDisplayInvoker) d).acc$item(s);
        ((ItemDisplayInvoker) d).acc$context(ItemDisplayContext.NONE);
        DisplayInvoker di = (DisplayInvoker) d;
        di.acc$viewRange(1.0f);
        di.acc$brightness(new Brightness(15, 15));         // AllayRenderer: block light is always 15
        if (shadow > 0) { di.acc$shadowRadius(shadow); di.acc$shadowStrength(1.0f); }   // an invisible mob casts no shadow of its own
        di.acc$transformation(new Transformation(new Matrix4f().scaling(0)));
        lv.addFreshEntity(d);
        d.startRiding(a, true, false);
        return d.getUUID();
    }

    void tint(ServerLevel lv, UUID id, int rgb) {
        if (id == null || !(lv.getEntity(id) instanceof Display.ItemDisplay d)) return;
        ItemStack s = ((ItemDisplayInvoker) d).acc$getItem().copy();
        s.set(DataComponents.DYED_COLOR, new DyedItemColor(rgb));
        ((ItemDisplayInvoker) d).acc$item(s);
    }

    UUID ensureName(ServerLevel lv, Allay a, UUID id) {
        Entity e = id == null ? null : lv.getEntity(id);
        if (e instanceof Display.TextDisplay d && d.isAlive() && d.getVehicle() == a) return id;
        if (e != null) e.discard();
        Display.TextDisplay d = EntityTypes.TEXT_DISPLAY.create(lv, EntitySpawnReason.COMMAND);
        if (d == null) return null;
        d.snapTo(a.getX(), a.getY(), a.getZ(), 0, 0);
        d.addTag(TAG);
        ((DisplayInvoker) d).acc$billboard(Display.BillboardConstraints.CENTER);
        ((TextDisplayInvoker) d).acc$text(Component.empty());
        ((TextDisplayInvoker) d).acc$background(0);
        lv.addFreshEntity(d);
        d.startRiding(a, true, false);
        return d.getUUID();
    }

    static Matrix4f matrix(double[] r) {   // row-major doubles -> JOML (column-major)
        return new Matrix4f(
            (float) r[0], (float) r[4], (float) r[8], (float) r[12],
            (float) r[1], (float) r[5], (float) r[9], (float) r[13],
            (float) r[2], (float) r[6], (float) r[10], (float) r[14],
            (float) r[3], (float) r[7], (float) r[11], (float) r[15]);
    }

    /** send a pose only if it changed enough to see (a hovering allay that sways still sends, a still one doesn't) */
    void pose(ServerLevel lv, Rig r, UUID id, double[] m, int sky) {
        if (id == null || m == null || !(lv.getEntity(id) instanceof Display d)) return;
        DisplayInvoker di = (DisplayInvoker) d;
        if (sky >= 0) di.acc$brightness(new Brightness(15, sky));
        float[] last = r.sent.get(id);
        boolean same = last != null;
        if (same) for (int i = 0; i < 12; i++) if (Math.abs(last[i] - m[i]) > 0.0015) { same = false; break; }
        if (same) return;
        float[] f = new float[12]; for (int i = 0; i < 12; i++) f[i] = (float) m[i];
        r.sent.put(id, f);
        di.acc$transformation(new Transformation(matrix(m)));
        di.acc$interpolation(EVERY);
        di.acc$interpolationStart(0);
    }

    void drop(Rig r, boolean visibleAgain) {
        for (ServerLevel lv : c.serverRef().getAllLevels()) {
            for (UUID id : r.all()) if (id != null) { Entity e = lv.getEntity(id); if (e != null) e.discard(); }
            if (visibleAgain && lv.getEntity(r.allay) instanceof Allay a) a.setInvisible(false);
            if (r.handsHidden && lv.getEntity(r.allay) instanceof Allay a) hideHands(lv, a, r, false);
        }
        Arrays.fill(r.parts, null); Arrays.fill(r.straps, null);
        r.bag = r.flap = r.handle = r.lantern = r.name = r.held = r.shield = null; r.nameText = null; r.sky = -1; r.tint = -1; r.sent.clear();
    }

    /** pieces without their allay (a crash, an old build): gone */
    void sweep() {
        Set<UUID> ours = new HashSet<>();
        for (Rig r : rigs.values()) ours.addAll(r.all());
        for (var p : c.serverRef().getPlayerList().getPlayers())
            for (Entity e : ((ServerLevel) p.level()).getEntitiesOfClass(Display.class, p.getBoundingBox().inflate(96), x -> x.entityTags().contains(TAG)))
                if (!ours.contains(e.getUUID())) e.discard();
    }

    void clear() {
        for (Rig r : rigs.values()) drop(r, true);
        rigs.clear();
    }
}
