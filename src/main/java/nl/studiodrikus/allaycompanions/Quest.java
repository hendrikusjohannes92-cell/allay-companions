package nl.studiodrikus.allaycompanions;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.util.*;

/**
 * The Wizard of the Gorge: new players earn their companion. Every Verdon gorge (generated with the world, or built by
 * an admin) is a quest site:
 *  1. An allay (a spirit at the gorge, or any allay you try to befriend) tells the story and points to the nearest gorge.
 *  2. Find the baby vulture that fell from its nest onto a ledge, and pick it up (right-click it).
 *  3. Carry it to the nest on the rim: the vultures dive to the Wizard's cave and the magic wall breaks.
 *  4. Fight the Wizard (boss bar; vexes, teleports, mirror images, darkness). He gets stronger with every player there.
 *  5. He falls, the cages break, and a freed allay chooses each new player who fought: their companion.
 * Players who already have a companion are never affected.
 */
final class Quest {
    final Companions c;
    Quest(Companions c) { this.c = c; load(); }

    static final String BABY = "ac_baby", BABY_HIT = "ac_baby_hit", NEST_BABY = "ac_nest_baby", WIZARD = "ac_wizard", IMAGE = "ac_wizard_image",
            CAGED = "ac_caged", MINION = "ac_wizard_vex", GORGE_SPIRIT = "ac_gorge_spirit";
    static final int LAIR_R = 9;
    static final TagKey<Structure> GORGES = TagKey.create(Registries.STRUCTURE, Identifier.fromNamespaceAndPath("allay_companions", "verdon_gorges"));

    static final class Site {
        String dim = "minecraft:overworld";
        BlockPos nest, ledge, lair, entrance, center;
        int dx, dz = 1, index;
        boolean ready, vultures;
        UUID wizard; int fightTick, lastTeleport, lastImages, lastVex, lastDark, emptyFor, teleports, maxHp;
        final Set<UUID> fighters = new LinkedHashSet<>();
        final Map<UUID, Integer> images = new HashMap<>();
        String key() { return lair.getX() + "," + lair.getY() + "," + lair.getZ(); }
        BlockPos cage(int i) { return lair.offset(dx * (LAIR_R - 2) - dz * i * 4, 0, dz * (LAIR_R - 2) + dx * i * 4); }
    }
    final List<Site> sites = new ArrayList<>();
    int tick;
    final List<ServerPlayer> extraPlayers = new ArrayList<>();      // fake players in the self-test

    boolean active() { return c.cfg.questRequired && (GorgeStructure.ENABLED || !sites.isEmpty()); }
    ServerLevel level(Site s) { return c.levelOf(s.dim); }
    String in(ServerLevel lv) { return "execute in " + lv.dimension().identifier() + " run "; }

    // ---------------------------------------------------------------- saving
    void load() {
        try {
            var f = c.dirRef().resolve("quest.json");
            if (!Files.exists(f)) return;
            var root = JsonParser.parseString(Files.readString(f));
            JsonArray arr = root.isJsonArray() ? root.getAsJsonArray() : new JsonArray();
            if (root.isJsonObject()) arr.add(root);
            for (var e : arr) {
                JsonObject o = e.getAsJsonObject();
                if (o.has("built") && !o.get("built").getAsBoolean()) continue;
                Site s = new Site();
                s.dim = o.get("dim").getAsString(); s.nest = pos(o, "nest"); s.ledge = pos(o, "ledge"); s.lair = pos(o, "lair"); s.entrance = pos(o, "entrance");
                s.center = o.has("center") ? pos(o, "center") : s.lair;
                s.dx = o.has("dx") ? o.get("dx").getAsInt() : 0; s.dz = o.has("dz") ? o.get("dz").getAsInt() : 1;
                s.ready = o.has("ready") && o.get("ready").getAsBoolean();
                s.vultures = o.has("vultures") && o.get("vultures").getAsBoolean();
                s.index = sites.size(); sites.add(s);
            }
        } catch (Exception e) { AllayCompanions.LOG.warn("Could not read quest.json", e); }
    }
    void save() {
        try {
            JsonArray arr = new JsonArray();
            for (Site s : sites) {
                JsonObject o = new JsonObject();
                o.addProperty("dim", s.dim); put(o, "nest", s.nest); put(o, "ledge", s.ledge); put(o, "lair", s.lair); put(o, "entrance", s.entrance); put(o, "center", s.center);
                o.addProperty("dx", s.dx); o.addProperty("dz", s.dz); o.addProperty("ready", s.ready); o.addProperty("vultures", s.vultures);
                arr.add(o);
            }
            Files.writeString(c.dirRef().resolve("quest.json"), arr.toString());
        } catch (Exception e) { AllayCompanions.LOG.warn("Could not save quest.json", e); }
    }
    static BlockPos pos(JsonObject o, String k) {
        if (!o.has(k)) return null;
        var a = o.getAsJsonArray(k); return new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
    }
    static void put(JsonObject o, String k, BlockPos p) {
        if (p == null) return;
        var a = new JsonArray(); a.add(p.getX()); a.add(p.getY()); a.add(p.getZ()); o.add(k, a);
    }

    Site siteAt(BlockPos lair) { for (Site s : sites) if (s.lair.distManhattan(lair) < 4) return s; return null; }
    Site siteOf(ServerPlayer p) {
        String k = c.pd(p).questSite;
        if (k != null) for (Site s : sites) if (s.key().equals(k)) return s;
        return null;
    }
    /** Sites wake from this far away, measured flat: the nest sits ~170 blocks above the centre, and the vultures over the gorge should be seen from the rim and beyond. */
    static final int WAKE = 256;
    static double flat2(BlockPos a, BlockPos b) { double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ(); return dx * dx + dz * dz; }
    Site nearest(ServerPlayer p, double max) {
        Site best = null; double bd = max;
        for (Site s : sites) {
            if (level(s) != p.level()) continue;
            double d = Math.sqrt(flat2(p.blockPosition(), s.center));
            if (d < bd) { bd = d; best = s; }
        }
        return best;
    }

    // ---------------------------------------------------------------- building a site by hand (admins, the self-test)
    void fill(ServerLevel lv, BlockPos a, BlockPos b, String block) {
        c.run(in(lv) + String.format(Locale.ROOT, "fill %d %d %d %d %d %d %s", a.getX(), a.getY(), a.getZ(), b.getX(), b.getY(), b.getZ(), block));
    }
    void set(ServerLevel lv, BlockPos a, String block) { c.run(in(lv) + String.format(Locale.ROOT, "setblock %d %d %d %s", a.getX(), a.getY(), a.getZ(), block)); }

    Site build(ServerLevel lv, BlockPos o) {
        for (int cx = (o.getX() - 32) >> 4; cx <= (o.getX() + 32) >> 4; cx++) for (int cz = (o.getZ() - 8) >> 4; cz <= (o.getZ() + 44) >> 4; cz++) lv.getChunk(cx, cz);
        Site s = new Site();
        s.dim = lv.dimension().identifier().toString(); s.dx = 0; s.dz = 1;
        fill(lv, o.offset(-4, -1, -4), o.offset(4, 14, 4), "minecraft:stone");
        fill(lv, o.offset(-4, 15, -4), o.offset(4, 15, 4), "minecraft:stone");
        for (Nest.Part q : Nest.design(o.getX() * 31L + o.getZ())) {
            BlockPos at = o.offset(q.dx(), 16 + q.dy(), q.dz());
            if (q.state() == null) { if (lv.getBlockState(at).canBeReplaced()) lv.setBlock(at, Blocks.COARSE_DIRT.defaultBlockState(), 2); }
            else if (Math.hypot(q.dx(), q.dz()) <= 4.2) lv.setBlock(at, q.state(), 2);
        }
        s.nest = o.offset(0, 16, 0);
        set(lv, o.offset(6, 6, 0), "minecraft:stone");                 // one block of rock jutting out of the wall
        s.ledge = o.offset(6, 7, 0);
        BlockPos L = o.offset(0, -14, 24);
        fill(lv, L.offset(-LAIR_R - 2, -2, -LAIR_R - 2), L.offset(LAIR_R + 2, 8, LAIR_R + 2), "minecraft:deepslate");
        fill(lv, L.offset(-LAIR_R, 0, -LAIR_R), L.offset(LAIR_R, 6, LAIR_R), "minecraft:air");
        fill(lv, L.offset(-LAIR_R, -1, -LAIR_R), L.offset(LAIR_R, -1, LAIR_R), "minecraft:polished_blackstone_bricks");
        set(lv, L.below(), "minecraft:lodestone");
        for (int[] k : new int[][]{{-6, -6}, {6, -6}, {-6, 6}, {6, 6}}) set(lv, L.offset(k[0], 5, k[1]), "minecraft:soul_lantern[hanging=true]");
        s.lair = L.immutable(); s.center = o.immutable();
        BlockPos top = o.offset(0, 0, 8);
        for (int i = 0; i <= 14; i++) {
            BlockPos q = top.offset(0, -i, i);
            fill(lv, q.offset(-1, 0, 0), q.offset(0, 2, 0), "minecraft:air");
            fill(lv, q.offset(-1, -1, 0), q.offset(0, -1, 0), "minecraft:deepslate_tiles");
        }
        s.entrance = top.offset(0, -3, 3).immutable();
        Site old = siteAt(s.lair); if (old != null) sites.remove(old);
        s.index = sites.size(); sites.add(s);
        sealEntrance(lv, s, true);
        prepare(s);
        save();
        AllayCompanions.LOG.info("Allay Companions: quest site built at {} (nest {}, ledge {}, lair {})", o.toShortString(), s.nest.toShortString(), s.ledge.toShortString(), s.lair.toShortString());
        return s;
    }

    /** Whether the ledge's rock is part of a wall (rock 2-3 blocks to one side of it), not a lump floating in the air. */
    static boolean againstWall(ServerLevel lv, BlockPos ledge) {
        BlockPos b = ledge.below();
        for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int k = 2; k <= 3; k++) if (lv.getBlockState(b.relative(dir, k)).isSolid()) return true;
        return false;
    }

    /** The ledge is planned from the canyon's shape; where the real wall stands elsewhere (a bend, a cave, another mod's terrain),
     *  the ledge moves to the nearest real wall at about the same height, with open air in front: a block of rock jutting out of it. */
    void fixLedge(ServerLevel lv, Site s) {
        if (againstWall(lv, s.ledge)) return;
        BlockPos c = s.center; int y0 = s.ledge.getY();
        for (int r = 3; r <= 40; r++) for (int dy : new int[]{0, -1, 1, -2, 2, -3, 3, -4, 4, -5, 5, -6, 6}) {
            for (int a = -r; a <= r; a++) for (int e = 0; e < 4; e++) {
                int x = c.getX() + (e == 0 ? a : e == 1 ? r : e == 2 ? -a : -r), z = c.getZ() + (e == 0 ? -r : e == 1 ? a : e == 2 ? r : -a);
                BlockPos p = new BlockPos(x, y0 + dy, z), b = p.below();
                if (!lv.getBlockState(p).isAir() || !lv.getBlockState(p.above()).isAir() || !lv.getBlockState(b).isAir()) continue;
                for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    boolean wall = true;
                    for (int k = 1; k <= 3 && wall; k++) { net.minecraft.world.level.block.state.BlockState w = lv.getBlockState(b.relative(dir, k)); wall = w.isSolidRender() && !w.hasBlockEntity(); }
                    if (!wall || !lv.getBlockState(b.relative(dir.getOpposite())).isAir() || !lv.getBlockState(b.below()).isAir()) continue;
                    net.minecraft.world.level.block.state.BlockState rock = lv.getBlockState(b.relative(dir, 1));
                    if (rock.is(net.minecraft.tags.BlockTags.DIRT) || rock.is(net.minecraft.tags.BlockTags.LEAVES) || rock.is(net.minecraft.tags.BlockTags.LOGS)) rock = Blocks.STONE.defaultBlockState();
                    lv.setBlock(b, rock, 3);
                    AllayCompanions.LOG.info("Allay Companions: the baby vulture's ledge moved to a real wall at {}", p.toShortString());
                    s.ledge = p.immutable(); save();
                    return;
                }
            }
        }
    }

    /** First time a player comes near: the caged allays, the baby, a spirit at the rim and the vultures over the gorge. */
    void prepare(Site s) {
        ServerLevel lv = level(s);
        if (lv == null) return;
        if (s.nest.getY() < -900) {                                          // generated: find the nest on the rim
            lv.getChunk(s.nest.getX() >> 4, s.nest.getZ() >> 4);           // (load it: a height read from an unloaded chunk is the bottom of the world)
            int h = lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, s.nest.getX(), s.nest.getZ());
            int y = h;
            boolean found = false;
            for (int k = -1; k < 12 && !found; k++) if (lv.getBlockState(new BlockPos(s.nest.getX(), h - k, s.nest.getZ())).is(Blocks.CARPET.brown())) { y = h - k; found = true; }
            for (int k = 0; k < 10 && !found; k++) if (lv.getBlockState(new BlockPos(s.nest.getX() + 2, h - k, s.nest.getZ())).is(Blocks.HAY_BLOCK)) { y = h - k; found = true; }   // an older nest
            s.nest = new BlockPos(s.nest.getX(), y, s.nest.getZ());
        }
        fixLedge(lv, s);
        rebuildCages(lv, s);
        resetBaby(lv, s);
        c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"%s\",\"%s\"],NoAI:1b,NoGravity:1b,PersistenceRequired:1b,Invulnerable:1b}",
                s.nest.getX() + 3.5, s.nest.getY() + 1.6, s.nest.getZ() + .5, Companions.SPIRIT, GORGE_SPIRIT));
        vultures(lv, s);
        s.ready = true; save();
    }

    /** Griffon vultures for this gorge: real animals now (see Vultures), four to start with. */
    void vultures(ServerLevel lv, Site s) { c.vultures.spawn(lv, s); }

    void sealEntrance(ServerLevel lv, Site s, boolean seal) {
        int px = -s.dz, pz = s.dx;
        for (int w = -1; w <= 1; w++) for (int y = 0; y <= 2; y++) {
            BlockPos q = s.entrance.offset(px * w, y, pz * w);
            if (seal || lv.getBlockState(q).is(Blocks.CRYING_OBSIDIAN)) lv.setBlockAndUpdate(q, seal ? Blocks.CRYING_OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState());
        }
        if (!seal) c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:reverse_portal %.1f %.1f %.1f 0.8 1 0.8 0.05 80 force", s.entrance.getX() + 0.5, s.entrance.getY() + 1.0, s.entrance.getZ() + 0.5));
    }
    boolean sealed(ServerLevel lv, Site s) { return lv.getBlockState(s.entrance).is(Blocks.CRYING_OBSIDIAN); }

    /** The tunnel is planned from the massif's shape; where the real mountainside is higher (other terrain mods, a bend in the slope)
     *  its mouth can end inside the rock. Dig it on, past the magic wall, until it comes out under the open sky. */
    void openTunnel(ServerLevel lv, Site s) {
        int ox = -s.dx, oz = -s.dz, px = -s.dz, pz = s.dx, dug = 0;
        for (int k = 1; k <= 24; k++) {
            BlockPos q = s.entrance.offset(ox * k, 0, oz * k);
            lv.getChunk(q.getX() >> 4, q.getZ() >> 4);
            boolean open = true;
            for (int w = -1; w <= 1; w++) for (int y = 0; y <= 2; y++) { net.minecraft.world.level.block.state.BlockState st = lv.getBlockState(q.offset(px * w, y, pz * w)); if (!st.isAir() && !st.canBeReplaced()) open = false; }
            if (k == 1 && !open) return;                                  // not a generated tunnel running on past the wall (a hand-built site): leave it
            if (!open) for (int w = -1; w <= 1; w++) for (int y = 0; y <= 2; y++) {
                BlockPos b = q.offset(px * w, y, pz * w);
                net.minecraft.world.level.block.state.BlockState st = lv.getBlockState(b);
                if (st.isAir() || st.canBeReplaced()) continue;
                if (st.hasBlockEntity()) continue;
                lv.destroyBlock(b, false); dug++;
            }
            if (open && lv.canSeeSky(q.above(2))) break;
        }
        if (dug > 0) AllayCompanions.LOG.info("Allay Companions: dug {} blocks to open the tunnel to the Wizard's lair at {}", dug, s.entrance.toShortString());
    }

    void rebuildCages(ServerLevel lv, Site s) {
        for (Allay a : lv.getEntitiesOfClass(Allay.class, new AABB(s.lair).inflate(LAIR_R + 2), a -> a.entityTags().contains(CAGED))) a.discard();
        for (int i = -1; i <= 1; i++) {
            BlockPos k = s.cage(i);
            for (BlockPos q : BlockPos.betweenClosed(k.offset(-1, 0, -1), k.offset(1, 2, 1)))
                lv.setBlockAndUpdate(q, (q.getX() == k.getX() && q.getZ() == k.getZ() && q.getY() < k.getY() + 2) ? Blocks.AIR.defaultBlockState() : Blocks.IRON_BARS.defaultBlockState());
            c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"%s\"],NoAI:1b,NoGravity:1b,PersistenceRequired:1b,Invulnerable:1b,Glowing:1b}",
                    k.getX() + .5, k.getY() + .6, k.getZ() + .5, CAGED));
        }
    }
    void openCages(ServerLevel lv, Site s) {
        for (int i = -1; i <= 1; i++) {
            BlockPos k = s.cage(i);
            for (BlockPos q : BlockPos.betweenClosed(k.offset(-1, 0, -1), k.offset(1, 2, 1)))
                if (lv.getBlockState(q).is(Blocks.IRON_BARS)) lv.destroyBlock(q, false);
        }
        c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:block.amethyst_block.resonate master @a %d %d %d 2 1", s.lair.getX(), s.lair.getY(), s.lair.getZ()));
    }

    String babyNbt(String tag) {
        return "{Tags:[\"" + tag + "\"],item_display:\"fixed\",billboard:\"vertical\",transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[0f,0.3f,0f],scale:[0.45f,0.45f,0.45f]},"
                + "item:{id:\"minecraft:paper\",count:1,components:{\"minecraft:item_model\":\"allay_companions:vulture_perch\"}}}";
    }
    void resetBaby(ServerLevel lv, Site s) {
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.ledge).inflate(3), e -> e.entityTags().contains(BABY) || e.entityTags().contains(BABY_HIT))) e.discard();
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.nest).inflate(4), e -> e.entityTags().contains(NEST_BABY))) e.discard();
        c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:item_display %.1f %.1f %.1f %s", s.ledge.getX() + .5, s.ledge.getY() + 0.0, s.ledge.getZ() + .5, babyNbt(BABY)));
        c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:interaction %.1f %.1f %.1f {Tags:[\"%s\"],width:0.9f,height:0.9f,response:1b}",
                s.ledge.getX() + .5, s.ledge.getY() + 0.0, s.ledge.getZ() + .5, BABY_HIT));
    }
    boolean babyOnLedge(ServerLevel lv, Site s) {
        return !lv.getEntitiesOfClass(Entity.class, new AABB(s.ledge).inflate(2), e -> e.entityTags().contains(BABY_HIT)).isEmpty();
    }

    static ItemStack babyItem() {
        ItemStack st = new ItemStack(Items.PAPER);
        st.set(net.minecraft.core.component.DataComponents.ITEM_MODEL, Identifier.parse("allay_companions:vulture_perch"));
        st.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, net.minecraft.network.chat.Component.literal("Baby vulture").withStyle(net.minecraft.ChatFormatting.GOLD));
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag(); t.putBoolean("ac_baby_vulture", true);
        st.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t));
        return st;
    }
    static boolean isBaby(ItemStack st) {
        var cd = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return cd != null && cd.copyTag().getBooleanOr("ac_baby_vulture", false);
    }
    static boolean hasBaby(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (isBaby(p.getInventory().getItem(i))) return true;
        return false;
    }
    static void takeBaby(ServerPlayer p) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (isBaby(p.getInventory().getItem(i))) p.getInventory().setItem(i, ItemStack.EMPTY);
    }

    // ---------------------------------------------------------------- the story
    final Map<UUID, Long> lastHint = new HashMap<>();
    void tell(ServerPlayer p, String text) {
        if (Companions.SAY_HOOK != null) Companions.SAY_HOOK.accept(p, text);
        AllayCompanions.LOG.info("[allay spirit -> {}] {}", p.getName().getString(), text);
        JsonObject m = new JsonObject(); m.addProperty("text", "~ " + text); m.addProperty("color", "light_purple"); m.addProperty("italic", true);
        c.run("tellraw " + p.getName().getString() + " " + m);
    }

    /** The nearest gorge: a known site, or one the world will generate there (found like /locate). */
    BlockPos nearestGorge(ServerPlayer p) {
        Site s = nearest(p, 3000);
        if (s != null) return s.center;
        if (!GorgeStructure.ENABLED || p.level().dimension() != Level.OVERWORLD) return null;
        try {
            Verdon v = Verdon.of(((ServerLevel) p.level()).getChunkSource().randomState());
            if (v == null) return null;
            Verdon.Massif best = null; double bd = 1e18;
            for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
                Verdon.Massif m = v.cell(Math.floorDiv(p.getBlockX(), v.cellSize()) + a, Math.floorDiv(p.getBlockZ(), v.cellSize()) + b);
                if (m == Verdon.NONE) continue;
                double d = Math.hypot(m.sx - p.getX(), m.sz - p.getZ());
                if (d < bd) { bd = d; best = m; }
            }
            return best == null ? null : new BlockPos((int) best.sx, 64, (int) best.sz);
        } catch (Exception e) { return null; }
    }

    boolean gate(ServerPlayer p) {
        Companions.PlayerData d = c.pd(p);
        if (!active() || d.bonded || d.quest >= 4) return false;
        if (d.quest == 0) {
            BlockPos g = nearestGorge(p);
            if (g == null) return false;                                   // no gorge anywhere: the old way
            d.quest = 1; d.questX = g.getX(); d.questZ = g.getZ(); c.saveData();
            tell(p, "We are the allays of the gorges. The Wizard of the Gorge stole our light and locked our brothers and sisters in his cave.");
            tell(p, "Only the vultures know where he hides. One of their little ones fell from the nest onto a ledge... Find it, and bring it home!");
            tell(p, "The nearest gorge is near " + g.getX() + " " + g.getZ() + " (" + (int) Math.hypot(g.getX() - p.getX(), g.getZ() - p.getZ())
                    + " blocks " + compass(p.position(), Vec3.atCenterOf(g)) + "). Look for vultures circling over it.");
        } else if (System.currentTimeMillis() - lastHint.getOrDefault(p.getUUID(), 0L) > 20_000) {
            lastHint.put(p.getUUID(), System.currentTimeMillis());
            Site s = siteOf(p);
            tell(p, switch (d.quest) {
                case 1 -> s != null ? "We can't follow you yet. The baby vulture is on a ledge near " + s.ledge.getX() + " " + s.ledge.getZ() + "!"
                        : "We can't follow you yet. Find the gorge near " + d.questX + " " + d.questZ + " and the baby vulture there!";
                case 2 -> "Bring the little one back to its nest on the rim!";
                default -> "Free us from the Wizard! His cave is near " + (s != null ? s.lair.getX() + " " + s.lair.getZ() : d.questX + " " + d.questZ) + ".";
            });
        }
        return true;
    }

    boolean pickUp(ServerPlayer p) {
        Companions.PlayerData d = c.pd(p);
        if (!active() || d.bonded) return false;
        Site s = null;
        for (Site x : sites) if (level(x) == p.level() && p.blockPosition().distSqr(x.ledge) < 64) s = x;
        if (s == null) return false;
        ServerLevel lv = level(s);
        if (d.quest == 0) { d.quest = 1; tell(p, "A baby vulture! It must have fallen from its nest on the rim above..."); }
        if (d.quest != 1 && !(d.quest == 2 && !hasBaby(p))) { tell(p, "The little vulture peeps at you. It looks happy where it is."); return true; }
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.ledge).inflate(3), e -> e.entityTags().contains(BABY) || e.entityTags().contains(BABY_HIT))) e.discard();
        Companions.handTo(p, babyItem());
        d.quest = 2; d.questSite = s.key(); c.saveData();
        c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:entity.parrot.ambient neutral @a %d %d %d 1 1.6", s.ledge.getX(), s.ledge.getY(), s.ledge.getZ()));
        tell(p, "You carefully pick up the baby vulture. It's warm and peeping. Bring it to the nest on the rim above!");
        return true;
    }

    /**
     * The quest pieces of a gorge (the spirit at the rim, the baby on its ledge, the caged allays) are only there while
     * someone new is around: a player without an allay near the gorge, or one whose quest runs here. Otherwise they go,
     * and a rescued baby in the nest grows into a young vulture of the gorge. Called by Vultures every five seconds
     * for a loaded gorge with a player near it.
     */
    void tidy(ServerLevel lv, Site s) {
        if (!s.ready || s.wizard != null || !noOneCarrying(s) || SelfTest.active != null) return;   // a fight or a rescue on its way (or the self-test): leave everything
        boolean needed = false;
        for (ServerPlayer q : lv.players()) {
            Companions.PlayerData d = c.pd(q);
            if (d.bonded || d.quest >= 4) continue;
            if (flat2(q.blockPosition(), s.center) < WAKE * WAKE || s.key().equals(d.questSite)) { needed = true; break; }
        }
        AABB around = new AABB(s.center).inflate(300, 400, 300);
        if (needed) {
            if (!babyOnLedge(lv, s) && lv.getEntitiesOfClass(Entity.class, new AABB(s.nest).inflate(4), e -> e.entityTags().contains(NEST_BABY)).isEmpty()) resetBaby(lv, s);
            if (lv.getEntitiesOfClass(Allay.class, new AABB(s.lair).inflate(LAIR_R + 2), a -> a.entityTags().contains(CAGED)).isEmpty() && !sealed(lv, s)) rebuildCages(lv, s);
            if (lv.getEntitiesOfClass(Allay.class, around, a -> a.entityTags().contains(GORGE_SPIRIT)).isEmpty())
                c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"%s\",\"%s\"],NoAI:1b,NoGravity:1b,PersistenceRequired:1b,Invulnerable:1b}",
                        s.nest.getX() + 3.5, s.nest.getY() + 1.6, s.nest.getZ() + .5, Companions.SPIRIT, GORGE_SPIRIT));
            return;
        }
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.ledge).inflate(3), e -> e.entityTags().contains(BABY) || e.entityTags().contains(BABY_HIT))) e.discard();
        for (Allay a : lv.getEntitiesOfClass(Allay.class, around, a -> a.entityTags().contains(GORGE_SPIRIT) || a.entityTags().contains(CAGED))) a.discard();
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.nest).inflate(4), e -> e.entityTags().contains(NEST_BABY))) {
            e.discard();
            if (c.vultures.count(lv, s) < Vultures.MAX_PER_SITE) c.vultures.bird(lv, s, Vec3.atBottomCenterOf(s.nest).add(0, 0.2, 0), 0, true);   // the rescued baby, grown a bit: now one of the gorge's own
        }
    }

    // ---------------------------------------------------------------- every second, per player
    /** A site near a player wakes up: the vultures circle, the baby waits on its ledge, the allays sit in their cages. For every player, also those who have their allay already. */
    void wake(ServerPlayer p) {
        for (Site s : sites) if (!s.ready && level(s) == p.level() && flat2(p.blockPosition(), s.center) < WAKE * WAKE) prepare(s);
    }

    void playerSecond(ServerPlayer p) {
        Companions.PlayerData d = c.pd(p);
        wake(p);
        if (!active() || d.bonded || d.quest >= 4) return;
        if (d.quest <= 1 && tick % 2 == 0) villageStart(p, d);
        Site s = siteOf(p);
        if (s == null && d.quest >= 1) {
            Site n = nearest(p, 400);
            if (n != null && ((d.questX == 0 && d.questZ == 0) || Math.hypot(n.center.getX() - d.questX, n.center.getZ() - d.questZ) < 250)) { d.questSite = n.key(); s = n; c.saveData(); }
        }
        if (d.quest == 1) {
            if (s == null) {
                if (tick % 10 == 0) c.note(p, "The gorge: " + (int) Math.hypot(d.questX - p.getX(), d.questZ - p.getZ()) + " blocks " + compass(p.position(), new Vec3(d.questX, p.getY(), d.questZ)));
                return;
            }
            ServerLevel lv = level(s);
            if (lv != p.level()) return;
            if (s.ready && !babyOnLedge(lv, s) && noOneCarrying(s)) resetBaby(lv, s);
            double dist = Math.sqrt(p.blockPosition().distSqr(s.ledge));
            if (dist < 24) c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:end_rod %.1f %.1f %.1f 0.3 0.3 0.3 0.01 2", s.ledge.getX() + .5, s.ledge.getY() + 0.8, s.ledge.getZ() + .5));
            if (dist < 6 && tick % 4 == 0) c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:entity.parrot.ambient neutral %s %d %d %d 0.8 1.8", p.getName().getString(), s.ledge.getX(), s.ledge.getY(), s.ledge.getZ()));
            if (tick % 10 == 0 && dist < 600) c.note(p, "Baby vulture: " + (int) dist + " blocks " + compass(p.position(), Vec3.atCenterOf(s.ledge)));
        } else if (d.quest == 2 && s != null) {
            ServerLevel lv = level(s);
            if (!hasBaby(p)) { d.quest = 1; c.saveData(); tell(p, "Oh no, you lost the baby vulture! It fluttered back to its ledge."); resetBaby(lv, s); return; }
            double dist = Math.sqrt(p.blockPosition().distSqr(s.nest));
            if (dist < 3.5) deliver(p, lv, s);
            else if (tick % 10 == 0) c.note(p, "The nest: " + (int) dist + " blocks " + compass(p.position(), Vec3.atCenterOf(s.nest)));
        } else if (d.quest == 3) {
            for (Site x : sites) {                                        // any open lair will do, not only the one of your own gorge
                if (x == s || x.wizard != null || level(x) != p.level() || p.blockPosition().distSqr(x.lair) >= (LAIR_R + 1) * (LAIR_R + 1) || sealed(level(x), x)) continue;
                s = x; d.questSite = x.key(); c.saveData(); break;
            }
            if (s == null) return;
            ServerLevel lv = level(s);
            if (lv != p.level()) return;
            final Site fs0 = s;
            if (sealed(lv, s) && flyers.stream().noneMatch(f -> f.length > 4 && f[4] == fs0)) { openTunnel(lv, s); sealEntrance(lv, s, false); }   // (a reload while the wall was still up)
            if (s.wizard == null && p.blockPosition().distSqr(s.lair) < (LAIR_R + 1) * (LAIR_R + 1)) startFight(lv, s);
            else if (s.wizard == null && tick % 10 == 0) c.note(p, "The Wizard's cave: " + (int) Math.sqrt(p.blockPosition().distSqr(s.lair)) + " blocks " + compass(p.position(), Vec3.atCenterOf(s.lair)));
        }
    }
    /** Walking into a gorge village starts the quest, for the gorge that village is in: its baby vulture, its nest, its Wizard's lair.
     *  Just as a stronghold or a village is found on the way, any gorge village will do, and a later one takes over while you're still looking. */
    void villageStart(ServerPlayer p, Companions.PlayerData d) {
        if (!GorgeVillage.ENABLED || !(p.level() instanceof ServerLevel lv)) return;
        Verdon v = Verdon.of(lv.getChunkSource().randomState());
        if (v == null) return;
        int bx = p.getBlockX(), bz = p.getBlockZ();
        for (int a = -1; a <= 1; a++) for (int b = -1; b <= 1; b++) {
            Verdon.Massif m = v.cell(Math.floorDiv(bx, v.cellSize()) + a, Math.floorDiv(bz, v.cellSize()) + b);
            if (m == Verdon.NONE || m.peaks.length == 0) continue;
            GorgeVillage.Plan pl = GorgeVillage.plan(v, m, lv);
            if (pl == null || pl.first == null || bx < pl.minX - 6 || bx > pl.maxX + 6 || bz < pl.minZ - 6 || bz > pl.maxZ + 6) continue;
            int gx = (int) m.sx, gz = (int) m.sz;
            if (d.quest == 1 && Math.hypot(gx - d.questX, gz - d.questZ) < 250) return;   // already looking in this gorge
            boolean first = d.quest == 0;
            d.quest = 1; d.questX = gx; d.questZ = gz; d.questSite = null; c.saveData();
            if (first) {
                tell(p, "The villagers of the gorge whisper about the Wizard of the Gorge. He stole the light of the allays and locked them in his cave.");
                tell(p, "Only the vultures know where he hides. One of their little ones fell from the nest onto a ledge in this gorge... Find it, and bring it home!");
            } else tell(p, "The villagers here tell the same story: a baby vulture fell from its nest in this gorge too. Look for the vultures circling over it.");
            return;
        }
    }
    boolean noOneCarrying(Site s) {
        List<ServerPlayer> all = new ArrayList<>(c.serverRef().getPlayerList().getPlayers()); all.addAll(extraPlayers);
        for (ServerPlayer q : all) if (c.pd(q).quest == 2 && s.key().equals(c.pd(q).questSite) && hasBaby(q)) return false;
        return true;
    }
    static String compass(Vec3 from, Vec3 to) {
        double a = Math.toDegrees(Math.atan2(to.z - from.z, to.x - from.x));
        String[] n = {"east", "south-east", "south", "south-west", "west", "north-west", "north", "north-east"};
        return n[(int) Math.round(((a % 360) + 360) % 360 / 45.0) % 8];
    }

    void deliver(ServerPlayer p, ServerLevel lv, Site s) {
        takeBaby(p);
        Companions.PlayerData d = c.pd(p);
        d.quest = 3; c.saveData();
        c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:item_display %.1f %.1f %.1f %s", s.nest.getX() + .5, s.nest.getY() + 0.0, s.nest.getZ() + .5, babyNbt(NEST_BABY)));
        c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:heart %.1f %.1f %.1f 0.5 0.4 0.5 0 10", s.nest.getX() + .5, s.nest.getY() + 1.0, s.nest.getZ() + .5));
        c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:entity.phantom.flap neutral @a %d %d %d 2 0.6", s.nest.getX(), s.nest.getY(), s.nest.getZ()));
        vulturesOpen(lv, s);
        tell(p, "The little one is home! The vultures cry out and soar up to the snowy peak beside the gorge. Up there, the magic wall in front of a cave breaks!");
        tell(p, "That must be the Wizard's lair, in the ice at the top of the peak. Be ready: he is strong, and stronger still when more of you come.");
        c.startGuide(p, s.lair.getX(), s.lair.getZ(), "the Wizard's cave");
    }
    final List<Object[]> flyers = new ArrayList<>();
    /** The vultures fly from the nest to the lair's peak; when they get there they break the way open: the rock in front and the magic wall. */
    void vulturesOpen(ServerLevel lv, Site s) { flyers.add(new Object[]{lv, Vec3.atCenterOf(s.nest).add(0, 2, 0), Vec3.atCenterOf(s.entrance).add(0, 1, 0), tick, s}); }

    // ---------------------------------------------------------------- the fight
    String bar(Site s) { return "allay_companions:wizard_" + s.index; }
    void startFight(ServerLevel lv, Site s) {
        s.fighters.clear();
        for (ServerPlayer q : nearLair(lv, s, LAIR_R + 6)) s.fighters.add(q.getUUID());
        int n = Math.max(1, s.fighters.size());
        s.maxHp = 150 + 100 * (n - 1);
        if (lv.getEntitiesOfClass(Allay.class, new AABB(s.lair).inflate(LAIR_R + 2), a -> a.entityTags().contains(CAGED)).isEmpty()) rebuildCages(lv, s);
        // older lairs: a floor of blue ice had you sliding the whole fight, and four lanterns left the corners dark. Snow underfoot,
        // invisible light all round (only where it is air, so nothing of the cave changes shape).
        c.run(in(lv) + String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:snow_block replace minecraft:blue_ice", s.lair.getX() - LAIR_R - 1, s.lair.getY() - 1, s.lair.getZ() - LAIR_R - 1, s.lair.getX() + LAIR_R + 1, s.lair.getY() - 1, s.lair.getZ() + LAIR_R + 1));
        for (int dx = -LAIR_R + 1; dx <= LAIR_R - 1; dx += 4) for (int dz = -LAIR_R + 1; dz <= LAIR_R - 1; dz += 4) {
            BlockPos lp = s.lair.offset(dx, 4, dz);
            if (lv.getBlockState(lp).isAir()) c.run(in(lv) + String.format(Locale.ROOT, "setblock %d %d %d minecraft:light[level=13]", lp.getX(), lp.getY(), lp.getZ()));
        }
        c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:evoker %.1f %.1f %.1f {Tags:[\"%s\"],PersistenceRequired:1b,CustomName:{\"text\":\"Wizard of the Gorge\",\"color\":\"dark_purple\"},"
                        + "CustomNameVisible:1b,Health:%d.0f,attributes:[{id:\"minecraft:max_health\",base:%d},{id:\"minecraft:armor\",base:8},{id:\"minecraft:follow_range\",base:32}]}",
                s.lair.getX() + .5, s.lair.getY() + 0.0, s.lair.getZ() + .5, WIZARD, s.maxHp, s.maxHp));
        Mob w = wizardMob(lv, s);
        if (w == null) return;
        s.wizard = w.getUUID(); s.fightTick = tick; s.lastTeleport = tick; s.lastImages = tick; s.lastVex = tick; s.lastDark = tick; s.emptyFor = 0; s.teleports = 0;
        String b = bar(s);
        c.run("bossbar remove " + b);
        c.run("bossbar add " + b + " {\"text\":\"Wizard of the Gorge\",\"color\":\"dark_purple\"}");
        c.run("bossbar set " + b + " color purple");
        c.run("bossbar set " + b + " style notched_10");
        c.run("bossbar set " + b + " max " + s.maxHp);
        c.run("bossbar set " + b + " value " + s.maxHp);
        c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:entity.evoker.prepare_summon hostile @a %d %d %d 3 0.6", s.lair.getX(), s.lair.getY(), s.lair.getZ()));
        c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:witch %.1f %.1f %.1f 1 1 1 0.1 80 force", s.lair.getX() + .5, s.lair.getY() + 1.0, s.lair.getZ() + .5));
        for (ServerPlayer q : nearLair(lv, s, 40)) tell(q, n > 1 ? "The Wizard of the Gorge rises! " + n + " of you... he gathers all his power." : "The Wizard of the Gorge rises! \"Another little hero. How sweet.\"");
        AllayCompanions.LOG.info("Allay Companions: wizard fight started at {}, {} player(s), {} health", s.lair.toShortString(), n, s.maxHp);
    }
    List<ServerPlayer> nearLair(ServerLevel lv, Site s, double r) {
        List<ServerPlayer> out = new ArrayList<>();
        List<ServerPlayer> all = new ArrayList<>(c.serverRef().getPlayerList().getPlayers()); all.addAll(extraPlayers);
        for (ServerPlayer q : all) if (q.level() == lv && q.isAlive() && !q.isSpectator() && q.position().distanceTo(Vec3.atCenterOf(s.lair)) < r && !out.contains(q)) out.add(q);
        return out;
    }
    Mob wizardMob(ServerLevel lv, Site s) {
        if (s.wizard != null && lv.getEntity(s.wizard) instanceof Mob m && m.isAlive()) return m;
        return lv.getEntitiesOfClass(Mob.class, new AABB(s.lair).inflate(LAIR_R + 8), m -> m.isAlive() && m.entityTags().contains(WIZARD)).stream().findFirst().orElse(null);
    }

    final Map<UUID, Integer> lostBaby = new HashMap<>();
    void tick() {
        tick++;
        Object[] ns;
        while ((ns = GorgeStructure.NEW_SITES.poll()) != null) {
            BlockPos lair = (BlockPos) ns[3];
            if (siteAt(lair) != null) continue;
            Site s = new Site();
            s.dim = (String) ns[0]; s.nest = (BlockPos) ns[1]; s.ledge = (BlockPos) ns[2]; s.lair = lair; s.entrance = (BlockPos) ns[4]; s.center = (BlockPos) ns[5];
            s.dx = (int) ns[6]; s.dz = (int) ns[7]; s.index = sites.size();
            sites.add(s); save();
            AllayCompanions.LOG.info("Allay Companions: a Verdon gorge generated, quest site at {}", lair.toShortString());
        }
        flyers.removeIf(f -> {
            int age = tick - (int) f[3];
            if (age > 100) {
                if (f.length > 4) { ServerLevel fl = (ServerLevel) f[0]; Site fs = (Site) f[4]; openTunnel(fl, fs); if (sealed(fl, fs)) sealEntrance(fl, fs, false); }
                return true;
            }
            Vec3 a = (Vec3) f[1], b = (Vec3) f[2];
            Vec3 v = a.lerp(b, age / 100.0).add(0, Math.sin(age / 100.0 * Math.PI) * 6, 0);
            c.run(in((ServerLevel) f[0]) + String.format(Locale.ROOT, "particle minecraft:end_rod %.2f %.2f %.2f 0.15 0.15 0.15 0.01 3 force", v.x, v.y, v.z));
            return false;
        });
        if (tick % 20 != 0) return;
        for (Site s : sites) if (s.wizard != null) { ServerLevel lv = level(s); if (lv != null) fightSecond(lv, s); }
        // A baby that got lost on the way (the player died with it, dropped it, put it in a chest, cleared the inventory):
        // after half a minute without it the little one is back on its ledge, and the quest goes back a step, never stuck.
        for (ServerPlayer p : c.serverRef().getPlayerList().getPlayers()) {
            Companions.PlayerData d = c.pd(p);
            if (d.bonded || d.quest != 2 || hasBaby(p)) { lostBaby.remove(p.getUUID()); continue; }
            int since = lostBaby.computeIfAbsent(p.getUUID(), k -> tick);
            if (tick - since < 600) continue;
            lostBaby.remove(p.getUUID());
            Site ls = siteOf(p);
            if (ls == null) continue;
            ServerLevel llv = level(ls);
            if (llv == null) continue;
            d.quest = 1; c.saveData();
            resetBaby(llv, ls);
            tell(p, "The baby vulture slipped away... it is back on its ledge in the gorge. Go and get it again!");
        }
        // The baby on its ledge: whoever clicked it last picks it up. Read from the entity itself, so a click that never
        // went through the interaction event (bot players, other mods' click handling) still counts.
        for (Site s : sites) {
            if (!s.ready) continue;
            ServerLevel lv = level(s);
            if (lv == null || !lv.isLoaded(s.ledge)) continue;
            for (net.minecraft.world.entity.Interaction hit : lv.getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, new AABB(s.ledge).inflate(3), e -> e.entityTags().contains(BABY_HIT))) {
                if (hit.getTarget() instanceof ServerPlayer who && who.blockPosition().distSqr(s.ledge) < 64) {
                    Companions.PlayerData d = c.pd(who);
                    if (!d.bonded && d.quest <= 1) pickUp(who);
                }
            }
        }

    }

    void fightSecond(ServerLevel lv, Site s) {
        Mob w = wizardMob(lv, s);
        if (w == null) { endFight(lv, s, false); return; }
        Vec3 L = Vec3.atBottomCenterOf(s.lair);
        List<ServerPlayer> here = nearLair(lv, s, LAIR_R + 8);
        for (ServerPlayer q : here) s.fighters.add(q.getUUID());
        String b = bar(s);
        c.run("bossbar set " + b + " value " + (int) Math.ceil(w.getHealth()));
        c.run(in(lv) + String.format(Locale.ROOT, "bossbar set %s players @a[x=%d,y=%d,z=%d,distance=..40]", b, s.lair.getX(), s.lair.getY(), s.lair.getZ()));
        s.emptyFor = here.isEmpty() ? s.emptyFor + 1 : 0;
        if (s.emptyFor >= 30) { endFight(lv, s, false); return; }
        if (w.position().distanceTo(L) > LAIR_R) w.teleportTo(L.x, L.y, L.z);
        if (w.getTarget() == null && !here.isEmpty()) w.setTarget(here.get(0));
        double hp = w.getHealth() / w.getMaxHealth();
        int n = Math.max(1, s.fighters.size());
        if (tick - s.lastTeleport >= 140) {
            s.lastTeleport = tick;
            for (int tries = 0; tries < 12; tries++) {
                double x = L.x + (Math.random() * 2 - 1) * (LAIR_R - 2), z = L.z + (Math.random() * 2 - 1) * (LAIR_R - 2);
                BlockPos q = BlockPos.containing(x, L.y, z);
                if (lv.getBlockState(q).isAir() && lv.getBlockState(q.above()).isAir() && !lv.getBlockState(q.below()).isAir()) {
                    c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:portal %.1f %.1f %.1f 0.3 0.8 0.3 0.5 40", w.getX(), w.getY() + 1, w.getZ()));
                    w.teleportTo(x, L.y, z); s.teleports++;
                    c.run(in(lv) + String.format(Locale.ROOT, "playsound minecraft:entity.enderman.teleport hostile @a %.1f %.1f %.1f 1.5 0.7", x, L.y, z));
                    break;
                }
            }
        }
        // The lair is the Wizard's: no stray creepers, skeletons or zombies wander into the fight from the dark around it.
        for (net.minecraft.world.entity.monster.Monster m : lv.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, new AABB(s.lair).inflate(LAIR_R + 8),
                m -> m.isAlive() && !(m instanceof net.minecraft.world.entity.monster.Vex) && !m.entityTags().contains(WIZARD) && !m.entityTags().contains(IMAGE) && !m.entityTags().contains(MINION))) {
            c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:poof %.1f %.1f %.1f 0.3 0.6 0.3 0.02 10", m.getX(), m.getY() + 1, m.getZ()));
            m.discard();
        }
        // Vexes: the Wizard and his mirror images are evokers, and evokers call their own vexes too. Count every vex in the lair
        // against one cap (3 + 2 per fighter, so 5 alone), and send the surplus away, the images' vexes first.
        int vexCap = Math.min(3 + 2 * n, 11);
        List<net.minecraft.world.entity.monster.Vex> vexes = new java.util.ArrayList<>(lv.getEntitiesOfClass(net.minecraft.world.entity.monster.Vex.class, new AABB(s.lair).inflate(LAIR_R + 8), e -> e.isAlive()));
        if (vexes.size() > vexCap) {
            vexes.sort(java.util.Comparator.comparing((net.minecraft.world.entity.monster.Vex v) -> v.entityTags().contains(MINION)).thenComparingInt(v -> -v.tickCount));
            for (int i = 0; i < vexes.size() - vexCap; i++) {
                var v = vexes.get(i);
                c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:poof %.1f %.1f %.1f 0.2 0.2 0.2 0.02 6", v.getX(), v.getY(), v.getZ()));
                v.discard();
            }
        }
        if (tick - s.lastVex >= (hp < 0.25 ? 100 : 200)) {
            s.lastVex = tick;
            long alive = lv.getEntitiesOfClass(net.minecraft.world.entity.monster.Vex.class, new AABB(s.lair).inflate(LAIR_R + 8), e -> e.isAlive()).size();
            for (int i = 0; i < Math.min(n + 1, vexCap - alive); i++)
                c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:vex %.1f %.1f %.1f {Tags:[\"%s\"],LifeTicks:400}", w.getX(), w.getY() + 2, w.getZ(), MINION));
        }
        if (hp < 0.6 && tick - s.lastImages >= 240) {
            s.lastImages = tick;
            for (int i = 0; i < 2; i++) {
                double x = L.x + (Math.random() * 2 - 1) * (LAIR_R - 3), z = L.z + (Math.random() * 2 - 1) * (LAIR_R - 3);
                c.run(in(lv) + String.format(Locale.ROOT, "summon minecraft:evoker %.1f %.1f %.1f {Tags:[\"%s\"],CustomName:{\"text\":\"Wizard of the Gorge\",\"color\":\"dark_purple\"},CustomNameVisible:1b,Health:2.0f}", x, L.y, z, IMAGE));
            }
            for (Mob m : lv.getEntitiesOfClass(Mob.class, new AABB(s.lair).inflate(LAIR_R + 4), m -> m.entityTags().contains(IMAGE) && !s.images.containsKey(m.getUUID()))) s.images.put(m.getUUID(), tick);
            for (ServerPlayer q : here) c.note(q, "The Wizard splits into copies! Find the real one.");
        }
        s.images.entrySet().removeIf(e -> {
            if (tick - e.getValue() < 300) return false;
            if (lv.getEntity(e.getKey()) instanceof Mob m) { c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:poof %.1f %.1f %.1f 0.3 0.6 0.3 0.02 10", m.getX(), m.getY() + 1, m.getZ())); m.discard(); }
            return true;
        });
        if (hp < 0.25 && tick - s.lastDark >= 300) {
            s.lastDark = tick;
            c.run(in(lv) + String.format(Locale.ROOT, "effect give @a[x=%d,y=%d,z=%d,distance=..%d] minecraft:darkness 4 0 true", s.lair.getX(), s.lair.getY(), s.lair.getZ(), LAIR_R + 6));
            for (ServerPlayer q : here) c.note(q, "\"Darkness, my old friend...\"");
        }
    }

    void onDeath(LivingEntity e) {
        if (!e.entityTags().contains(WIZARD) || !(e.level() instanceof ServerLevel lv)) return;
        Site s = null;
        for (Site x : sites) if (e.getUUID().equals(x.wizard) || (level(x) == lv && x.lair.distSqr(e.blockPosition()) < (LAIR_R + 8) * (LAIR_R + 8))) s = x;
        if (s == null) return;
        openCages(lv, s);
        List<Allay> caged = new ArrayList<>(lv.getEntitiesOfClass(Allay.class, new AABB(s.lair).inflate(LAIR_R + 2), a -> a.entityTags().contains(CAGED)));
        Set<UUID> fought = new LinkedHashSet<>(s.fighters);
        for (ServerPlayer q : nearLair(lv, s, LAIR_R + 10)) fought.add(q.getUUID());
        List<ServerPlayer> all = new ArrayList<>(c.serverRef().getPlayerList().getPlayers()); all.addAll(extraPlayers);
        for (ServerPlayer q : all) {
            if (!fought.contains(q.getUUID())) continue;
            Companions.PlayerData d = c.pd(q);
            if (d.bonded) { tell(q, "The Wizard of the Gorge is defeated! The freed allays sing for you."); continue; }
            Allay a = caged.isEmpty() ? null : caged.remove(0);
            if (a == null) { c.spawn(q); a = c.byId(d); }
            if (a == null) continue;
            a.removeTag(CAGED); a.setGlowingTag(false);
            d.quest = 4;
            c.bond(q, a);
            tell(q, "You defeated the Wizard of the Gorge and freed us! This one has chosen you.");
        }
        for (Allay a : caged) {
            c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:end_rod %.1f %.1f %.1f 0.3 0.3 0.3 0.05 20", a.getX(), a.getY(), a.getZ()));
            a.discard();
        }
        c.saveData();
        endFight(lv, s, true);
    }

    void endFight(ServerLevel lv, Site s, boolean won) {
        Mob w = wizardMob(lv, s);
        if (w != null && !won) { c.run(in(lv) + String.format(Locale.ROOT, "particle minecraft:witch %.1f %.1f %.1f 0.5 1 0.5 0.1 40", w.getX(), w.getY() + 1, w.getZ())); w.discard(); }
        for (Mob m : lv.getEntitiesOfClass(Mob.class, new AABB(s.lair).inflate(LAIR_R + 10), m -> m.entityTags().contains(IMAGE) || m.entityTags().contains(MINION))) m.discard();
        s.images.clear();
        c.run("bossbar remove " + bar(s));
        if (!won) for (ServerPlayer q : nearLair(lv, s, 64)) tell(q, "The Wizard laughs and fades into the shadows. \"Come back when you're ready.\"");
        s.wizard = null; s.fighters.clear();
    }

    String status() {
        if (sites.isEmpty()) return GorgeStructure.ENABLED ? "No gorge generated yet (they appear as the world generates)." : "No quest sites, and new gorges are off (generateGorges).";
        StringBuilder b = new StringBuilder(sites.size() + " quest site(s): ");
        for (Site s : sites) b.append(s.dim).append(" cave ").append(s.lair.toShortString()).append(s.ready ? "" : " (not visited)").append(s.wizard != null ? " (fight)" : "").append("; ");
        if (!c.cfg.questRequired) b.append("[questRequired is off]");
        return b.toString();
    }
}
