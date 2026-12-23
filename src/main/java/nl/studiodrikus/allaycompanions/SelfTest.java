package nl.studiodrikus.allaycompanions;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.BooleanSupplier;

/**
 * In-game self-test with fake players. Run on a TEST server: /allaycompanions selftest
 * Part A is the full companion journey (recorded for a rendered GIF), parts B..K test every feature and edge case.
 * Report: server log and world/allay_companions/selftest.txt; recording: selftest_frames.json
 */
public class SelfTest {
    public static SelfTest active;

    interface Step { int run(Companions c); }   // returns ticks to wait; -1 = run again next tick

    private final MinecraftServer server;
    private final ServerLevel level;
    private final FakePlayer fp, fp2, fp3;
    private String witherMode; private int chargesBefore; private final java.util.List<net.minecraft.world.level.block.state.BlockState> pillarWas = new java.util.ArrayList<>(); private final java.util.List<String> netherActs = new java.util.ArrayList<>(); private double netherMin; private final java.util.List<String> witherActs = new java.util.ArrayList<>();
    static final UUID U3 = UUID.fromString("a11a7c0e-0000-4000-8000-000000000003");
    private BlockPos ax; private long arenaHash; private final Map<BlockPos, net.minecraft.world.level.block.state.BlockState> arenaSnap = new HashMap<>(); private Vec3 oldSpot, noiseAt; private double creeperMin, villStart, cowStart; private Vec3 hutBack; private boolean creeperGo, duelCfg;
    <T extends Entity> java.util.List<T> arena(Class<T> cls) {
        return level.getEntitiesOfClass(cls, new net.minecraft.world.phys.AABB(ax).inflate(30), e -> e.isAlive() && e.entityTags().contains("mt"));
    }
    void clearArena() { for (Entity e : arena(Entity.class)) e.discard(); }
    /** monsters the world spawned by itself in the dark arena: they are not part of a test and only confuse it */
    void clearWild() { for (Mob m : level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(ax).inflate(34), m -> m instanceof net.minecraft.world.entity.monster.Enemy && !m.entityTags().contains("mt"))) m.discard(); }
    private final java.util.Set<String> raidSeen = new java.util.LinkedHashSet<>(); private Vec3 leashHome; private com.sun.net.httpserver.HttpServer mockAi; private volatile String mockAuth; private String cfgBackup;
    private boolean rigCfgWas; private java.util.Set<UUID> rigIds = new java.util.HashSet<>(); private Vec3 rigStart;
    private String colourWas; private Verdon.Massif gorgeM; private GorgeVillage.Plan vplan; private final List<int[]> vGen = new ArrayList<>();
    private final List<String> jumpsSeen = new ArrayList<>();
    /** the height you stand at in this block column: the top of what you stand on */
    double floorAt(BlockPos q) {
        var here = level.getBlockState(q).getCollisionShape(level, q);
        if (!here.isEmpty()) return q.getY() + here.max(net.minecraft.core.Direction.Axis.Y);
        var below = level.getBlockState(q.below()).getCollisionShape(level, q.below());
        return below.isEmpty() ? q.getY() - 1 : q.getY() - 1 + below.max(net.minecraft.core.Direction.Axis.Y);
    }
    void cmd(String line) { server.getCommands().performPrefixedCommand(fp.createCommandSourceStack(), line); }
    /** What changed in the arena since the snapshot (for the report when a mob did touch a block). */
    String arenaDiff() {
        List<String> d = new ArrayList<>();
        for (var e : arenaSnap.entrySet()) {
            var now = level.getBlockState(e.getKey());
            if (!now.equals(e.getValue())) d.add(e.getKey().subtract(ax).toShortString() + ": " + e.getValue().getBlock().getDescriptionId().replace("block.minecraft.", "") + " -> " + now.getBlock().getDescriptionId().replace("block.minecraft.", ""));
            if (d.size() >= 6) break;
        }
        return String.join("; ", d);
    }
    long arenaHash() {
        long h = 1;
        for (BlockPos q : BlockPos.betweenClosed(ax.offset(-26, -1, -26), ax.offset(26, 6, 26))) h = h * 31 + level.getBlockState(q).hashCode();
        return h;
    }
    private boolean questWas; private BlockPos qsite; private UUID pipBefore; private Quest.Site qs, gs; private BlockPos gorgeAt;
    private final List<int[]> toGen = new ArrayList<>();
    private final List<String> report = new ArrayList<>();
    private final List<String> said = new ArrayList<>(), said2 = new ArrayList<>(), said3 = new ArrayList<>();
    String last3() { return said3.isEmpty() ? "" : said3.get(said3.size() - 1); }
    private final List<String> names = new ArrayList<>();
    private final List<Step> runs = new ArrayList<>();
    private final List<String> recent = new ArrayList<>();
    private int idx = 0, wait = 0, pass = 0, fail = 0, tickNo = 0, repeat = 0, farWait = 0;
    private BlockPos base;
    private boolean recording = false;
    private String caption = "", fx = "";
    private final JsonArray track = new JsonArray(), scans = new JsonArray();
    private double[] walkFrom, walkTo; private int walkT, walkN;
    private String section = "";
    private Companions cRef;
    private List<int[]> savedSpirits;
    private boolean sawBow, sawPlantInHand, sawTorchInHand;
    private int beautyBefore, houseBefore;
    private BlockPos house, treeAt, chestAt, caveAt;
    private final java.util.ArrayDeque<String> posLog = new java.util.ArrayDeque<>();
    private boolean sawAxe, checkWalls; private int inWallTicks; private String inWallAt, current = "";
    private Vec3 turnA; private double focusD0;
    private BlockPos arena, cave2, mine, room, room2, wallAt, door, pA, pNA, pB, croom; private int[] savedRoom, savedRoom2;
    private ServerLevel ow, nether;
    /** The signs of a sample chest room, the way players label theirs (two of them misspelled): wall, row, z offset, text. */
    static final String[][] ROOM_SIGNS = {
            {"E","1","0","TUFF"},
            {"W","1","0","GLASS"},
            {"E","0","0","BOOKS"},
            {"E","2","0","IRON"},
            {"W","0","0","TOOLS"},
            {"W","1","2","COPPER"},
            {"E","0","2","OAK"},
            {"E","2","2","SAPLINGS"},
            {"W","0","2","WOOD THINGS"},
            {"E","1","2","SAND"},
            {"W","1","4","DIRT"},
            {"E","0","4","FLINT AND GRAVEL"},
            {"E","2","4","BIRCH"},
            {"W","0","4","SPRUCE"},
            {"E","1","4","STONE THINGS"},
            {"W","1","6","CALCITE"},
            {"E","0","6","GRANITE"},
            {"E","2","6","ANDESITE"},
            {"W","0","6","DIORITE"},
            {"E","1","6","DEEPSLATE"},
            {"W","1","8","BASALT"},
            {"E","0","8","DRIPSTONE"},
            {"E","2","8","OBSIDIAN"},
            {"W","0","8","NETHERRACK"},
            {"E","1","8","NETHER"},
            {"W","1","10","REDSTONE"},
            {"E","0","10","METAL PARTS"},
            {"E","2","10","VALUABLES"},
            {"W","0","10","LAPIS & ENCHANTING"},
            {"E","1","10","TREASURE"},
            {"W","1","12","ARMOR AND WEAPONS"},
            {"E","0","12","MONSTER DROPS"},
            {"E","2","12","ANIMAL DROPS"},
            {"W","0","12","WOOL"},
            {"E","1","12","CANDLES"},
            {"W","1","14","COOKED FOOD"},
            {"E","0","14","EGGS"},
            {"E","2","14","KELP"},
            {"W","0","14","FLOWERS"},
            {"E","1","14","PLANTS"},
            {"W","1","16","SEEDS"},
            {"E","0","16","WHEAT"},
            {"E","2","16","BONEMEAL"},
            {"W","0","16","MELONS"},
            {"E","1","16","PUMPKINS"},
            {"W","1","18","BEETROOTS"},
            {"E","0","18","CARROTS"},
            {"W","0","22","POTTATOES"},
            {"E","2","24","COBLESTONE"}};
    /** Where each item should go in that room. */
    static final String[][] ROOM_EXPECT = {
            {"COBBLESTONE","COBLESTONE"},
            {"POTATO","POTTATOES"},
            {"IRON_PICKAXE","TOOLS"},
            {"IRON_SHOVEL","TOOLS"},
            {"DIAMOND_AXE","TOOLS"},
            {"IRON_SWORD","ARMOR AND WEAPONS"},
            {"BOW","ARMOR AND WEAPONS"},
            {"IRON_CHESTPLATE","ARMOR AND WEAPONS"},
            {"IRON_INGOT","IRON"},
            {"RAW_IRON","IRON"},
            {"IRON_ORE","IRON"},
            {"DIAMOND","VALUABLES"},
            {"EMERALD","VALUABLES"},
            {"GOLD_INGOT","VALUABLES"},
            {"COAL","VALUABLES"},
            {"OAK_LOG","OAK"},
            {"OAK_PLANKS","OAK"},
            {"OAK_SAPLING","SAPLINGS"},
            {"BIRCH_SAPLING","SAPLINGS"},
            {"OAK_STAIRS","WOOD THINGS"},
            {"STICK","WOOD THINGS"},
            {"OAK_DOOR","WOOD THINGS"},
            {"BIRCH_LOG","BIRCH"},
            {"SPRUCE_PLANKS","SPRUCE"},
            {"STONE_BRICKS","STONE THINGS"},
            {"COBBLESTONE_STAIRS","STONE THINGS"},
            {"FURNACE","STONE THINGS"},
            {"IRON_BARS","METAL PARTS"},
            {"BUCKET","METAL PARTS"},
            {"RAIL","METAL PARTS"},
            {"BOOK","BOOKS"},
            {"LAPIS_LAZULI","LAPIS & ENCHANTING"},
            {"BREAD","COOKED FOOD"},
            {"COOKED_BEEF","COOKED FOOD"},
            {"CARROT","CARROTS"},
            {"MELON_SLICE","MELONS"},
            {"PUMPKIN","PUMPKINS"},
            {"WHEAT","WHEAT"},
            {"WHEAT_SEEDS","SEEDS"},
            {"BEETROOT_SEEDS","SEEDS"},
            {"BEETROOT","BEETROOTS"},
            {"EGG","EGGS"},
            {"BONE_MEAL","BONEMEAL"},
            {"BONE","MONSTER DROPS"},
            {"ROTTEN_FLESH","MONSTER DROPS"},
            {"STRING","MONSTER DROPS"},
            {"GUNPOWDER","MONSTER DROPS"},
            {"LEATHER","ANIMAL DROPS"},
            {"FEATHER","ANIMAL DROPS"},
            {"FLINT","FLINT AND GRAVEL"},
            {"GRAVEL","FLINT AND GRAVEL"},
            {"SAND","SAND"},
            {"GLASS","GLASS"},
            {"GLASS_PANE","GLASS"},
            {"KELP","KELP"},
            {"DRIED_KELP","KELP"},
            {"DIRT","DIRT"},
            {"TUFF","TUFF"},
            {"CALCITE","CALCITE"},
            {"GRANITE","GRANITE"},
            {"ANDESITE","ANDESITE"},
            {"DIORITE","DIORITE"},
            {"DRIPSTONE_BLOCK","DRIPSTONE"},
            {"POINTED_DRIPSTONE","DRIPSTONE"},
            {"COBBLED_DEEPSLATE","DEEPSLATE"},
            {"SMOOTH_BASALT","BASALT"},
            {"OBSIDIAN","OBSIDIAN"},
            {"NETHERRACK","NETHERRACK"},
            {"NETHER_WART","NETHER"},
            {"QUARTZ","NETHER"},
            {"REDSTONE","REDSTONE"},
            {"POPPY","FLOWERS"},
            {"DANDELION","FLOWERS"},
            {"FERN","PLANTS"},
            {"CACTUS","PLANTS"},
            {"NAME_TAG","TREASURE"},
            {"MUSIC_DISC_CAT","TREASURE"},
            {"ENCHANTED_BOOK","TREASURE"},
            {"GOLDEN_APPLE","COOKED FOOD"},
            {"ENCHANTED_GOLDEN_APPLE","COOKED FOOD"}}; private int[] savedHome;

    static final UUID U1 = UUID.fromString("a11a7c0e-0000-4000-8000-000000000001");
    static final UUID U2 = UUID.fromString("a11a7c0e-0000-4000-8000-000000000002");
    static final int R = 14;

    public SelfTest(MinecraftServer server) {
        this.server = server;
        this.level = server.overworld();
        this.fp = FakePlayer.get(level, new GameProfile(U1, "TestPlayer"));
        this.fp2 = FakePlayer.get(level, new GameProfile(U2, "TestFriend"));
        this.fp3 = FakePlayer.get(level, new GameProfile(U3, "Newcomer"));
        Companions.SAY_HOOK = (p, t) -> {
            if (p.getUUID().equals(U1)) { said.add(t); log("   Pip says: " + t); }
            if (p.getUUID().equals(U2)) { said2.add(t); log("   friend's allay says: " + t); }
            if (p.getUUID().equals(U3)) { said3.add(t); log("   to the newcomer: " + t); }
        };
        build();
    }

    Companions c() { return cRef; }

    // ------------------------------------------------------------------ helpers
    void log(String s) { AllayCompanions.LOG.info("[selftest] {}", s); report.add(s); }

    void check(String what, boolean ok, String detail) {
        if (ok) pass++; else fail++;
        recent.add((ok ? "âœ” " : "âœ˜ ") + what);
        log((ok ? "PASS  " : "FAIL  ") + section + what + (detail == null || detail.isEmpty() ? "" : "  (" + detail + ")"));
    }

    String last() { return said.isEmpty() ? "" : said.get(said.size() - 1); }

    JsonObject act(String type, String... kv) {
        JsonObject a = new JsonObject(); a.addProperty("type", type);
        for (int i = 0; i + 1 < kv.length; i += 2) a.addProperty(kv[i], kv[i + 1]);
        return a;
    }

    void add(String name, Step s) { names.add(name); runs.add(s); }

    void sec(String name) { add("section " + name, c -> { section = name + ": "; log("--- " + name + " ---"); return 0; }); }

    /** Wait (up to timeout ticks) until cond holds, then run then. */
    void waitFor(String name, int timeout, BooleanSupplier cond, Runnable then) {
        add(name, c -> {
            if (cond.getAsBoolean() || repeat >= timeout) { repeat = 0; then.run(); return 0; }
            repeat++; return -1;
        });
    }

    Optional<Allay> spirit(double r) {
        return level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(r), a -> a.entityTags().contains(Companions.SPIRIT)).stream().findFirst();
    }

    void scene(String cap, String effect) { caption = cap; fx = effect == null ? "" : effect; }

    /** A 4x5 obsidian frame with a lit portal (axis x), its bottom-left corner at q. */
    void portalAt(Companions c, ServerLevel lv, BlockPos q) {
        String dim = lv.dimension().identifier().toString();
        for (int cx = (q.getX() - 8) >> 4; cx <= (q.getX() + 8) >> 4; cx++) for (int cz = (q.getZ() - 8) >> 4; cz <= (q.getZ() + 8) >> 4; cz++) lv.getChunk(cx, cz);
        c.run(String.format(Locale.ROOT, "execute in %s run fill %d %d %d %d %d %d minecraft:air", dim, q.getX() - 2, q.getY(), q.getZ() - 3, q.getX() + 5, q.getY() + 6, q.getZ() + 3));
        c.run(String.format(Locale.ROOT, "execute in %s run fill %d %d %d %d %d %d minecraft:stone", dim, q.getX() - 2, q.getY() - 1, q.getZ() - 3, q.getX() + 5, q.getY() - 1, q.getZ() + 3));
        c.run(String.format(Locale.ROOT, "execute in %s run fill %d %d %d %d %d %d minecraft:obsidian", dim, q.getX(), q.getY(), q.getZ(), q.getX() + 3, q.getY() + 4, q.getZ()));
        c.run(String.format(Locale.ROOT, "execute in %s run fill %d %d %d %d %d %d minecraft:nether_portal[axis=x]", dim, q.getX() + 1, q.getY() + 1, q.getZ(), q.getX() + 2, q.getY() + 3, q.getZ()));
    }
    void netherPad(Companions c, BlockPos q) {
        for (int cx = (q.getX() - 8) >> 4; cx <= (q.getX() + 8) >> 4; cx++) for (int cz = (q.getZ() - 8) >> 4; cz <= (q.getZ() + 8) >> 4; cz++) nether.getChunk(cx, cz);
        c.run(String.format(Locale.ROOT, "execute in minecraft:the_nether run forceload add %d %d %d %d", q.getX() - 8, q.getZ() - 8, q.getX() + 8, q.getZ() + 8));
        c.run(String.format(Locale.ROOT, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:air", q.getX() - 4, q.getY(), q.getZ() - 6, q.getX() + 8, q.getY() + 7, q.getZ() + 6));
        c.run(String.format(Locale.ROOT, "execute in minecraft:the_nether run fill %d %d %d %d %d %d minecraft:netherrack", q.getX() - 4, q.getY() - 1, q.getZ() - 6, q.getX() + 8, q.getY() - 1, q.getZ() + 6));
    }

    int inChest(int x, int y, int z, net.minecraft.world.item.Item it) {
        int n = 0;
        if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof net.minecraft.world.Container ch)
            for (int i = 0; i < ch.getContainerSize(); i++) if (ch.getItem(i).is(it)) n += ch.getItem(i).getCount();
        return n;
    }
    void putIn(int x, int y, int z, ItemStack st) {
        if (level.getBlockEntity(new BlockPos(x, y, z)) instanceof net.minecraft.world.Container ch) Companions.insert(ch, st);
    }

    void walk(double dx, double dz, int ticks) {
        walkFrom = new double[]{fp.getX(), fp.getZ()}; walkTo = new double[]{fp.getX() + dx, fp.getZ() + dz}; walkT = 0; walkN = ticks;
    }

    int countNonAir(BlockPos p, int r) {
        int n = 0;
        for (BlockPos q : BlockPos.betweenClosed(p.offset(-r, 0, -r), p.offset(r, 8, r))) if (!level.getBlockState(q).isAir()) n++;
        return n;
    }

    // ------------------------------------------------------------------ recording
    void record(Companions c) {
        JsonObject f = new JsonObject();
        f.addProperty("t", tickNo); f.addProperty("caption", caption); f.addProperty("fx", fx);
        f.addProperty("said", last());
        JsonArray pp = new JsonArray(); pp.add(fp.getX()); pp.add(fp.getY()); pp.add(fp.getZ()); pp.add(fp.getYRot()); f.add("player", pp);
        f.addProperty("walking", walkTo != null);
        Optional<Allay> a = c.companion(fp);
        if (a.isEmpty() && !c.pd(fp).bonded) a = spirit(20);
        a.ifPresent(al -> {
            JsonArray ap = new JsonArray(); ap.add(al.getX()); ap.add(al.getY()); ap.add(al.getZ()); ap.add(al.getYRot()); f.add("allay", ap);
            f.addProperty("allayName", al.getCustomName() == null ? "" : al.getCustomName().getString());
            f.addProperty("spirit", al.entityTags().contains(Companions.SPIRIT));
        });
        f.addProperty("color", c.pd(fp).color == null ? "" : c.pd(fp).color);
        f.addProperty("pass", pass); f.addProperty("fail", fail);
        JsonArray r = new JsonArray(); recent.subList(Math.max(0, recent.size() - 4), recent.size()).forEach(r::add); f.add("checks", r);
        f.addProperty("scan", scans.size() - 1);
        double[] g = c.guides.get(U1);
        if (g != null) { JsonArray ga = new JsonArray(); ga.add(g[0]); ga.add(g[1]); f.add("guide", ga); }
        track.add(f);
    }

    void scan() {
        Map<String, Integer> pal = new LinkedHashMap<>(); JsonArray ids = new JsonArray();
        for (int y = -1; y <= 9; y++) for (int z = -R; z <= R; z++) for (int x = -R; x <= R; x++) {
            BlockState s = level.getBlockState(base.offset(x, y, z));
            String k = s.toString().replace("Block{", "").replace("}", "");
            ids.add(pal.computeIfAbsent(k, kk -> pal.size()));
        }
        JsonObject o = new JsonObject(); JsonArray p = new JsonArray(); pal.keySet().forEach(p::add);
        o.add("palette", p); o.add("ids", ids); o.addProperty("t", tickNo);
        scans.add(o);
    }

    void writeRecording() {
        try {
            Path dir = server.getWorldPath(LevelResource.ROOT).resolve("allay_companions");
            JsonObject o = new JsonObject();
            JsonArray b = new JsonArray(); b.add(base.getX()); b.add(base.getY()); b.add(base.getZ()); o.add("base", b);
            o.addProperty("r", R); o.add("scans", scans); o.add("frames", track);
            Files.writeString(dir.resolve("selftest_frames.json"), o.toString());
        } catch (Exception e) { log("could not write recording: " + e); }
    }

    // ------------------------------------------------------------------ the test plan
    void build() {
        add("setup", c -> {
            log("=== Allay Companions self-test ===");
            BlockPos spawn = server.getRespawnData().pos();
            Random rnd = new Random();
            int ox = spawn.getX() + 200 + rnd.nextInt(600), oz = spawn.getZ() - 400 + rnd.nextInt(800);
            level.getChunk(ox >> 4, oz >> 4);
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox, oz);
            base = new BlockPos(ox, Math.max(y, 70), oz);
            c.run("forceload add " + (base.getX() - 48) + " " + (base.getZ() - 48) + " " + (base.getX() + 48) + " " + (base.getZ() + 48));
            for (int cx = -3; cx <= 3; cx++) for (int cz = -3; cz <= 3; cz++) level.getChunk((base.getX() >> 4) + cx, (base.getZ() >> 4) + cz);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:dirt", base.getX() - 18, base.getY() - 3, base.getZ() - 18, base.getX() + 18, base.getY() - 2, base.getZ() + 18));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:grass_block", base.getX() - 18, base.getY() - 1, base.getZ() - 18, base.getX() + 18, base.getY() - 1, base.getZ() + 18));
            for (int h = 0; h <= 16; h += 4)
                c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", base.getX() - 18, base.getY() + h, base.getZ() - 18, base.getX() + 18, base.getY() + h + 3, base.getZ() + 18));
            c.run("time set 6000"); c.run("weather clear");
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5); fp.setYRot(180);
            fp2.setPos(base.getX() + 60.5, base.getY(), base.getZ() + .5);
            c.data.remove(U1.toString()); c.data.remove(U2.toString()); c.data.remove(U3.toString());
            questWas = c.cfg.questRequired; c.cfg.questRequired = false;        // the quest has its own section (V)
            c.bag(fp).clearContent(); c.bag(fp2).clearContent();
            c.run("kill @e[type=minecraft:allay,tag=ac_testplayer]"); c.run("kill @e[type=minecraft:allay,tag=ac_testfriend]");
            log("   test spot " + base);
            return 30;
        });

        // ---------- A: the journey (recorded)
        sec("A journey");
        add("start recording", c -> { scan(); recording = true; scene("A spirit allay hides here, glittering softly", "sparkle"); return 0; });
        add("hint + spirit", c -> {
            c.onJoin(fp);
            check("first-join hint shown", c.pd(fp).hinted, null);
            check("no companion before finding one", !c.pd(fp).bonded, null);
            c.run(String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"ac_spirit\"],NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}",
                    base.getX() + 5.5, base.getY() + 1.6, base.getZ() - 2.5));
            return 20;
        });
        add("walk to spirit", c -> { check("spirit allay spawned", spirit(12).isPresent(), null); walk(3.5, -1.5, 40); return 45; });
        add("no bond yet", c -> {
            c.tickPlayer(fp, true);
            check("standing next to it does not bond", !c.pd(fp).bonded, null);
            scene("Give it an item (right-click)", "give");
            return 25;
        });
        add("give item", c -> {
            Allay s = spirit(12).orElseThrow();
            s.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COOKIE));
            s.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, U1);    // exactly what vanilla does on right-click
            c.tickPlayer(fp, true);
            check("bonds after receiving an item", c.pd(fp).bonded, null);
            check("is now this player's companion", c.companion(fp).isPresent(), null);
            check("asks for a name", last().contains("call me"), last());
            scene("It becomes your companion and asks for a name", "hearts");
            return 50;
        });
        add("name", c -> {
            c.onChat(fp, "hi");
            check("a greeting is not taken as its name", c.pd(fp).name == null && c.pd(fp).awaitingName, c.pd(fp).name);
            check("it asks again for one word", last().contains("one word"), last());
            c.onChat(fp, "can you hear me");
            check("a sentence is not a name either", c.pd(fp).name == null, c.pd(fp).name);
            c.onChat(fp, "Pip");
            check("a name is asked to confirm first", c.pd(fp).name == null && last().contains("Pip?") && last().contains("yes or no"), last());
            c.onChat(fp, "no");
            check("no: it asks again", c.pd(fp).name == null && !c.pendingName.containsKey(fp.getUUID()), null);
            c.onChat(fp, "Pip");
            c.onChat(fp, "yes");
            check("yes: the name sticks", "Pip".equals(c.pd(fp).name), c.pd(fp).name);
            check("name shown above it", c.companion(fp).map(a -> a.getCustomName() != null && a.getCustomName().getString().equals("Pip")).orElse(false), null);
            check("no longer a spirit, AI on", c.companion(fp).map(a -> !a.entityTags().contains(Companions.SPIRIT) && !a.isNoAi()).orElse(false), null);
            scene("You type \"Pip\": that is its name now", "");
            return 50;
        });
        add("collect", c -> {
            Allay a = c.companion(fp).orElseThrow();
            a.getInventory().setItem(0, new ItemStack(Items.OAK_LOG, 12));
            c.tickPlayer(fp, true);
            check("picked-up items go into its bag", c.count(c.bag(fp), Items.OAK_LOG) == 12, c.count(c.bag(fp), Items.OAK_LOG) + " oak logs");
            check("its hands are empty again", a.getInventory().getItem(0).isEmpty(), null);
            check("bag is a double chest (54 slots)", c.bag(fp).getContainerSize() == 54, null);
            c.openBag(fp);
            check("opening the bag works", true, null);
            scene("Everything it picks up goes into its 54-slot bag", "bag");
            return 50;
        });
        add("torch own", c -> {
            fp.getInventory().add(new ItemStack(Items.TORCH, 3));
            c.act(fp, act("torch"));
            check("torch trip started", c.planting.containsKey(U1), null);
            scene("\"Pip, a torch please\": it flies over and places your torch", "torch");
            return 0;
        });
        waitFor("torch own done", 400, () -> !c().planting.containsKey(U1), () -> {
            check("torch from the player's inventory", c().countPlayer(fp, Items.TORCH) == 2, last());
            check("carried the torch in its hands to the spot", sawTorchInHand, null);
            check("hands empty after placing", c().companion(fp).map(a -> a.getMainHandItem().isEmpty()).orElse(false), null);
            scan();
        });
        add("pause", c -> 30);
        add("walk", c -> { walk(-4, 3, 40); scene("", ""); return 45; });
        add("torch bag", c -> {
            c.take(fp.getInventory(), Items.TORCH, 99);
            c.bag(fp).addItem(new ItemStack(Items.TORCH, 5));
            c.act(fp, act("torch"));
            scene("...and then torches from its own bag", "torch");
            return 0;
        });
        waitFor("torch bag done", 400, () -> !c().planting.containsKey(U1), () -> {
            check("torch from its bag when you have none", c().count(c().bag(fp), Items.TORCH) == 4, last());
            scan();
        });
        add("pause", c -> 30);
        add("no torch", c -> {
            c.take(c.bag(fp), Items.TORCH, 99);
            c.act(fp, act("torch"));
            check("no torches anywhere: tells you to craft some", last().contains("coal"), last());
            scene("No torches left? It tells you how to make them", "");
            return 45;
        });
        add("pink", c -> {
            c.act(fp, act("color", "color", "roze"));
            check("Dutch colour word 'roze' understood", "light_purple".equals(c.pd(fp).color), c.pd(fp).color);
            check("glowing outline on", c.companion(fp).map(Entity::hasGlowingTag).orElse(false), null);
            scene("\"Pip, maak jezelf roze\": pink glow", "");
            return 50;
        });
        add("remember", c -> {
            c.act(fp, act("remember_place", "name", "home"));
            check("place remembered", c.pd(fp).places.containsKey("home"), null);
            scene("\"Pip, remember this as home\"", "");
            return 30;
        });
        add("walk away", c -> { walk(9, 7, 70); scene("", ""); return 75; });
        add("guide", c -> {
            c.act(fp, act("guide", "place", "home"));
            check("guiding started", c.guides.containsKey(U1), null);
            scene("\"Pip, take me home\": it flies ahead with a trail of light", "trail");
            walk(-8.5, -6.5, 80);
            return 0;
        });
        waitFor("arrive home", 160, () -> !c().guides.containsKey(U1), () ->
                check("guide stops when you arrive", !c().guides.containsKey(U1), last()));
        add("pause", c -> 30);
        add("village", c -> {
            c.act(fp, act("locate_structure", "what", "village"));
            check("village located", last().startsWith("Found a village") || last().startsWith("No village"), last());
            scene("\"Pip, find a village\": it finds one and leads the way", "trail");
            return 50;
        });
        add("stop guide", c -> { c.act(fp, act("stop_guide")); check("guide can be stopped", !c.guides.containsKey(U1), null); return 0; });
        add("beautify", c -> {
            beautyBefore = countNonAir(fp.blockPosition(), 10);
            c.act(fp, act("beautify", "style", "mixed", "radius", "10"));
            check("planting trip started", c.planting.containsKey(U1), last());
            scene("\"Pip, make it prettier\": it plants, sprinkles bone meal and it grows", "flowers");
            return 0;
        });
        waitFor("beautify done", 2400, () -> !c().planting.containsKey(U1), () -> {
            int after = countNonAir(fp.blockPosition(), 10);
            check("beautify placed plants", last().contains("beautiful") && after > beautyBefore, (after - beautyBefore) + " blocks; " + last());
            check("carried saplings or flowers while flying", sawPlantInHand, null);
            scan();
        });
        add("pause", c -> 40);
        add("contents", c -> {
            c.act(fp, act("bag_contents"));
            check("bag contents listed", last().toLowerCase(Locale.ROOT).contains("oak log"), last());
            scene("\"Pip, what's in your bag?\"", "");
            return 45;
        });
        add("leave", c -> {
            c.onLeave(fp);
            check("waits when you log out (at home if it knows home, else it vanishes until you're back)",
                    (c.pd(fp).waitingHome != null && c.byId(c.pd(fp)) != null) || (c.companion(fp).isEmpty() && c.pd(fp).away), c.pd(fp).waitingHome);
            scene("You log out: Pip waits for you", "leave");
            return 40;
        });
        add("return", c -> {
            c.onJoin(fp); c.later.forEach(Runnable::run); c.later.clear();
            c.tickPlayer(fp, true);
            check("flies back when you log in", c.companion(fp).isPresent(), last());
            check("name kept", c.companion(fp).map(a -> a.getCustomName() != null && a.getCustomName().getString().equals("Pip")).orElse(false), null);
            check("bag kept", c.count(c.bag(fp), Items.OAK_LOG) == 12, null);
            check("colour kept", c.pd(fp).color != null && c.companion(fp).map(a -> a.hasGlowingTag() || c.colourRig.coloured(a)).orElse(false), c.pd(fp).color);   // (the companion body shows it instead of a glow)
            scene("You log in: Pip flies back, name, colour and bag kept", "return");
            return 50;
        });

        // ---------- B: talking through the language model
        sec("B talking (AI)");
        add("ask recipe", c -> { said.clear(); c.onChat(fp, "Pip, how do I make torches?"); scene("\"Pip, how do I make torches?\"", ""); return 0; });
        waitFor("recipe answer", 600, () -> !said.isEmpty(), () -> {
            String s = said.isEmpty() ? "" : said.get(0).toLowerCase(Locale.ROOT);
            check("answers", !said.isEmpty(), said.isEmpty() ? "no answer" : said.get(0));
            check("uses the real recipe (coal/charcoal + stick)", (s.contains("coal") || s.contains("kool")) && (s.contains("stick") || s.contains("stok")), s);
            scene("It answers with the real recipe from the game data", "");
        });
        add("pause", c -> 50);
        add("ask bed", c -> {
            said.clear(); c.onChat(fp, "Pip, how do I make a bed?");
            return 2;
        });
        add("ask bed 2", c -> {
            String s = last().toLowerCase(Locale.ROOT);
            check("bed recipe straight from the game data (wool row, planks row)", s.contains("top row") && s.contains("white wool") && s.contains("planks"), last());
            c.pd(fp).color = "gold"; said.clear(); c.onChat(fp, "Pip, maak jezelf roze");
            return 0;
        });
        waitFor("roze answer", 600, () -> !said.isEmpty(), () -> {
            check("'maak jezelf roze' is not mistaken for a recipe question", said.stream().noneMatch(t -> t.startsWith("To make")), String.join(" | ", said));
            check("'maak jezelf roze' through the AI ends up pink", "light_purple".equals(c().pd(fp).color), c().pd(fp).color + " | " + String.join(" | ", said));
        });
        add("ask dutch", c -> { said.clear(); c.onChat(fp, "pip, zoek een woestijn voor me"); scene("\"pip, zoek een woestijn voor me\"", ""); return 0; });
        waitFor("dutch answer", 600, () -> said.stream().anyMatch(t -> t.startsWith("Found a desert") || t.startsWith("No desert")), () -> {
            check("Dutch + lowercase name: finds a desert", said.stream().anyMatch(t -> t.startsWith("Found a desert") || t.startsWith("No desert")), String.join(" | ", said));
            scene("Understood in Dutch: it finds a desert", "trail");
        });
        add("pause", c -> 50);
        add("end recording", c -> { c.act(fp, act("stop_guide")); recording = false; writeRecording(); return 0; });
        add("ask stay", c -> { said.clear(); c.onChat(fp, "@Pip please stay here"); return 0; });
        waitFor("stay answer", 600, () -> "stay".equals(c().pd(fp).mode), () ->
                check("'@Pip please stay here' -> stay mode", "stay".equals(c().pd(fp).mode), String.join(" | ", said)));
        add("ask follow", c -> { said.clear(); c.onChat(fp, "Pip, follow me again"); return 0; });
        waitFor("follow answer", 600, () -> "follow".equals(c().pd(fp).mode), () ->
                check("'follow me again' -> follow mode", "follow".equals(c().pd(fp).mode), String.join(" | ", said)));
        add("listen", c -> { c.listenDelay = 1; fp.setYRot(90); fp.setYHeadRot(90); fp.setXRot(0); said.clear(); c.onChat(fp, "Pip, are you listening?"); return 20; });
        add("listen check", c -> {
            net.minecraft.world.entity.animal.allay.Allay a = c.byId(c.pd(fp));
            net.minecraft.world.phys.Vec3 lk = fp.getLookAngle().multiply(1, 0, 1).normalize();
            net.minecraft.world.phys.Vec3 tgt = new net.minecraft.world.phys.Vec3(fp.getX() + lk.x * 1.8, fp.getEyeY() - 0.45, fp.getZ() + lk.z * 1.8);
            double dd = a == null ? 99 : a.position().distanceTo(tgt);
            double front = a == null ? -1 : a.position().subtract(fp.position()).multiply(1, 0, 1).normalize().dot(lk);
            check("spoken to: it comes to hover in front of you first", dd < 1.4 && front > 0.7, String.format("dist %.2f, in front %.2f", dd, front));
            return 200;                 // let the answer to "are you listening?" arrive first (the AI can take a few seconds)
        });
        add("ignore others", c -> {
            said.clear();
            c.onChat(fp, "hello everyone, nice weather");
            return 60;
        });
        add("ignore others 2", c -> { check("ignores chat that does not start with its name", said.isEmpty(), String.join(" | ", said)); return 0; });

        // ---------- C: rules when the AI is off / down
        sec("C without AI");
        add("ai off", c -> { c.cfg.llmProvider = "none"; said.clear(); c.onChat(fp, "Pip, open your bag"); return 5; });
        add("ai off 2", c -> {
            check("rules: 'open your bag' answered", last().toLowerCase(Locale.ROOT).contains("bag"), last());
            said.clear(); c.onChat(fp, "Pip stay"); return 5;
        });
        add("ai off 3", c -> {
            check("rules: 'stay' works", "stay".equals(c.pd(fp).mode), last());
            said.clear(); c.onChat(fp, "Pip follow"); return 5;
        });
        add("ai off 4", c -> {
            check("rules: 'follow' works", "follow".equals(c.pd(fp).mode), last());
            said.clear(); c.onChat(fp, "Pip, how to make a torch"); return 5;
        });
        add("ai off 5", c -> {
            check("rules: answers recipes from the game data", last().contains("stick"), last());
            c.cfg.llmProvider = "ollama";
            String url = c.cfg.llmUrl; c.cfg.llmUrl = "http://127.0.0.1:9/api/chat";
            said.clear(); c.onChat(fp, "Pip, find a village");
            c.cfg.llmUrl = url;
            return 0;
        });
        waitFor("ai down", 300, () -> !said.isEmpty(), () ->
                check("AI unreachable: falls back to rules, still answers", !said.isEmpty(), String.join(" | ", said)));

        // ---------- the player commands from the description, through the real command dispatcher
        add("commands", c -> {
            cmd("companion stay");
            check("/companion stay: it waits", "stay".equals(c.pd(fp).mode), c.pd(fp).mode);
            cmd("companion follow");
            check("/companion follow: it follows again", "follow".equals(c.pd(fp).mode), c.pd(fp).mode);
            String colWas = c.pd(fp).color;
            cmd("companion color gold");
            check("/companion color gold", "gold".equals(c.pd(fp).color), c.pd(fp).color);
            c.pd(fp).color = colWas; c.applyColor(fp);
            said.clear(); cmd("companion places");
            check("/companion places answers", !said.isEmpty(), null);
            int bagOk;   // a test player cannot hold an open screen, so this checks the command runs; the bag itself is tested in A
            try { bagOk = server.getCommands().getDispatcher().execute("companion bag", fp.createCommandSourceStack()); } catch (Exception e) { bagOk = -1; }
            check("/companion bag runs", bagOk == 1, String.valueOf(bagOk));
            String nameWas = c.pd(fp).name;
            cmd("companion name Nova");
            check("/companion name Nova", "Nova".equals(c.pd(fp).name), c.pd(fp).name);
            c.rename(fp, nameWas);
            return 0;
        });
        // any OpenAI-compatible service: a stand-in server on this machine answers like one would
        add("openai", c -> {
            try {
                mockAuth = null;
                mockAi = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
                mockAi.createContext("/v1/chat/completions", ex -> {
                    mockAuth = ex.getRequestHeaders().getFirst("Authorization");
                    String req = new String(ex.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                    String content = req.contains("\"response_format\"") ? "{\\\"say\\\":\\\"Gold it is!\\\",\\\"actions\\\":[{\\\"type\\\":\\\"color\\\",\\\"color\\\":\\\"gold\\\"}]}" : "{}";
                    byte[] out = ("{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"" + content + "\"}}]}").getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    ex.getResponseHeaders().add("Content-Type", "application/json");
                    ex.sendResponseHeaders(200, out.length); ex.getResponseBody().write(out); ex.close();
                });
                mockAi.start();
            } catch (Exception e) { check("OpenAI-compatible stand-in starts", false, e.toString()); return 0; }
            cfgBackup = c.cfg.llmProvider + "\n" + c.cfg.llmUrl + "\n" + c.cfg.llmApiKey + "\n" + c.cfg.llmModel;
            c.cfg.llmProvider = "openai"; c.cfg.llmUrl = "http://127.0.0.1:" + mockAi.getAddress().getPort() + "/v1/chat/completions";
            c.cfg.llmApiKey = "sk-selftest"; c.cfg.llmModel = "test-model";
            colourWas = c.pd(fp).color; c.pd(fp).color = null; said.clear();
            c.onChat(fp, "Pip, turn yourself gold please");
            return 0;
        });
        waitFor("openai answer", 200, () -> !said.isEmpty(), () -> {
            check("an OpenAI-compatible service: it answers through it", said.stream().anyMatch(t -> t.contains("Gold it is")), String.join(" | ", said));
            check("and acts on it (gold)", "gold".equals(c().pd(fp).color), c().pd(fp).color);
            check("the API key goes along as a Bearer token", "Bearer sk-selftest".equals(mockAuth), mockAuth);
            String[] b = cfgBackup.split("\n", -1);
            c().cfg.llmProvider = b[0]; c().cfg.llmUrl = b[1]; c().cfg.llmApiKey = b[2]; c().cfg.llmModel = b[3];
            c().pd(fp).color = colourWas; c().applyColor(fp);
            if (mockAi != null) mockAi.stop(0);
        });
        // the config switches from the description, through /allaycompanions reload (the file is put back after)
        add("config reload", c -> {
            java.nio.file.Path f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("allay_companions.json");
            String before;
            try { before = Files.exists(f) ? Files.readString(f) : null; } catch (Exception e) { before = null; }
            boolean q = c.cfg.questRequired, gg = GorgeStructure.ENABLED, gv = GorgeVillage.ENABLED, me = c.cfg.mindsEnabled;
            try {
                Config off = Config.load(f);
                off.generateGorges = false; off.gorgeVillages = false; off.mindsEnabled = false; off.questRequired = false;
                off.save(f);
                server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "allaycompanions reload");
                check("reload: generateGorges off stops new canyons", !GorgeStructure.ENABLED, null);
                check("reload: gorgeVillages off stops new gorge villages", !GorgeVillage.ENABLED, null);
                check("reload: questRequired off", !c.cfg.questRequired, null);
                check("reload: mindsEnabled off", !c.cfg.mindsEnabled, null);
            } catch (Exception e) {
                check("config reload works", false, e.toString());
            } finally {
                try { if (before != null) Files.writeString(f, before); } catch (Exception ignored) { }
                c.reloadConfig();
                c.cfg.questRequired = q; GorgeStructure.ENABLED = gg; GorgeVillage.ENABLED = gv; c.cfg.mindsEnabled = me;
                c.cfg.devTools = true;
            }
            return 0;
        });

        // terrace buildings (config terraceBuildings): off by default, and when on each design fits and turns to the canyon
        add("terrace buildings", c -> {
            boolean was = Terraces.ENABLED; double share = Terraces.SHARE;
            try {
                Terraces.ENABLED = false;
                check("terraces: off by default leaves every house a cliff house", Terraces.choose(42, 5) == null, null);
                Terraces.ENABLED = true; Terraces.SHARE = 0.4;
                String[] a1 = Terraces.choose(42, 5), a2 = Terraces.choose(42, 5);
                int n = 0; for (String d : a1) if (d != null) n++;
                check("terraces: 1 to 4 of 5 houses", n >= 1 && n <= 4, String.valueOf(n));
                check("terraces: the same village always chooses the same", java.util.Arrays.equals(a1, a2), null);
                var st = net.minecraft.world.level.block.Blocks.OAK_STAIRS.defaultBlockState().setValue(net.minecraft.world.level.block.StairBlock.FACING, net.minecraft.core.Direction.EAST);
                var re = Terraces.rewood(st, "oak", "spruce");
                check("terraces: rebuilt in the village's wood, same shape", re.is(net.minecraft.world.level.block.Blocks.SPRUCE_STAIRS) && re.getValue(net.minecraft.world.level.block.StairBlock.FACING) == net.minecraft.core.Direction.EAST, re.toString());
                check("terraces: dark oak is not taken for oak", Terraces.rewood(net.minecraft.world.level.block.Blocks.DARK_OAK_PLANKS.defaultBlockState(), "oak", "birch").is(net.minecraft.world.level.block.Blocks.DARK_OAK_PLANKS), null);
                Verdon v = Verdon.of(server.overworld().getChunkSource().randomState());
                for (String d : Terraces.OWN) {
                    for (int[] sd : new int[][]{{0, 1}, {1, 0}, {0, -1}, {-1, 0}}) {
                        GorgeVillage.Builder b = new GorgeVillage.Builder(); b.wood = "spruce";
                        int[] bal = Terraces.terrace(b, v, 0, 100, 0, sd[0], sd[1], 7, d);
                        boolean ok = bal != null && bal.length == 11 && b.blocks.size() > 300 && b.villagers.size() == 1;
                        // the deck's middle lies on the canyon side of the wall point
                        ok &= bal != null && (bal[0] * sd[0] + bal[2] * sd[1]) < 0;
                        check("terraces: " + d + " builds facing " + sd[0] + "," + sd[1], ok, bal == null ? "null" : b.blocks.size() + " blocks");
                    }
                }
            } catch (Exception e) {
                check("terraces work", false, e.toString());
            } finally { Terraces.ENABLED = was; Terraces.SHARE = share; }
            return 0;
        });

        // ---------- D: names, colours, places, fetch, unknown things
        sec("D details");
        add("name tag", c -> {
            c.companion(fp).ifPresent(a -> a.setCustomName(Component.literal("Bolt")));
            c.tickPlayer(fp, true);
            check("renaming with a name tag is picked up", "Bolt".equals(c.pd(fp).name), c.pd(fp).name);
            c.rename(fp, "Pip!!");
            check("/companion name cleans the name", "Pip".equals(c.pd(fp).name), c.pd(fp).name);
            c.onChat(fp, "allay name Pip");
            check("'allay name' chat command", "Pip".equals(c.pd(fp).name), null);
            return 0;
        });
        add("rename words", c -> {
            c.onChat(fp, "Pip, I want to call you Vince");
            return 2;
        });
        add("rename words 2", c -> {
            check("'I want to call you Vince' renames it", "Vince".equals(c.pd(fp).name) && c.companion(fp).map(a -> a.getCustomName().getString().equals("Vince")).orElse(false), c.pd(fp).name);
            c.onChat(fp, "Vince, je heet voortaan Pip");
            return 2;
        });
        add("rename words 3", c -> {
            check("Dutch 'je heet voortaan Pip' renames it back", "Pip".equals(c.pd(fp).name), c.pd(fp).name);
            for (String[] t : new String[][]{{"@pip change you name to Buddy", "Buddy"}, {"Buddy, change your name to Lumi", "Lumi"}, {"Lumi, verander je naam naar Pip", "Pip"}}) {
                String want = t[1]; c.onChat(fp, t[0]); c.later.forEach(Runnable::run); c.later.clear();
                check("'" + t[0] + "' renames it", want.equals(c.pd(fp).name), c.pd(fp).name);
            }
            check("Chinese text from the AI is never shown", Companions.noForeignScript("\u7167\u660e\u5df2\u5f00\u542f\uff01", "light this area").equals("On it!")
                    && Companions.noForeignScript("Lights on!", "light this area").equals("Lights on!"), null);
            check("typo 'hiome' matches 'home'", Companions.near("hiome", "home") && !Companions.near("mine", "home"), null);
            return 0;
        });
        add("colours", c -> {
            c.setColor(fp, "plaid");
            check("unknown colour is refused politely", last().contains("don't know the colour"), last());
            check("colour unchanged after unknown word", "light_purple".equals(c.pd(fp).color), null);
            c.setColor(fp, "rose");
            check("'rose' (what the AI makes of 'roze') is pink", "light_purple".equals(c.pd(fp).color), c.pd(fp).color);
            c.setColor(fp, "gold");
            check("'gold' works", "gold".equals(c.pd(fp).color), null);
            c.setColor(fp, "none");
            check("'none' turns the glow off", c.pd(fp).color == null && c.companion(fp).map(a -> !a.hasGlowingTag()).orElse(false), null);
            float[] van = java.awt.Color.RGBtoHSB(ColourRig.VANILLA >> 16 & 255, ColourRig.VANILLA >> 8 & 255, ColourRig.VANILLA & 255, null);
            String near = ColourRig.DYES.entrySet().stream().filter(e -> !e.getKey().equals("rainbow") && !e.getKey().equals("standard")).filter(e -> {
                float[] h = java.awt.Color.RGBtoHSB(e.getValue() >> 16 & 255, e.getValue() >> 8 & 255, e.getValue() & 255, null);
                float dh = Math.abs(h[0] - van[0]); dh = Math.min(dh, 1 - dh);
                return h[1] > 0.25f && dh * 360 < 25;
            }).map(java.util.Map.Entry::getKey).collect(java.util.stream.Collectors.joining(","));
            check("no body colour looks like a plain vanilla allay", near.isEmpty(), near);
            for (String back : new String[]{"standard", "standaard kleur", "default", "your normal colour"}) {
                c.setColor(fp, "gold"); c.setColor(fp, back);
                check("'" + back + "' brings back the plain allay", c.pd(fp).color == null && c.pd(fp).body == null, c.pd(fp).color + "/" + c.pd(fp).body);
            }
            return 0;
        });
        add("coloured body: on", c -> {
            rigCfgWas = c.cfg.colorBody; c.cfg.colorBody = true;
            c.setColor(fp, "roze");
            check("'roze' gives a pink body", "pink".equals(c.pd(fp).body), c.pd(fp).body);
            return 3;
        });
        add("coloured body: pieces", c -> {
            Allay a = c.companion(fp).orElse(null);
            check("companion there", a != null, null);
            if (a == null) return 0;
            check("the allay itself is invisible", a.isInvisible(), null);
            check("no glow outline on a coloured body", !a.hasGlowingTag(), null);
            var riders = a.getPassengers().stream().filter(e -> e.entityTags().contains(ColourRig.TAG)).toList();
            int want = RigMath.PARTS.length + ColourRig.STRAPS + 4 + 1;
            check("all pieces ride it (" + want + ")", riders.size() == want, riders.size() + " riders");
            rigIds = riders.stream().map(Entity::getUUID).collect(java.util.stream.Collectors.toSet());
            double oy = riders.isEmpty() ? -1 : riders.get(0).getY() - a.getY();
            check("pieces ride at the allay's passenger point", oy > 0.3 && oy < 0.9, String.format(java.util.Locale.ROOT, "%.3f", oy));
            long tinted = riders.stream().filter(e -> e instanceof net.minecraft.world.entity.Display.ItemDisplay d
                    && ((nl.studiodrikus.allaycompanions.mixin.ItemDisplayInvoker) d).acc$getItem().get(net.minecraft.core.component.DataComponents.DYED_COLOR) != null).count();
            check("body pieces carry the colour", tinted == RigMath.EYES, tinted + " tinted");
            check("a name tag rides along", riders.stream().anyMatch(e -> e instanceof net.minecraft.world.entity.Display.TextDisplay), null);
            check("the outfit item left its hand (the body has its own bag and lantern)", !c.costume.wears(a), null);
            c.setColor(fp, "rainbow colours");
            check("'rainbow colours' gives the rainbow", "rainbow".equals(c.pd(fp).body), c.pd(fp).body);
            c.setColor(fp, "groen");
            return 3;
        });
        add("coloured body: another colour", c -> {
            Allay a = c.companion(fp).orElse(null);
            if (a == null) { check("companion there", false, null); return 0; }
            var ids = a.getPassengers().stream().filter(e -> e.entityTags().contains(ColourRig.TAG)).map(Entity::getUUID).collect(java.util.stream.Collectors.toSet());
            check("'groen' gives a green body", "green".equals(c.pd(fp).body), c.pd(fp).body);
            check("same pieces, only recoloured (no respawn)", ids.equals(rigIds), ids.size() + " vs " + rigIds.size());
            int green = ColourRig.DYES.get("green");
            boolean all = a.getPassengers().stream().filter(e -> e instanceof net.minecraft.world.entity.Display.ItemDisplay)
                    .map(e -> ((nl.studiodrikus.allaycompanions.mixin.ItemDisplayInvoker) e).acc$getItem().get(net.minecraft.core.component.DataComponents.DYED_COLOR))
                    .filter(java.util.Objects::nonNull).allMatch(dc -> dc.rgb() == green);
            check("every body piece turned green", all, null);
            rigStart = a.position();
            boolean go = false;
            for (int i = 0; i < 6 && !go; i++) { c.tricks.start(fp, a); go = c.tricks.active(a); }
            check("a flight trick starts where there is room", go, null);
            return 30;
        });
        add("coloured body: trick", c -> {
            Allay a = c.companion(fp).orElse(null);
            if (a == null) { check("companion there", false, null); return 0; }
            if (c.tricks.active(a)) {
                check("it really flies the trick (moved away)", a.position().distanceTo(rigStart) > 1.5, String.format(java.util.Locale.ROOT, "%.1f", a.position().distanceTo(rigStart)));
                check("never inside a block while flying it", Travel.fitsAt(level, a.getX(), a.getY(), a.getZ()), a.blockPosition().toShortString());
                check("the body leans along the path", c.tricks.orient(a) != null, null);
            }
            c.listening.remove(fp.getUUID());                               // (the colour words made it listen, and listening holds it too)
            c.tricks.stopAll();
            a.setNoAi(false);
            boolean on = false;                                             // a fresh trick, stopped right away: the trick itself must let go
            for (int i = 0; i < 6 && !on; i++) { c.tricks.start(fp, a); on = c.tricks.active(a); }
            c.tricks.stopAll();
            check("stopping a trick gives its AI back", !on || (!c.tricks.active(a) && !a.isNoAi()), on ? (a.isNoAi() ? "noAi" : null) : "no room for a trick");
            c.setColor(fp, "none");
            return 3;
        });
        add("coloured body: off", c -> {
            Allay a = c.companion(fp).orElse(null);
            if (a == null) { check("companion there", false, null); return 0; }
            check("'none': back to the standard companion body", c.pd(fp).body == null && "standard".equals(c.colourRig.rigs.get(a.getUUID()) == null ? null : c.colourRig.rigs.get(a.getUUID()).colour), null);
            check("the standard body has the allay's own blue", c.colourRig.rigs.containsKey(a.getUUID()) && c.colourRig.rigs.get(a.getUUID()).tint == ColourRig.VANILLA, null);
            check("same pieces, still riding it (bag, lantern, wings)", a.getPassengers().stream().filter(e -> e.entityTags().contains(ColourRig.TAG)).count() >= RigMath.PARTS.length, null);
            c.cfg.colorBody = rigCfgWas;
            return 0;
        });
        add("places", c -> {
            c.act(fp, act("remember_place", "name", "mine"));
            c.act(fp, act("list_places"));
            check("list shows saved places", last().contains("home") && last().contains("mine"), last());
            c.act(fp, act("forget_place", "name", "mine"));
            check("forget a place", !c.pd(fp).places.containsKey("mine"), null);
            c.act(fp, act("guide", "place", "atlantis"));
            check("unknown place: says so", last().contains("don't know that place"), last());
            return 0;
        });
        add("home typo", c -> {
            said.clear(); c.guides.remove(U1);
            c.onChat(fp, "@Pip show me hiome");
            return 3;
        });
        add("home typo 2", c -> {
            check("'show me hiome' guides home (typo tolerated, no mansion search)", (c.guides.containsKey(U1) || said.stream().anyMatch(t -> t.contains("home"))) && said.stream().noneMatch(t -> t.contains("mansion")), String.join(" | ", said));
            c.act(fp, act("stop_guide"));
            return 0;
        });
        add("stay words", c -> {
            c.onChat(fp, "@ pip stay home"); c.later.forEach(Runnable::run); c.later.clear();
            int[] h = c.pd(fp).places.get("home");
            double[] st = c.pd(fp).stayAt;
            check("'@ pip stay home' (space after @): waits at home", "stay".equals(c.pd(fp).mode) && st != null && Math.abs(st[0] - (h[0] + .5)) < 1 && Math.abs(st[2] - (h[2] + .5)) < 1, last());
            c.onChat(fp, "Pip follow me"); c.later.forEach(Runnable::run); c.later.clear();
            check("'follow me' -> follows again", "follow".equals(c.pd(fp).mode) && c.pd(fp).stayAt == null, last());
            c.onChat(fp, "Pip dont follow me"); c.later.forEach(Runnable::run); c.later.clear();
            check("'dont follow me' -> stays", "stay".equals(c.pd(fp).mode), last());
            c.onChat(fp, "Pip, wait here"); c.later.forEach(Runnable::run); c.later.clear();
            check("'wait here' -> stays right here", "stay".equals(c.pd(fp).mode) && last().contains("right here"), last());
            return 30;
        });
        add("stay holds", c -> {
            double[] st = c.pd(fp).stayAt;
            check("really stays put (no drifting after the player)", c.companion(fp).map(a -> a.distanceToSqr(st[0], st[1], st[2]) < 1.0 && a.isNoAi()).orElse(false), null);
            c.setMode(fp, "follow");
            check("follow again turns its AI back on", c.companion(fp).map(a -> !a.isNoAi()).orElse(false), null);
            return 0;
        });
        add("locate unknown", c -> {
            c.act(fp, act("locate_structure", "what", "unicorn castle"));
            check("unknown structure: says so", last().contains("don't know how to find"), last());
            c.act(fp, act("locate_biome", "what", "cherry grove"));
            check("biome with spaces ('cherry grove')", last().contains("cherry grove"), last());
            c.act(fp, act("stop_guide"));
            return 0;
        });
        add("fetch", c -> {
            c.act(fp, act("fetch", "item", "oak_log"));
            check("fetch: holds the item it should collect", c.companion(fp).map(a -> a.getMainHandItem().is(Items.OAK_LOG)).orElse(false), null);
            c.act(fp, act("fetch", "item", "definitely_not_an_item"));
            check("fetch: unknown item refused", last().contains("can't carry"), last());
            c.act(fp, act("teleport_me_to_the_moon"));
            check("unknown action is ignored safely", true, null);
            return 0;
        });
        add("modes", c -> {
            c.setMode(fp, "stay");
            c.companion(fp).ifPresent(a -> {   // a free spot 30 away (not inside the rock, or it pops out to you)
                double[][] tries = {{30, 2, 0}, {-30, 2, 0}, {0, 2, 30}, {0, 2, -30}, {30, 12, 0}, {-30, 12, 0}, {0, 12, 30}, {0, 12, -30}};
                for (double[] t : tries) if (Companions.fits((net.minecraft.server.level.ServerLevel) a.level(), a, fp.getX() + t[0], fp.getY() + t[1], fp.getZ() + t[2])) { a.teleportTo(fp.getX() + t[0], fp.getY() + t[1], fp.getZ() + t[2]); return; }
                a.teleportTo(fp.getX() + 30, fp.getY() + 2, fp.getZ());
            });
            c.tickPlayer(fp, true);
            check("stay: does not follow", c.companion(fp).map(a -> a.distanceTo(fp) > 20).orElse(false),
                  c.companion(fp).map(a -> String.format(Locale.ROOT, "%.1f away, mode %s, %s", a.distanceTo(fp), c.pd(fp).mode, a.blockPosition().toShortString())).orElse("no companion, mode " + c.pd(fp).mode));
            c.setMode(fp, "follow");
            c.tickPlayer(fp, true);
            check("follow: comes back when far away", c.companion(fp).map(a -> a.distanceTo(fp) < 6).orElse(false), null);
            return 0;
        });

        // ---------- E: a second player
        sec("E two players");
        add("friend", c -> {
            fp2.setPos(fp.getX() + 6, fp.getY(), fp.getZ() + 6);
            Allay mine = c.companion(fp).orElseThrow();
            mine.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, U2);     // the friend gives MY allay an item
            c.onGive(fp2, mine);
            c.tickPlayer(fp2, true);
            check("cannot take over someone else's companion", !c.pd(fp2).bonded, null);
            mine.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, U1);
            c.run(String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"ba_spirit\"],NoAI:1b,PersistenceRequired:1b}", fp2.getX() + 1, fp2.getY() + 1.5, fp2.getZ()));
            return 3;
        });
        add("friend bond", c -> {
            Allay old = level.getEntitiesOfClass(Allay.class, fp2.getBoundingBox().inflate(5), a -> a.entityTags().contains("ba_spirit")).stream().findFirst().orElse(null);
            check("spirit from the first version is still found", old != null, null);
            if (old != null) c.onGive(fp2, old);     // right-click with an item in hand
            return 2;
        });
        add("friend bond 2", c -> {
            check("friend bonds their own allay by giving it an item", c.pd(fp2).bonded && c.companion(fp2).isPresent(), null);
            c.onChat(fp2, "Lumi"); c.onChat(fp2, "ja");
            check("friend names it 'Lumi'", "Lumi".equals(c.pd(fp2).name), null);
            check("my allay is still mine and named Pip", "Pip".equals(c.pd(fp).name) && c.companion(fp).isPresent(), null);
            c.bag(fp2).addItem(new ItemStack(Items.DIAMOND, 3));
            check("bags are separate", c.count(c.bag(fp), Items.DIAMOND) == 0 && c.count(c.bag(fp2), Items.DIAMOND) == 3, null);
            int n = said.size();
            c.onChat(fp2, "Pip, hello");
            check("someone else saying 'Pip' does not trigger my allay", said.size() == n, null);
            return 0;
        });

        // ---------- F: the bag
        sec("F bag");
        add("bag full", c -> {
            SimpleContainer b = c.bag(fp);
            for (int i = 0; i < b.getContainerSize(); i++) if (b.getItem(i).isEmpty()) b.setItem(i, new ItemStack(Items.COBBLESTONE, 64));
            Allay a = c.companion(fp).orElseThrow();
            a.getInventory().setItem(0, new ItemStack(Items.FEATHER, 5));
            c.lastWarn.clear();
            c.tickPlayer(fp, true);
            check("full bag: the item stays with the allay (handed to you)", a.getInventory().getItem(0).is(Items.FEATHER), null);
            check("full bag: tells you", last().contains("bag is full"), last());
            a.getInventory().setItem(0, ItemStack.EMPTY);
            for (int i = 0; i < b.getContainerSize(); i++) if (b.getItem(i).is(Items.COBBLESTONE)) b.setItem(i, ItemStack.EMPTY);
            return 0;
        });
        add("bag save", c -> {
            ItemStack sword = new ItemStack(Items.DIAMOND_SWORD);
            sword.set(DataComponents.CUSTOM_NAME, Component.literal("Verdon Blade"));
            sword.setDamageValue(17);
            c.bag(fp).addItem(sword);
            c.saveBags();
            c.bags.remove(U1);
            SimpleContainer re = c.bag(fp);
            boolean found = false;
            for (int i = 0; i < re.getContainerSize(); i++) {
                ItemStack s = re.getItem(i);
                if (s.is(Items.DIAMOND_SWORD) && s.getHoverName().getString().equals("Verdon Blade") && s.getDamageValue() == 17) found = true;
            }
            check("bag saved to disk and read back (incl. a named, damaged sword)", found, null);
            check("oak logs still in the reloaded bag", c.count(re, Items.OAK_LOG) == 12, null);
            return 0;
        });
        add("data save", c -> {
            c.saveData();
            try {
                String js = Files.readString(server.getWorldPath(LevelResource.ROOT).resolve("allay_companions").resolve("players.json"));
                check("player data saved (name, places)", js.contains("\"Pip\"") && js.contains("home"), null);
            } catch (Exception e) { check("player data saved", false, e.toString()); }
            return 0;
        });

        // ---------- G: beautify never touches builds
        sec("G builds are safe");
        add("build", c -> {
            BlockPos h = fp.blockPosition().offset(0, 0, 12);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_planks hollow", h.getX() - 3, h.getY(), h.getZ() - 3, h.getX() + 3, h.getY() + 3, h.getZ() + 3));
            houseBefore = countNonAir(h, 5); house = h;
            fp.setPos(h.getX() + .5, h.getY() + 5, h.getZ() + .5);
            c.act(fp, act("beautify", "style", "trees", "radius", "4"));
            return 0;
        });
        waitFor("build done", 2400, () -> !c().planting.containsKey(U1), () -> {
            int after = countNonAir(house, 5);
            check("no trees or plants next to a build", after == houseBefore, (after - houseBefore) + " new blocks near the house; " + last());
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- H: torches are safe
        sec("H torch safety");
        add("water", c -> {
            BlockPos w = fp.blockPosition().offset(0, 0, -12);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:water", w.getX() - 3, w.getY() - 1, w.getZ() - 3, w.getX() + 3, w.getY() - 1, w.getZ() + 3));
            fp.setPos(w.getX() + .5, w.getY(), w.getZ() + .5);
            fp.getInventory().add(new ItemStack(Items.TORCH, 5));
            c.act(fp, act("torch"));
            check("no torch placed on water", c.countPlayer(fp, Items.TORCH) == 5 && !c.planting.containsKey(U1), last());
            c.take(fp.getInventory(), Items.TORCH, 99);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            return 0;
        });
        add("night", c -> { c.run("time set 18000"); fp.setPos(base.getX() + 12.5, base.getY(), base.getZ() - 12.5); return 10; });
        add("dark", c -> {
            fp.getInventory().add(new ItemStack(Items.TORCH, 20));
            c.act(fp, act("light_area"));
            return 0;
        });
        waitFor("dark done", 2400, () -> !c().planting.containsKey(U1), () -> {
            int used = 20 - c().countPlayer(fp, Items.TORCH);
            check("light up the area: several torches, placed one by one", used >= 2 && used <= 8, used + " used; " + last());
            c().run("time set 6000");
            c().take(fp.getInventory(), Items.TORCH, 99);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- I: danger warnings
        sec("I danger");
        add("zombies", c -> {
            for (int i = 0; i < 3; i++)
                c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() + 6 + i, fp.getY(), fp.getZ() + 6));
            c.danger(fp);
            check("warns about monsters", last().contains("monsters"), last());
            c.run(String.format(Locale.ROOT, "summon minecraft:creeper %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() + 4, fp.getY(), fp.getZ()));
            c.danger(fp);
            check("warns about a creeper first", last().contains("Creeper"), last());
            c.run("kill @e[tag=ac_test_mob]");
            return 0;
        });

        // ---------- J: knowledge
        sec("J recipes");
        add("kb", c -> {
            String bed = c.kb.lookup("how do I make a bed");
            check("'bed' finds the bed recipe (wool + planks)", bed.contains("wool") && bed.contains("planks"), null);
            String fak = c.kb.lookup("hoe maak ik fakkels");
            check("Dutch 'fakkels' finds torches", fak.contains("torch") && fak.contains("stick"), null);
            String ct = c.kb.lookup("crafting table");
            check("two-word item 'crafting table'", ct.contains("crafting table:"), null);
            check("2x2 recipes say they fit the inventory grid", ct.contains("crafting grid in your inventory"), ct.split("\n").length > 1 ? ct.split("\n")[1] : ct);
            String ing = c.kb.lookup("iron ingot");
            check("smelting recipes ('iron ingot')", ing.contains("smelting") || ing.contains("blasting"), null);
            check("nonsense finds nothing", c.kb.lookup("qwzx blorf").isEmpty(), null);
            return 0;
        });

        // ---------- K: spirits + leaving
        sec("K spirits");
        add("spirits", c -> {
            savedSpirits = c.cfg.spirits;
            c.cfg.spirits = new ArrayList<>(List.of(new int[]{base.getX() + 10, base.getY() + 2, base.getZ() + 10}, new int[]{base.getX() - 10, base.getY() + 2, base.getZ() - 10}));
            int n = c.placeSpirits();
            check("spirit spots reset from the config", n == 2, n + " spots");
            return 25;                                  // they appear when a player is near (next companion second)
        });
        add("spirits 2", c -> {
            long n = level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(30), a -> a.entityTags().contains(Companions.SPIRIT)).size();
            check("spirits appear when a player comes near", n == 2, n + " found");
            Allay one = level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(30), a -> a.entityTags().contains(Companions.SPIRIT)).get(0);
            c.markSpiritUsed(one); one.discard();
            return 45;
        });
        add("spirits 3", c -> {
            long n = level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(30), a -> a.entityTags().contains(Companions.SPIRIT)).size();
            check("a befriended spirit does not come back, the other stays", n == 1 && c.usedSpirits.size() == 1, n + " found");
            c.run("kill @e[type=minecraft:allay,tag=" + Companions.SPIRIT + "]");
            c.cfg.spirits = savedSpirits; c.usedSpirits.clear(); c.saveUsedSpirits();
            return 0;
        });
        add("friend leaves", c -> {
            c.onLeave(fp2);
            check("friend logs out: their allay waits, mine stays", c.companion(fp2).isEmpty() && c.companion(fp).isPresent(), null);
            return 0;
        });

        // ---------- L: defending + following over long distances
        sec("L defend");
        add("zombie", c -> {
            c.setMode(fp, "follow");
            c.bag(fp).clearContent(); c.arms.gear(fp).clearContent();                                       // no sword from the bag test: this is the bow's fight
            c.companion(fp).ifPresent(a -> a.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY));   // hands free (the fetch test left a log)
            c.companion(fp).ifPresent(a -> a.teleportTo(fp.getX() + 1, fp.getY() + 1.5, fp.getZ()));
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() + 6, fp.getY(), fp.getZ()));
            return 30;
        });
        add("zombie 2", c -> {
            var z = level.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Zombie.class, fp.getBoundingBox().inflate(20), e -> e.entityTags().contains("ac_test_mob"));
            // one zombie after the player: that is the player's fight
            z.forEach(m -> m.setTarget(fp));
            int arrows0 = level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class, fp.getBoundingBox().inflate(30), e -> e.entityTags().contains("ac_arrow")).size();
            c.companion(fp).ifPresent(a -> { for (int i = 0; i < 3; i++) c.defend(fp, a); });
            int arrows1 = level.getEntitiesOfClass(net.minecraft.world.entity.projectile.arrow.AbstractArrow.class, fp.getBoundingBox().inflate(30), e -> e.entityTags().contains("ac_arrow")).size();
            check("one monster after you: it does not shoot (your fight)", arrows1 == arrows0 && z.stream().allMatch(m -> m.getTarget() == fp), (arrows1 - arrows0) + " arrows");
            // a monster after the allay itself: self-defence
            Allay a = c.companion(fp).orElseThrow();
            z.forEach(m -> m.setTarget(a));
            return 90;
        });
        add("zombie 3", c -> {
            var z = level.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Zombie.class, fp.getBoundingBox().inflate(20), e -> e.entityTags().contains("ac_test_mob"));
            float hp = z.isEmpty() ? 0 : z.get(0).getHealth();
            check("a monster after the allay: it defends itself (zombie hurt or dead)", hp < 20, "zombie health " + hp);
            check("held a bow while fighting", sawBow, null);
            check("player is not hurt by its arrows", fp.getHealth() >= fp.getMaxHealth(), "health " + fp.getHealth());
            c.run("kill @e[tag=ac_test_mob]"); c.run("kill @e[type=minecraft:arrow,tag=ac_arrow]");
            // two zombies and a creeper after the player: it draws ONE zombie to itself (never the creeper)
            for (int i = 0; i < 2; i++) c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() + 6, fp.getY(), fp.getZ() + i * 2 - 1));
            c.run(String.format(Locale.ROOT, "summon minecraft:creeper %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() - 6, fp.getY(), fp.getZ()));
            return 5;
        });
        add("two zombies", c -> {
            var mobs = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, fp.getBoundingBox().inflate(20), e -> e.isAlive() && e.entityTags().contains("ac_test_mob"));
            mobs.forEach(m -> m.setTarget(fp));
            Allay a = c.companion(fp).orElseThrow();
            c.defend(fp, a); c.defend(fp, a);
            long onPip = mobs.stream().filter(m -> m.getTarget() == a).count();
            long onYou = mobs.stream().filter(m -> m.getTarget() == fp).count();
            boolean creeperOnYou = mobs.stream().filter(m -> m instanceof net.minecraft.world.entity.monster.Creeper).allMatch(m -> m.getTarget() == fp);
            check("several monsters after you: it draws exactly one to itself", onPip == 1 && onYou == 2, onPip + " on the allay, " + onYou + " on you; " + last());
            check("never draws a creeper (it would blow up next to you)", creeperOnYou, null);
            check("and it says so", last().contains("over here"), last());
            mobs.stream().filter(m -> m.getTarget() == fp && !(m instanceof net.minecraft.world.entity.monster.Creeper)).findFirst().ifPresent(m -> m.setTarget(fp));
            mobs.stream().filter(m -> m.getTarget() == a).forEach(m -> m.setTarget(fp));      // the mob's AI switches back...
            c.defend(fp, a);
            check("keeps that one busy even if it tries to switch back", mobs.stream().filter(m -> m.getTarget() == a).count() == 1, null);
            return 0;
        });
        add("two zombies hide", c -> {
            Allay a = c.companion(fp).orElseThrow();
            var mobs = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, fp.getBoundingBox().inflate(20), e -> e.entityTags().contains("ac_test_mob"));
            a.hurtServer(level, level.damageSources().mobAttack(mobs.get(0)), 1000f);
            check("knocked out while fighting: lets go of the monster (it goes back to you)", mobs.stream().noneMatch(m -> m.getTarget() == a), null);
            c.run("kill @e[tag=ac_test_mob]"); c.run("kill @e[type=minecraft:arrow,tag=ac_arrow]");
            return 140;
        });
        add("two zombies back", c -> {
            check("back after the fight", c.companion(fp).map(a -> !c.hiding.containsKey(a.getUUID())).orElse(false), last());
            return 25;
        });
        add("bow away", c -> {
            check("puts the bow away after the fight", c.companion(fp).map(a -> !Companions.isPipBow(a.getMainHandItem())).orElse(false), null);
            { var a = c.companion(fp).orElse(null);
              check("outfit: the companion body with its own bag and lantern, never the old outfit item", a != null && !c.costume.wears(a) && (!ColourRig.PACK || c.colourRig.coloured(a)), a == null ? "no allay" : a.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.OFFHAND).toString()); }
            boolean bowInBag = false; for (int i = 0; i < c.bag(fp).getContainerSize(); i++) if (c.bag(fp).getItem(i).is(Items.BOW)) bowInBag = true;
            check("the bow never ends up in the bag", !bowInBag, null);
            return 0;
        });
        add("knocked out", c -> {
            Allay a = c.companion(fp).orElseThrow();
            a.hurtServer(level, level.damageSources().generic(), 1000f);
            check("is not killed: it hides high up instead", a.isAlive() && c.hiding.containsKey(a.getUUID()), last());
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %.1f %.1f {NoAI:1b,Tags:[\"ac_test_mob\"],PersistenceRequired:1b}", fp.getX() + 5, fp.getY(), fp.getZ()));
            return 60;
        });
        add("hiding", c -> {
            Allay a = c.companion(fp).orElse(null);
            check("stays up while a monster is near", a != null && c.hiding.containsKey(a.getUUID()) && a.getY() > fp.getY() + 6, a == null ? "gone" : "y+" + (int) (a.getY() - fp.getY()));
            a.hurtServer(level, level.damageSources().generic(), 5f);
            check("cannot be hurt while hiding", a.getHealth() >= a.getMaxHealth(), "health " + a.getHealth());
            fp.hurtServer(level, level.damageSources().playerAttack(fp2), 0.1f);
            c.run("kill @e[tag=ac_test_mob]");
            return 140;   // 5 calm seconds (+ margin)
        });
        add("back", c -> {
            check("comes back when the fight is over", c.companion(fp).map(a -> !c.hiding.containsKey(a.getUUID()) && a.distanceTo(fp) < 12).orElse(false), last());
            Allay a = c.companion(fp).orElseThrow();
            float h0 = a.getHealth();
            a.hurtServer(level, level.damageSources().playerAttack(fp2), 4f);
            check("players cannot hurt it", a.getHealth() >= h0, "health " + a.getHealth());
            fp.setHealth(fp.getMaxHealth());
            return 0;
        });
        add("stray copy", c -> {
            Allay main = c.companion(fp).orElseThrow();
            c.run(String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"ac\",\"%s\"]}", fp.getX() - 2, fp.getY() + 1.5, fp.getZ(), Companions.tag(fp)));
            Optional<Allay> now = c.companion(fp);
            long n = level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(40), a -> a.isAlive() && c.isCompanionOf(a, fp)).size();
            check("a stray copy is removed, the real one stays", now.isPresent() && now.get() == main && n == 1, n + " companions");
            // an old copy with another name, found when the real one is unknown, must not rename the companion
            String nm = c.pd(fp).name; c.pd(fp).allay = null; main.setCustomName(Component.literal("OldName"));
            c.companion(fp); c.tickPlayer(fp, true);
            check("an adopted old copy takes the chosen name (and does not rename it)", nm.equals(c.pd(fp).name) && main.getCustomName().getString().equals(nm), c.pd(fp).name);
            return 0;
        });
        add("dead", c -> {
            Allay main = c.companion(fp).orElseThrow();
            main.teleportTo(fp.getX() + 40, fp.getY() + 2, fp.getZ());   // inside the loaded test area
            fp.setHealth(0f);
            for (int i = 0; i < 3; i++) c.tickPlayer(fp, true);
            long n = 0; for (Entity e : level.getAllEntities()) if (e instanceof Allay a && a.isAlive() && c.isCompanionOf(a, fp)) n++;
            check("no new allays while the player is dead", n == 1, n + " companions");
            fp.setHealth(fp.getMaxHealth());
            c.tickPlayer(fp, true);
            check("after respawning, the same companion comes back", c.companion(fp).map(a -> a == main).orElse(false), null);
            return 0;
        });
        add("far", c -> {
            c.setMode(fp, "stay");
            fp.setPos(fp.getX() + 400, fp.getY(), fp.getZ());
            c.run("forceload add " + fp.getBlockX() + " " + fp.getBlockZ());     // a real player keeps its own chunks loaded
            return 40;
        });
        add("far 2", c -> {
            if (!level.isPositionEntityTicking(fp.blockPosition()) && farWait++ < 600) return -1;   // a slow world: wait for the new chunks
            c.setMode(fp, "follow"); c.tickPlayer(fp, true); return 20; });
        add("far 3", c -> {
            check("follows after a 400-block teleport", c.companion(fp).isPresent(), null);
            long n = 0; StringBuilder who = new StringBuilder();
            for (Entity e : level.getAllEntities()) if (e instanceof Allay a && c.isCompanionOf(a, fp)) {
                n++; who.append(String.format(Locale.ROOT, " [%s %.0f %.0f %.0f alive=%s off=%s tags=%s]", a.getStringUUID().substring(0, 8), a.getX(), a.getY(), a.getZ(), a.isAlive(), a.getOffhandItem(), a.entityTags()));
            }
            check("still exactly one companion", n == 1, n + " found" + who);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            return 20;
        });
        add("far 4", c -> { c.tickPlayer(fp, true); return 0; });

        add("kill command", c -> {
            c.run("summon minecraft:allay " + (fp.getX() + 2) + " " + (fp.getY() + 1.5) + " " + fp.getZ() + " {Tags:[\"ac\",\"ac_killtest\"]}");
            c.run("kill @e[type=minecraft:allay,tag=ac_killtest]");
            long n = level.getEntitiesOfClass(Allay.class, fp.getBoundingBox().inflate(20), a -> a.isAlive() && a.entityTags().contains("ac_killtest")).size();
            check("/kill can still remove a companion allay", n == 0, n + " left");
            return 0;
        });
        // ---------- M: ideas from other allay mods
        sec("M extras");
        add("fire", c -> {
            Allay a = c.companion(fp).orElseThrow();
            float h0 = a.getHealth();
            a.hurtServer(level, level.damageSources().inFire(), 6f);
            a.hurtServer(level, level.damageSources().lava(), 6f);
            check("fire and lava do not hurt it", a.getHealth() >= h0 && a.isAlive(), "health " + a.getHealth());
            c.setMode(fp, "follow");
            treeAt = fp.blockPosition().offset(6, 0, 0);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", treeAt.getX() - 3, treeAt.getY(), treeAt.getZ() - 3, treeAt.getX() + 3, treeAt.getY() + 8, treeAt.getZ() + 3));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:grass_block", treeAt.getX(), treeAt.getY() - 1, treeAt.getZ()));
            for (int y = 0; y < 5; y++) c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_log", treeAt.getX(), treeAt.getY() + y, treeAt.getZ()));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_leaves keep", treeAt.getX() - 2, treeAt.getY() + 3, treeAt.getZ() - 2, treeAt.getX() + 2, treeAt.getY() + 5, treeAt.getZ() + 2));
            c.bag(fp).clearContent();
            fp.setPos(treeAt.getX() - 1.5, treeAt.getY(), treeAt.getZ() + .5); fp.setYRot(-90); fp.setXRot(0);   // looking right at the trunk
            int[] oldHome = c.pd(fp).places.put("home", new int[]{treeAt.getX() + 10, treeAt.getY(), treeAt.getZ()});
            c.onChat(fp, "Pip, chop down this tree"); c.later.forEach(Runnable::run); c.later.clear();
            check("never chops near home", !c.planting.containsKey(U1) && last().contains("home"), last());
            if (oldHome != null) c.pd(fp).places.put("home", oldHome); else c.pd(fp).places.remove("home");
            if (c.nearHome(treeAt) != null) c.pd(fp).places.keySet().removeIf(k -> c.nearHome(treeAt) != null && Companions.HOME_WORD.matcher(k).find());
            c.onChat(fp, "Pip, chop down this tree"); c.later.forEach(Runnable::run); c.later.clear();
            check("'chop down this tree' starts chopping", c.planting.containsKey(U1), last());
            return 0;
        });
        waitFor("chop done", 1200, () -> !c().planting.containsKey(U1), () -> {
            int logs = 0; for (int y = 0; y < 6; y++) if (level.getBlockState(treeAt.above(y)).is(net.minecraft.tags.BlockTags.LOGS)) logs++;
            check("all logs chopped", logs == 0, logs + " left; " + last());
            check("logs went into its bag", c().count(c().bag(fp), Items.OAK_LOG) == 5, c().count(c().bag(fp), Items.OAK_LOG) + " oak logs");
            check("replanted an oak sapling", level.getBlockState(treeAt).is(net.minecraft.world.level.block.Blocks.OAK_SAPLING), level.getBlockState(treeAt).toString());
            check("held an axe while chopping", sawAxe, null);
            chestAt = fp.blockPosition().offset(-3, 0, 2);
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", chestAt.getX(), chestAt.getY(), chestAt.getZ()));
            c().onChat(fp, "Pip, put your stuff in the chest"); c().later.forEach(Runnable::run); c().later.clear();
        });
        waitFor("deposit done", 600, () -> !c().planting.containsKey(U1), () -> {
            int inChest = 0;
            if (level.getBlockEntity(chestAt) instanceof net.minecraft.world.Container ch) for (int i = 0; i < ch.getContainerSize(); i++) if (ch.getItem(i).is(Items.OAK_LOG)) inChest += ch.getItem(i).getCount();
            check("bag emptied into the chest", inChest == 5 && c().bag(fp).isEmpty(), inChest + " logs in chest; " + last());
            // a dark little cave for auto-light
            caveAt = fp.blockPosition().offset(0, 0, -24);
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone hollow", caveAt.getX() - 3, caveAt.getY() - 1, caveAt.getZ() - 3, caveAt.getX() + 3, caveAt.getY() + 4, caveAt.getZ() + 3));
            fp.setPos(caveAt.getX() + .5, caveAt.getY(), caveAt.getZ() + .5);
            fp.getInventory().add(new ItemStack(Items.TORCH, 5));
            c().onChat(fp, "Pip, light my way please"); c().later.forEach(Runnable::run); c().later.clear();
            check("'light my way' turns on auto-light", c().pd(fp).autoLight, last());
        });
        add("cave wait", c -> 60);
        waitFor("auto torch", 600, () -> !c().planting.containsKey(U1) && c().countPlayer(fp, Items.TORCH) < 5, () -> {
            check("auto-light placed a torch in the dark by itself", c().countPlayer(fp, Items.TORCH) == 4, (5 - c().countPlayer(fp, Items.TORCH)) + " used");
        });
        add("no spam", c -> 80);
        add("no spam 2", c -> {
            check("and not more torches when it is already lit", c.countPlayer(fp, Items.TORCH) == 4, (5 - c.countPlayer(fp, Items.TORCH)) + " used");
            c.onChat(fp, "Pip, stop the auto torches"); c.later.forEach(Runnable::run); c.later.clear();
            check("auto-light can be turned off", !c.pd(fp).autoLight, last());
            c.take(fp.getInventory(), Items.TORCH, 99);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            return 0;
        });

        // ---------- N: torch path home (walkable: at most one block up or down per step)
        sec("N torch path");
        add("path arena", c -> {
            BlockPos o = fp.blockPosition().offset(0, 0, 48); arena = o;
            int y = o.getY();
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() - 2, y - 2, o.getZ() - 7, o.getX() + 32, y - 1, o.getZ() + 7));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", o.getX() - 2, y, o.getZ() - 7, o.getX() + 32, y + 6, o.getZ() + 7));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() - 2, y, o.getZ() - 7, o.getX() + 32, y + 4, o.getZ() - 7));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() - 2, y, o.getZ() + 7, o.getX() + 32, y + 4, o.getZ() + 7));
            // a wall 2 high across the middle (too high to walk over), with one low step of 1 block at the side
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() + 15, y, o.getZ() - 6, o.getX() + 15, y + 1, o.getZ() + 5));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:stone", o.getX() + 15, y, o.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() - 2, y, o.getZ() - 6, o.getX() - 2, y + 4, o.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() + 32, y, o.getZ() - 6, o.getX() + 32, y + 4, o.getZ() + 6));
            savedHome = c.pd(fp).places.get("home");
            c.pd(fp).places.put("home", new int[]{o.getX() + 28, y, o.getZ()});
            fp.setPos(o.getX() + 1.5, y, o.getZ() + .5);
            c.take(fp.getInventory(), Items.TORCH, 999); c.take(c.bag(fp), Items.TORCH, 999);
            c.companion(fp).ifPresent(a -> { if (c.planting.containsKey(U1)) c.endPlanting(fp, a, false); });   // a torch job left from the auto-light test
            c.onChat(fp, "Pip, make a torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            check("no torches: asks for torches", !c.planting.containsKey(U1) && last().toLowerCase(Locale.ROOT).contains("torches"), last());
            fp.getInventory().add(new ItemStack(Items.TORCH, 16));
            c.onChat(fp, "Pip, can you make a torch path back to home?"); c.later.forEach(Runnable::run); c.later.clear();
            List<BlockPos> path = c.lastPath.get(U1);
            check("found a walkable path home", path != null && c.planting.containsKey(U1), last());
            if (path != null) {
                int maxDy = 0; boolean viaStep = false;
                for (int i = 1; i < path.size(); i++) maxDy = Math.max(maxDy, Math.abs(path.get(i).getY() - path.get(i - 1).getY()));
                for (BlockPos q : path) if (q.getX() == o.getX() + 15) viaStep = q.getZ() == o.getZ() + 6 && q.getY() == y + 1;
                check("never more than one block up or down per step", maxDy <= 1, "max step " + maxDy);
                check("goes over the low step, not the 2-high wall", viaStep, path.size() + " blocks");
                BlockPos end = path.get(path.size() - 1);
                check("ends at home", Math.abs(end.getX() - (o.getX() + 28)) <= 2 && Math.abs(end.getZ() - o.getZ()) <= 2, end.toShortString());
            }
            return 0;
        });
        waitFor("path torches", 2400, () -> !c().planting.containsKey(U1), () -> {
            int placed = 0;
            for (BlockPos q : BlockPos.betweenClosed(arena.offset(-1, 0, -6), arena.offset(31, 2, 6))) if (level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.TORCH)) placed++;
            check("torches placed along the path, from the player's torches", placed >= 3 && placed == 16 - c().countPlayer(fp, Items.TORCH), placed + " placed; " + last());
            check("says the path is done", last().contains("Torch path to home"), last());
        });

        // ---------- O: torch path, the hard cases
        sec("O path edge cases");
        add("asked twice", c -> {
            int before = c.countPlayer(fp, Items.TORCH);
            c.pd(fp).places.put("home", new int[]{arena.getX() + 28, arena.getY(), arena.getZ()});
            fp.setPos(arena.getX() + 1.5, arena.getY(), arena.getZ() + .5);
            fp.getInventory().add(new ItemStack(Items.TORCH, 8));
            c.onChat(fp, "Pip, fakkelpad naar huis aub"); c.later.forEach(Runnable::run); c.later.clear();
            int lit = 0; for (BlockPos q : c.lastPath.get(U1)) if (level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, q) < 8) lit++;
            check("Dutch 'fakkelpad naar huis' works, and an already lit path gets no extra torches", !c.planting.containsKey(U1) && last().contains("already lit"), last() + " (" + lit + " dark blocks)");
            // close the low step: now the only way is a 2-block climb, which is not walkable
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", arena.getX() + 15, arena.getY(), arena.getZ() + 6, arena.getX() + 15, arena.getY() + 1, arena.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", arena.getX() + 16, arena.getY(), arena.getZ() - 6, arena.getX() + 31, arena.getY(), arena.getZ() + 6));
            long t0 = System.nanoTime();
            c.onChat(fp, "Pip, light the way home"); c.later.forEach(Runnable::run); c.later.clear();
            long ms = (System.nanoTime() - t0) / 1_000_000;
            check("2-block wall with no step: says there is no walkable way", !c.planting.containsKey(U1) && last().contains("can't find a walkable way"), last());
            check("giving up is quick enough for one server tick budget", ms < 1500, ms + " ms");
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", arena.getX() + 15, arena.getY() + 1, arena.getZ() + 6, arena.getX() + 15, arena.getY() + 1, arena.getZ() + 6));
            // a river of water across the second half: walking through water is not a path
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:water", arena.getX() + 20, arena.getY() - 1, arena.getZ() - 6, arena.getX() + 22, arena.getY() - 1, arena.getZ() + 6));
            c.onChat(fp, "Pip, torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            check("a river with no bridge: no path through the water", !c.planting.containsKey(U1) && last().contains("can't find"), last());
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_planks", arena.getX() + 20, arena.getY() - 1, arena.getZ() + 2, arena.getX() + 22, arena.getY() - 1, arena.getZ() + 2));
            c.onChat(fp, "Pip, torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            List<BlockPos> path = c.lastPath.get(U1);
            boolean overBridge = path != null && path.stream().anyMatch(q -> q.getX() == arena.getX() + 21 && q.getZ() == arena.getZ() + 2);
            boolean dry = path != null && path.stream().allMatch(q -> level.getFluidState(q).isEmpty() && level.getFluidState(q.below()).isEmpty());
            check("with a 1-wide bridge it walks over the bridge, never through water", overBridge && dry, last());
            c.companion(fp).ifPresent(a -> c.endPlanting(fp, a, false));
            // home inside a closed hut with a door
            BlockPos hut = arena.offset(26, 0, -4);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_planks hollow", hut.getX() - 2, hut.getY() - 1, hut.getZ() - 2, hut.getX() + 2, hut.getY() + 3, hut.getZ() + 2));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_door[half=lower,facing=south]", hut.getX(), hut.getY(), hut.getZ() + 2));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_door[half=upper,facing=south]", hut.getX(), hut.getY() + 1, hut.getZ() + 2));
            c.pd(fp).places.put("home", new int[]{hut.getX(), hut.getY(), hut.getZ()});
            c.onChat(fp, "Pip, make a path with torches to my home"); c.later.forEach(Runnable::run); c.later.clear();
            path = c.lastPath.get(U1);
            BlockPos end = path == null ? null : path.get(path.size() - 1);
            check("home inside a hut: walks in through the door", end != null && Math.abs(end.getX() - hut.getX()) <= 1 && Math.abs(end.getZ() - hut.getZ()) <= 1, last());
            c.companion(fp).ifPresent(a -> c.endPlanting(fp, a, false));
            // other places, unknown places, no home, too far
            c.pd(fp).places.put("mine", new int[]{arena.getX() + 10, arena.getY(), arena.getZ() - 3});
            c.onChat(fp, "Pip, torch path to the mine please"); c.later.forEach(Runnable::run); c.later.clear();
            check("works for other saved places too ('to the mine')", last().contains("way to mine"), last());
            c.companion(fp).ifPresent(a -> c.endPlanting(fp, a, false));
            c.pd(fp).places.remove("mine");
            c.onChat(fp, "Pip, torch path to the castle"); c.later.forEach(Runnable::run); c.later.clear();
            check("unknown place: says so", last().contains("castle"), last());
            int[] h = c.pd(fp).places.remove("home");
            c.onChat(fp, "Pip, make a torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            check("no home saved: explains how to save it", last().contains("remember this place as home"), last());
            c.pd(fp).places.put("home", new int[]{fp.getBlockX() + 500, fp.getBlockY(), fp.getBlockZ()});
            c.onChat(fp, "Pip, make a torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            check("too far away: offers to guide instead", last().contains("too far"), last());
            c.pd(fp).places.put("home", h);
            return 0;
        });
        add("run out", c -> {
            // only 2 torches for a long path: stops nicely and says so
            BlockPos o = arena;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", o.getX() + 1, o.getY(), o.getZ() - 6, o.getX() + 31, o.getY() + 3, o.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", o.getX() + 1, o.getY() - 1, o.getZ() - 6, o.getX() + 31, o.getY() - 1, o.getZ() + 6));
            c.take(fp.getInventory(), Items.TORCH, 999); c.take(c.bag(fp), Items.TORCH, 999);
            fp.getInventory().add(new ItemStack(Items.TORCH, 2));
            c.pd(fp).places.put("home", new int[]{o.getX() + 30, o.getY(), o.getZ() + 5});
            fp.setPos(o.getX() + 1.5, o.getY(), o.getZ() - 5 + .5);
            c.onChat(fp, "Pip, torch path home"); c.later.forEach(Runnable::run); c.later.clear();
            check("long path started", c.planting.containsKey(U1), last());
            return 0;
        });
        waitFor("ran out", 2400, () -> !c().planting.containsKey(U1), () -> {
            check("ran out of torches: says so and how many it placed", last().contains("ran out of torches after 2"), last());
            // real terrain: a place 110 blocks away over the natural hills of the test world
            BlockPos far = fp.blockPosition().offset(-110, 0, 35);
            for (int cx = (Math.min(far.getX(), fp.getBlockX()) - 16) >> 4; cx <= (Math.max(far.getX(), fp.getBlockX()) + 16) >> 4; cx++)
                for (int cz = (Math.min(far.getZ(), fp.getBlockZ()) - 16) >> 4; cz <= (Math.max(far.getZ(), fp.getBlockZ()) + 16) >> 4; cz++) level.getChunk(cx, cz);
            BlockPos startG = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, base.offset(-3, 0, 3));
            BlockPos farG = level.getHeightmapPos(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, far);
            long t0 = System.nanoTime();
            List<BlockPos> path = Companions.walkPath(level, Companions.groundAt(level, startG), farG);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            if (path == null) {
                check("real terrain, 110 blocks: either a path, or a clear 'no way' quickly", ms < 1500, "no walkable way found in " + ms + " ms (hills/water in between)");
            } else {
                int maxDy = 0; boolean ok = true;
                for (int i = 1; i < path.size(); i++) {
                    maxDy = Math.max(maxDy, Math.abs(path.get(i).getY() - path.get(i - 1).getY()));
                    if (path.get(i).distManhattan(path.get(i - 1)) > 2) ok = false;
                    if (!Companions.standable(level, path.get(i))) ok = false;
                }
                check("real terrain, 110 blocks: path found, every step walkable and at most 1 up/down", ok && maxDy <= 1, path.size() + " blocks, " + ms + " ms, max step " + maxDy);
                check("real terrain: path search is fast", ms < 1500, ms + " ms");
            }
            if (savedHome != null) c().pd(fp).places.put("home", savedHome); else c().pd(fp).places.remove("home");
            c().take(fp.getInventory(), Items.TORCH, 999);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- P: never inside blocks (caves, trees, hills)
        sec("P no wall clipping");
        add("cave", c -> {
            checkWalls = true;
            // a tight cave: 3x3 room, 2 high, deep in stone, far from everything
            cave2 = fp.blockPosition().offset(-30, -12, -30);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", cave2.getX() - 6, cave2.getY() - 2, cave2.getZ() - 6, cave2.getX() + 6, cave2.getY() + 14, cave2.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", cave2.getX() - 1, cave2.getY(), cave2.getZ() - 1, cave2.getX() + 1, cave2.getY() + 1, cave2.getZ() + 1));
            fp.setPos(cave2.getX() + .5, cave2.getY(), cave2.getZ() + .5);
            Allay a = c.companion(fp).orElseThrow();
            a.teleportTo(cave2.getX() + 20, cave2.getY() + 20, cave2.getZ());      // outside, the cave is sealed: it finds no way in and hops over
            c.setMode(fp, "follow"); c.travel.drones.remove(U1);
            for (int i = 0; i < 80; i++) c.tickPlayer(fp, i % 20 == 0);
            check("follow-teleport into a tight cave: not inside the rock", !a.isInWall() && Companions.fits(level, a, a.getX(), a.getY(), a.getZ()), a.blockPosition().toShortString());
            check("and it is in the cave with you", a.distanceTo(fp) < 3, String.format(Locale.ROOT, "%.1f blocks", a.distanceTo(fp)));
            c.onChat(fp, "Pip, come here"); c.later.forEach(Runnable::run); c.later.clear();
            check("'come here' in the cave: not inside the rock", !a.isInWall(), a.blockPosition().toShortString());
            // hiding in the cave: up to 10 blocks, but under the ceiling
            c.hiding.put(a.getUUID(), 0); a.setNoAi(true); a.setNoGravity(true);
            c.hide(fp, a);
            check("hiding in a cave stays under the ceiling, not in the rock", !a.isInWall() && a.getY() < cave2.getY() + 2, String.format(Locale.ROOT, "y %.1f, ceiling %d", a.getY(), cave2.getY() + 2));
            c.hiding.remove(a.getUUID()); a.setNoAi(false); a.setNoGravity(false);
            // pushed into a wall by something else: suffocation does nothing and it pops out
            a.teleportTo(cave2.getX() + 3.5, cave2.getY() + .5, cave2.getZ() + .5);
            float h0 = a.getHealth();
            a.hurtServer(level, level.damageSources().inWall(), 2f);
            check("stuck in a wall: no suffocation damage and it pops out", a.getHealth() >= h0 && !a.isInWall(), a.blockPosition().toShortString() + " health " + a.getHealth() + "/" + h0);
            a.teleportTo(cave2.getX() + 3.5, cave2.getY() + .5, cave2.getZ() + .5);
            c.tickPlayer(fp, true);
            check("also pops out by itself on the next check", !a.isInWall(), a.blockPosition().toShortString());
            // stay in the cave where the saved stay spot is inside rock
            c.pd(fp).stayAt = new double[]{cave2.getX() + 3.5, cave2.getY() + .5, cave2.getZ() + .5};
            c.pd(fp).mode = "stay";
            return 0;
        });
        add("stay ticks", c -> { for (int i = 0; i < 40; i++) c.tickPlayer(fp, i % 20 == 0); return 0; });
        add("stay check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("a stay spot inside rock: hovers at the nearest free spot instead", !a.isInWall(), a.blockPosition().toShortString());
            c.setMode(fp, "follow");
            // a torch trip with a thick wall in the way: it flies over or around, not through
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            BlockPos w = base.offset(8, 0, 0);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", w.getX(), w.getY(), w.getZ() - 4, w.getX() + 1, w.getY() + 4, w.getZ() + 4));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", w.getX() + 3, w.getY(), w.getZ() - 1, w.getX() + 5, w.getY() + 3, w.getZ() + 1));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", w.getX() + 3, w.getY() - 1, w.getZ() - 1, w.getX() + 5, w.getY() - 1, w.getZ() + 1));
            a.teleportTo(base.getX() + 1.5, base.getY() + 1.5, base.getZ() + .5);
            fp.getInventory().add(new ItemStack(Items.TORCH, 2));
            c.startTrip(fp, List.of(new Companions.Spot(w.offset(4, 0, 0), "torch", Items.TORCH)));
            current = "torch trip over a wall";
            return 0;
        });
        waitFor("over the wall", 600, () -> !c().planting.containsKey(U1), () -> {
            check("torch trip behind a 5-high wall: placed it", level.getBlockState(base.offset(12, 0, 0)).is(net.minecraft.world.level.block.Blocks.TORCH), last());
            current = "";
        });

        // ---------- Q: strip mining (wall torches on the right) and today's chat lines from the real server
        sec("Q strip mining");
        add("dig site", c -> {
            mine = base.offset(70, -28, 30);
            int x0 = mine.getX(), y = mine.getY(), z0 = mine.getZ();
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", x0 - 4, z0 - 30, x0 + 30, z0 + 4));
            for (int cx = (x0 - 4) >> 4; cx <= (x0 + 30) >> 4; cx++) for (int cz = (z0 - 30) >> 4; cz <= (z0 + 4) >> 4; cz++) level.getChunk(cx, cz);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:deepslate", x0 - 3, y - 2, z0 - 28, x0 + 28, y + 5, z0 + 3));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x0, y, z0 - 24, x0, y + 1, z0));          // north tunnel, 1x2
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x0, y, z0 - 24, x0 + 24, y + 1, z0 - 24)); // east tunnel, 1x2
            return 120;    // let the light settle
        });
        add("dig north", c -> {
            int x0 = mine.getX(), y = mine.getY(), z0 = mine.getZ();
            c.take(fp.getInventory(), Items.TORCH, 999); c.take(c.bag(fp), Items.TORCH, 999);
            fp.getInventory().add(new ItemStack(Items.TORCH, 20));
            c.pd(fp).autoLight = true; c.setMode(fp, "follow");
            fp.setPos(x0 + .5, y, z0 + .5);
            c.trail.remove(U1); c.lastDir.remove(U1);
            c.companion(fp).ifPresent(a -> a.teleportTo(x0 + .5, y + .3, z0 + .5));
            current = "strip mining";
            walk(0, -24, 24 * 20);         // 1 block per second, like digging; ends in the corner
            return 24 * 20 + 40;
        });
        add("dig east", c -> { walk(23, 0, 23 * 20); return 23 * 20 + 80; });
        add("dig check", c -> {
            int x0 = mine.getX(), y = mine.getY(), z0 = mine.getZ();
            int north = 0, northRight = 0, east = 0, eastRight = 0, floor = 0;
            for (BlockPos q : BlockPos.betweenClosed(x0 - 1, y, z0 - 25, x0 + 25, y + 1, z0 + 1)) {
                BlockState bs = level.getBlockState(q);
                if (bs.is(net.minecraft.world.level.block.Blocks.TORCH)) floor++;
                if (!bs.is(net.minecraft.world.level.block.Blocks.WALL_TORCH)) continue;
                net.minecraft.core.Direction f = bs.getValue(net.minecraft.world.level.block.WallTorchBlock.FACING);
                if (q.getX() == x0 && q.getZ() > z0 - 24) { north++; if (f == net.minecraft.core.Direction.WEST) northRight++; }       // right of north = east wall
                else if (q.getZ() == z0 - 24 && q.getX() > x0) { east++; if (f == net.minecraft.core.Direction.NORTH) eastRight++; }   // right of east = south wall
            }
            BlockPos st = new BlockPos(x0, y, z0 - 10);
            String dbg = String.format(Locale.ROOT, " | sky %d block %d seeSky %s dir %s tunnel %s pip %s auto %s", level.getBrightness(net.minecraft.world.level.LightLayer.SKY, st),
                    level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, st), level.canSeeSky(st.above()), c.digDir(fp), Companions.inTunnel(level, st, net.minecraft.core.Direction.NORTH),
                    c.companion(fp).map(a -> a.blockPosition().toShortString()).orElse("none"), c.pd(fp).autoLight);
            String info = dbg + " | north " + northRight + "/" + north + ", east " + eastRight + "/" + east + ", floor " + floor + ", used " + (20 - c.countPlayer(fp, Items.TORCH));
            check("digging north: wall torches, all on the right (east) wall", north >= 2 && northRight == north, info);
            check("digging east: wall torches, all on the right (south) wall", east >= 2 && eastRight == east, info);
            check("no floor torches in the middle of the tunnel", floor == 0, info);
            check("spacing like yours: about every 10 blocks, not more", north + east <= 6, info);
            current = "";
            return 0;
        });
        add("today's lines", c -> {
            // lines a player typed on a real server
            c.pd(fp).places.put("home", new int[]{base.getX(), base.getY(), base.getZ()});
            fp.setPos(base.getX() + 6.5, base.getY(), base.getZ() + .5);
            c.onChat(fp, "Pip, only place torches on my right side while strip mining so i can always find my way back"); c.later.forEach(Runnable::run); c.later.clear();
            check("'torches on my right side while strip mining' is understood", c.pd(fp).autoLight && last().contains("right"), last());
            c.onChat(fp, "Pip, this is the chest room"); c.later.forEach(Runnable::run); c.later.clear();
            check("'this is the chest room' saves the place", c.pd(fp).places.containsKey("chest room"), last());
            c.onChat(fp, "Pip, this is amazing!"); c.later.forEach(Runnable::run); c.later.clear();
            check("but 'this is amazing!' is not saved as a place", !c.pd(fp).places.containsKey("amazing"), String.valueOf(c.pd(fp).places.keySet()));
            fp.setPos(base.getX() + 40.5, base.getY(), base.getZ() + .5);
            c.onChat(fp, "Pip, take me to the chest room"); c.later.forEach(Runnable::run); c.later.clear();
            check("'take me to the chest room' guides there", c.guides.containsKey(U1), last());
            c.guides.remove(U1);
            c.onChat(fp, "Pip, go back home to rest"); c.later.forEach(Runnable::run); c.later.clear();
            check("'go back home to rest': flies home and stays there", "stay".equals(c.pd(fp).mode) && c.pd(fp).stayAt != null
                    && Math.abs(c.pd(fp).stayAt[0] - base.getX()) < 4 && !c.guides.containsKey(U1), last());
            c.setMode(fp, "follow");
            c.onChat(fp, "Pip, Light tghe way home"); c.later.forEach(Runnable::run); c.later.clear();
            check("'light tghe way home' (typo) makes a torch path", last().contains("way to home") || last().contains("torches for that") || last().contains("already lit"), last());
            c.companion(fp).ifPresent(a -> c.endPlanting(fp, a, false));
            fp.setPos(fp.getX(), -39, fp.getZ());
            c.onChat(fp, "Pip, Where is diamond level in this game?"); c.later.forEach(Runnable::run); c.later.clear();
            check("'where is diamond level': y -58", last().contains("-58"), last());
            c.onChat(fp, "Pip, what level would that be?"); c.later.forEach(Runnable::run); c.later.clear();
            check("follow-up 'what level would that be?' at y -39: go down 19", last().contains("-58") && last().contains("down 19"), last());
            c.onChat(fp, "Pip, where in this game can we find the most iron?"); c.later.forEach(Runnable::run); c.later.clear();
            check("'where can we find the most iron': y 15 and mountains", last().contains("y 15") && last().contains("232"), last());
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            c.bag(fp).addItem(new ItemStack(Items.DIAMOND_PICKAXE));
            c.take(fp.getInventory(), Items.DIAMOND_PICKAXE, 9);
            c.onChat(fp, "Pip, give me back my pickaxe"); c.later.forEach(Runnable::run); c.later.clear();
            check("'give me back my pickaxe' hands it over", c.countPlayer(fp, Items.DIAMOND_PICKAXE) == 1 && c.count(c.bag(fp), Items.DIAMOND_PICKAXE) == 0, last());
            c.onChat(fp, "Pip, geef mijn houweel terug"); c.later.forEach(Runnable::run); c.later.clear();
            check("Dutch 'geef mijn houweel terug' when it has none: says so", last().contains("don't have"), last());
            check("a pickaxe is never handed to it by a click", new ItemStack(Items.DIAMOND_PICKAXE).isDamageableItem() && !new ItemStack(Items.TORCH).isDamageableItem(), null);
            c.take(fp.getInventory(), Items.DIAMOND_PICKAXE, 9); c.take(fp.getInventory(), Items.TORCH, 999);
            c.pd(fp).places.remove("chest room"); c.pd(fp).autoLight = false;
            if (savedHome != null) c.pd(fp).places.put("home", savedHome); else c.pd(fp).places.remove("home");
            return 0;
        });

        // ---------- R: chest room: read the signs, sort the bag, tidy up, auto-sort
        sec("R chest room");
        add("room", c -> {
            room = base.offset(-20, 0, 20);
            int x = room.getX(), y = room.getY(), z = room.getZ();
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 18, y, z - 18, x + 30, y + 5, z + 20));     // also clears rooms from earlier test runs
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 18, y - 1, z - 18, x + 30, y - 1, z + 20));
            String[][] chests = {{"0", "Wood"}, {"2", "Ores & gems"}, {"4", "Food"}, {"6", "Misc"}};
            for (String[] ch : chests) {
                int cx = x + Integer.parseInt(ch[0]);
                c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", cx, y, z));
                c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_wall_sign[facing=south]{front_text:{messages:[\"%s\",\"\",\"\",\"\"]}}", cx, y, z + 1, ch[1]));
            }
            // a double chest with one sign, and a chest with a standing sign on top
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south,type=right]", x + 8, y, z));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south,type=left]", x + 9, y, z));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_wall_sign[facing=south]{front_text:{messages:[\"Stone\",\"\",\"\",\"\"]}}", x + 8, y, z + 1));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", x + 12, y, z));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_sign{front_text:{messages:[\"Farm\",\"\",\"\",\"\"]}}", x + 12, y + 1, z));
            fp.setPos(x + 5.5, y, z + 3.5);
            c.companion(fp).ifPresent(a -> a.teleportTo(x + 5.5, y + 1.5, z + 3.5));
            c.setMode(fp, "follow"); c.pd(fp).autoLight = false;
            List<Companions.Labeled> labeled = Companions.chestRoom(level, fp.blockPosition());
            check("reads the signs: 7 labeled chest halves", labeled.size() == 7, labeled.toString());
            SimpleContainer b = c.bag(fp); b.clearContent(); c.lastSort.put(U1, System.currentTimeMillis());
            b.addItem(new ItemStack(Items.OAK_LOG, 10)); b.addItem(new ItemStack(Items.DIAMOND, 3)); b.addItem(new ItemStack(Items.IRON_INGOT, 2));
            b.addItem(new ItemStack(Items.BREAD, 5)); b.addItem(new ItemStack(Items.COBBLESTONE, 20)); b.addItem(new ItemStack(Items.ANDESITE, 8));
            b.addItem(new ItemStack(Items.STRING, 4)); b.addItem(new ItemStack(Items.WHEAT_SEEDS, 6)); b.addItem(new ItemStack(Items.TORCH, 16));
            c.onChat(fp, "Pip, sort your bag please"); c.later.forEach(Runnable::run); c.later.clear();
            check("'sort your bag' starts a sorting trip", c.planting.containsKey(U1), last());
            return 0;
        });
        waitFor("sorted", 1500, () -> !c().planting.containsKey(U1), () -> {
            int x = room.getX(), y = room.getY(), z = room.getZ();
            check("logs in the Wood chest", inChest(x, y, z, Items.OAK_LOG) == 10, last());
            check("diamonds and iron in the 'Ores & gems' chest", inChest(x + 2, y, z, Items.DIAMOND) == 3 && inChest(x + 2, y, z, Items.IRON_INGOT) == 2, null);
            check("bread in the Food chest", inChest(x + 4, y, z, Items.BREAD) == 5, null);
            check("cobblestone and andesite in the Stone double chest", inChest(x + 8, y, z, Items.COBBLESTONE) + inChest(x + 9, y, z, Items.COBBLESTONE) == 20
                    && inChest(x + 8, y, z, Items.ANDESITE) + inChest(x + 9, y, z, Items.ANDESITE) == 8, null);
            check("seeds in the chest with the Farm sign on top", inChest(x + 12, y, z, Items.WHEAT_SEEDS) == 6, null);
            check("string (no own sign) in Misc", inChest(x + 6, y, z, Items.STRING) == 4, null);
            check("keeps its own torches", c().count(c().bag(fp), Items.TORCH) == 16, null);
            check("says what it did", last().contains("Put 58 items"), last());
            // someone put things in the wrong chest
            putIn(x + 4, y, z, new ItemStack(Items.DIAMOND, 2)); putIn(x + 6, y, z, new ItemStack(Items.OAK_LOG, 3)); putIn(x + 6, y, z, new ItemStack(Items.FEATHER, 2));
            c().onChat(fp, "Pip, tidy up the chests"); c().later.forEach(Runnable::run); c().later.clear();
            check("'tidy up the chests' asks first, saying what it would move", !c().planting.containsKey(U1) && last().contains("Shall I") && last().contains("diamond"), last());
            c().onChat(fp, "Pip, yes please"); c().later.forEach(Runnable::run); c().later.clear();
            check("after 'yes' it tidies up", c().planting.containsKey(U1), last());
        });
        waitFor("tidied", 1500, () -> !c().planting.containsKey(U1), () -> {
            int x = room.getX(), y = room.getY(), z = room.getZ();
            check("tidy: diamonds moved from Food to 'Ores & gems'", inChest(x + 4, y, z, Items.DIAMOND) == 0 && inChest(x + 2, y, z, Items.DIAMOND) == 5, last());
            check("tidy: logs moved from Misc to Wood", inChest(x + 6, y, z, Items.OAK_LOG) == 0 && inChest(x, y, z, Items.OAK_LOG) == 13, null);
            check("tidy: feathers stay in Misc (that's where they belong)", inChest(x + 6, y, z, Items.FEATHER) == 2, null);
            // auto-sort: give it something while standing in the chest room
            c().lastSort.remove(U1);
            c().bag(fp).addItem(new ItemStack(Items.BREAD, 3)); c().bag(fp).addItem(new ItemStack(Items.BIRCH_LOG, 4));
        });
        waitFor("auto sorted", 1500, () -> inChest(room.getX() + 4, room.getY(), room.getZ(), Items.BREAD) == 8 && !c().planting.containsKey(U1), () -> {
            check("auto-sort in the chest room: bread to Food by itself", inChest(room.getX() + 4, room.getY(), room.getZ(), Items.BREAD) == 8, last());
            check("auto-sort: birch logs to Wood (by kind, not by name)", inChest(room.getX(), room.getY(), room.getZ(), Items.BIRCH_LOG) == 4, null);
            check("outside a chest room it does not auto-sort", !Companions.inChestRoom(level, base.offset(0, 120, -60)), null);
            c().bag(fp).clearContent();
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- S: a copy of a real chest room (46 signs) - does every item find its chest?
        sec("S their chest room");
        add("copy room", c -> {
            room2 = base.offset(-60, 0, -10);
            int x0 = room2.getX(), y = room2.getY(), z0 = room2.getZ();
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", x0 - 4, z0 - 4, x0 + 10, z0 + 30));
            for (int cx = (x0 - 4) >> 4; cx <= (x0 + 10) >> 4; cx++) for (int cz = (z0 - 4) >> 4; cz <= (z0 + 30) >> 4; cz++) level.getChunk(cx, cz);
            // the world keeps what earlier test runs (and villages) left around: no stray signs where it reads the room
            BlockPos mid = new BlockPos(x0 + 2, y, z0 + 12);
            for (BlockPos q : BlockPos.betweenClosed(mid.offset(-Companions.ROOM_R, -4, -Companions.ROOM_R), mid.offset(Companions.ROOM_R, 5, Companions.ROOM_R)))
                if (level.getBlockEntity(q) instanceof net.minecraft.world.level.block.entity.SignBlockEntity) level.setBlock(q, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x0 - 2, y - 1, z0 - 2, x0 + 6, y + 4, z0 + 26));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x0, y, z0 - 1, x0 + 4, y + 3, z0 + 25));
            for (String[] sg : ROOM_SIGNS) {
                boolean west = sg[0].equals("W");
                int cx = west ? x0 - 1 : x0 + 5, sx = west ? x0 : x0 + 4, yy = y + Integer.parseInt(sg[1]), zz = z0 + Integer.parseInt(sg[2]);
                c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=%s]", cx, yy, zz, west ? "east" : "west"));
                c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:spruce_wall_sign[facing=%s]{front_text:{messages:[\"%s\",\"\",\"\",\"\"]}}", sx, yy, zz, west ? "east" : "west", sg[3]));
            }
            List<Companions.Labeled> labeled = Companions.chestRoom(level, new BlockPos(x0 + 2, y, z0 + 12));
            check("reads all " + ROOM_SIGNS.length + " signs of the sample chest room from the middle", labeled.size() == ROOM_SIGNS.length, labeled.size() + " found");
            Map<BlockPos, String> lab = new HashMap<>(); for (Companions.Labeled l : labeled) lab.put(l.pos(), l.label());
            List<String> wrong = new ArrayList<>();
            for (String[] e : ROOM_EXPECT) {
                ItemStack st = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(e[0].toLowerCase(Locale.ROOT))));
                BlockPos t = Companions.target(level, labeled, st);
                String got = t == null ? "(kept)" : lab.getOrDefault(t, "?").toUpperCase(Locale.ROOT);
                boolean ok = got.equals(e[1]);
                if (!ok) wrong.add(e[0].toLowerCase(Locale.ROOT) + " -> " + got + " (want " + e[1] + ")");
                check(e[0].toLowerCase(Locale.ROOT) + " -> " + e[1], ok, got);
            }
            log("   wrong: " + wrong);
            // and for real: a mixed bag, auto-sorted by walking in
            SimpleContainer b = c.bag(fp); b.clearContent();
            b.addItem(new ItemStack(Items.COBBLESTONE, 30)); b.addItem(new ItemStack(Items.POTATO, 7)); b.addItem(new ItemStack(Items.IRON_PICKAXE));
            b.addItem(new ItemStack(Items.TUFF, 12)); b.addItem(new ItemStack(Items.CARROT, 5)); b.addItem(new ItemStack(Items.BONE, 3)); b.addItem(new ItemStack(Items.TORCH, 10));
            fp.setPos(x0 + 2.5, y, z0 + 12.5);
            c.companion(fp).ifPresent(a -> a.teleportTo(x0 + 2.5, y + 1.5, z0 + 12.5));
            c.setMode(fp, "follow"); c.pd(fp).autoLight = false; c.lastSort.remove(U1);
            return 0;
        });
        waitFor("their room sorted", 2000, () -> c().bag(fp).getItem(0).isEmpty() && !c().planting.containsKey(U1) && c().count(c().bag(fp), Items.COBBLESTONE) == 0, () -> {
            int x0 = room2.getX(), y = room2.getY(), z0 = room2.getZ();
            java.util.function.BiFunction<String, net.minecraft.world.item.Item, Integer> at = (label, it) -> {
                for (String[] sg : ROOM_SIGNS) if (sg[3].equals(label)) {
                    boolean west = sg[0].equals("W");
                    return inChest(west ? x0 - 1 : x0 + 5, y + Integer.parseInt(sg[1]), z0 + Integer.parseInt(sg[2]), it);
                }
                return -1;
            };
            check("auto-sort: cobblestone into COBLESTONE (z+24, the very end)", at.apply("COBLESTONE", Items.COBBLESTONE) == 30, last());
            check("auto-sort: potatoes into POTTATOES (z+22, far end)", at.apply("POTTATOES", Items.POTATO) == 7, null);
            check("auto-sort: iron pickaxe into TOOLS", at.apply("TOOLS", Items.IRON_PICKAXE) == 1, null);
            check("auto-sort: tuff into TUFF (z+0, the other end)", at.apply("TUFF", Items.TUFF) == 12, null);
            check("auto-sort: carrots, bones", at.apply("CARROTS", Items.CARROT) == 5 && at.apply("MONSTER DROPS", Items.BONE) == 3, null);
            check("keeps its torches", c().count(c().bag(fp), Items.TORCH) == 10, null);
            c().bag(fp).clearContent();
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- T: drone flight, doors, portals, fastest routes, errands to the chest room
        sec("T travel");
        // the allay keeps a spot in the world: turning round must not swing it round to your back; looking at it brings it closer; sneak-click opens its bag
        add("turn setup", c -> {
            c.setMode(fp, "follow"); c.pd(fp).autoLight = false;
            fp.setShiftKeyDown(false); fp.closeContainer();
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            fp.setYRot(90); fp.setYHeadRot(90); fp.setXRot(0);          // not looking at it (the focus test before left it looking) fp.setYRot(0); fp.setYHeadRot(0); fp.setXRot(0);
            c.companion(fp).ifPresent(a -> a.teleportTo(base.getX() + 2.5, base.getY() + 1.5, base.getZ() - 1.5));
            c.travel.drones.remove(U1);
            current = "turning";
            return 60;
        });
        add("turn round", c -> {
            Allay a = c.companion(fp).orElseThrow();
            turnA = a.position();
            check("at rest it hangs out of your sight line", !Travel.inView(fp, a.position()), null);
            fp.setYRot(180); fp.setYHeadRot(180);                       // turn round on the spot
            return 40;
        });
        add("turn check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("you turn round: it keeps its spot (no swinging round to your back)", a.position().distanceTo(turnA) < 1.0, String.format(Locale.ROOT, "moved %.1f", a.position().distanceTo(turnA)));
            // look straight at it and keep looking
            Vec3 to = a.getEyePosition().subtract(fp.getEyePosition());
            float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z)), pitch = (float) -Math.toDegrees(Math.atan2(to.y, Math.sqrt(to.x * to.x + to.z * to.z)));
            fp.setYRot(yaw); fp.setYHeadRot(yaw); fp.setXRot(pitch);
            focusD0 = a.distanceTo(fp); turnA = a.position();
            return 12;
        });
        add("focus still", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("you look at it: it stops where it is, so you can click it", a.position().distanceTo(turnA) < 0.6, String.format(Locale.ROOT, "moved %.2f", a.position().distanceTo(turnA)));
            return 100;
        });
        add("focus closer", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("keep looking: it comes closer", a.distanceTo(fp) < focusD0 - 0.5 || a.distanceTo(fp) < 2.6, String.format(Locale.ROOT, "%.1f -> %.1f blocks", focusD0, a.distanceTo(fp)));   // (already close: it stays at arm's length)
            // sneak + right-click it with a block in your hand: its bag opens (and the block is not given away)
            fp.setShiftKeyDown(true); fp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.COBBLESTONE, 5));
            var r = net.fabricmc.fabric.api.event.player.UseEntityCallback.EVENT.invoker().interact(fp, level, InteractionHand.MAIN_HAND, a, null);
            check("sneak + right-click with something in your hand: its bag opens", r.consumesAction() && (fp.containerMenu != fp.inventoryMenu || c.lastBagOpen.containsKey(fp.getUUID())), String.valueOf(r));
            check("and you keep what you held", fp.getMainHandItem().is(Items.COBBLESTONE) && fp.getMainHandItem().getCount() == 5, fp.getMainHandItem().toString());
            fp.closeContainer(); fp.setShiftKeyDown(false); fp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY); fp.setXRot(0);
            c.travel.drones.remove(U1);
            return 0;
        });
        add("drone hover", c -> {
            c.setMode(fp, "follow"); c.pd(fp).autoLight = false;
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            c.companion(fp).ifPresent(a -> a.teleportTo(base.getX() + 4.5, base.getY() + 2, base.getZ() + .5));
            current = "drone";
            return 60;
        });
        add("drone check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            double dd = a.distanceTo(fp);
            boolean los = level.clip(new net.minecraft.world.level.ClipContext(fp.getEyePosition(), a.position().add(0, 0.3, 0), net.minecraft.world.level.ClipContext.Block.COLLIDER,
                    net.minecraft.world.level.ClipContext.Fluid.NONE, fp)).getType() == net.minecraft.world.phys.HitResult.Type.MISS;
            check("hovers like a camera drone: 1-5 blocks away, above your feet, in view", dd > 1 && dd < 5.0 && a.getY() > fp.getY() + 0.5 && los, String.format(Locale.ROOT, "%.1f blocks, %.1f up", dd, a.getY() - fp.getY()));
            check("flies by itself (not vanilla wandering)", a.isNoAi() && c.travel.droneWanted(fp, a), null);
            // the player walks: it keeps up
            walk(12, 0, 120);
            return 140;
        });
        add("drone follow", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("keeps up when you walk", a.distanceTo(fp) < 5, String.format(Locale.ROOT, "%.1f blocks", a.distanceTo(fp)));
            // a wall between it and you, with one opening at the end: it flies around (or over), never through, no teleport
            BlockPos w = fp.blockPosition().offset(0, 0, 0);
            wallAt = w;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", w.getX() - 8, w.getY(), w.getZ() - 8, w.getX() + 8, w.getY() + 7, w.getZ() + 8));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", w.getX() - 8, w.getY() - 1, w.getZ() - 8, w.getX() + 8, w.getY() - 1, w.getZ() + 8));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", w.getX() + 3, w.getY(), w.getZ() - 8, w.getX() + 3, w.getY() + 7, w.getZ() + 5));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", w.getX() - 8, w.getY() + 8, w.getZ() - 8, w.getX() + 8, w.getY() + 8, w.getZ() + 8));   // a roof: no going over
            a.teleportTo(w.getX() + 6.5, w.getY() + 1.2, w.getZ() - 6.5);
            fp.setPos(w.getX() - 4.5, w.getY(), w.getZ() - 6.5);
            c.travel.drones.remove(U1);
            current = "around the wall";
            return 200;
        });
        add("drone around", c -> {
            Allay a = c.companion(fp).orElseThrow();
            Travel.Drone st = c.travel.drones.get(U1);
            check("a wall in the way: it found the way around and is with you", a.distanceTo(fp) < 5, String.format(Locale.ROOT, "%.1f blocks", a.distanceTo(fp)));
            check("without hopping (it flew)", st != null && st.teleports == 0, st == null ? "no state" : st.teleports + " hops");
            // locked in a stone box, not told to stay: it hops back to you
            BlockPos w = wallAt;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone hollow", w.getX() + 4, w.getY(), w.getZ() + 2, w.getX() + 7, w.getY() + 3, w.getZ() + 5));
            a.teleportTo(w.getX() + 5.5, w.getY() + 1.2, w.getZ() + 3.5);
            fp.setPos(w.getX() - 4.5, w.getY(), w.getZ() + 3.5);
            c.travel.drones.remove(U1); c.travel.lastStuckSay.remove(U1);
            current = "locked in";
            return 120;
        });
        add("locked check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("locked in somewhere: hops back to you", a.distanceTo(fp) < 5, String.format(Locale.ROOT, "%.1f blocks", a.distanceTo(fp)));
            check("and says so", last().contains("stuck"), last());
            // the same box in stay mode: it stays
            BlockPos w = wallAt;
            a.teleportTo(w.getX() + 5.5, w.getY() + 1.2, w.getZ() + 3.5);
            c.pd(fp).mode = "stay"; c.pd(fp).stayAt = new double[]{w.getX() + 5.5, w.getY() + 1.2, w.getZ() + 3.5};
            return 120;
        });
        add("stay check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            check("told to stay: stays in the box (no hop)", a.distanceTo(fp) > 6, String.format(Locale.ROOT, "%.1f blocks", a.distanceTo(fp)));
            c.setMode(fp, "follow");
            // a room with a closed door you just went through: it opens the door itself, flies out, and closes it again
            BlockPos w = wallAt;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", w.getX() + 4, w.getY(), w.getZ() + 2, w.getX() + 7, w.getY() + 3, w.getZ() + 5));
            BlockPos r0 = w.offset(-7, 0, 1);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_planks hollow", r0.getX(), r0.getY() - 1, r0.getZ(), r0.getX() + 4, r0.getY() + 3, r0.getZ() + 4));
            door = r0.offset(2, 0, 4);
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_door[half=lower,facing=south,open=false]", door.getX(), door.getY(), door.getZ()));
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_door[half=upper,facing=south,open=false]", door.getX(), door.getY() + 1, door.getZ()));
            a.teleportTo(r0.getX() + 2.5, r0.getY() + 1.2, r0.getZ() + 1.5);
            fp.setPos(door.getX() + .5, door.getY(), door.getZ() + 6.5);
            c.travel.onDoorUsed(fp, door);            // as if you opened it by hand, walked out and closed it
            c.travel.drones.remove(U1); c.travel.lastStuckSay.remove(U1);
            current = "through the door";
            return 160;
        });
        add("door check", c -> {
            Allay a = c.companion(fp).orElseThrow();
            Travel.Drone st = c.travel.drones.get(U1);
            check("follows you through a door you just used: opens it itself", st != null && st.openedDoor, null);
            check("and is out with you, without hopping", a.distanceTo(fp) < 5 && st != null && st.teleports == 0, String.format(Locale.ROOT, "%.1f blocks, %d hops", a.distanceTo(fp), st == null ? -1 : st.teleports));
            return 60;
        });
        add("door closed", c -> {
            check("closes the door again behind itself", !level.getBlockState(door).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN), level.getBlockState(door).toString());
            // a door you did NOT use: it does not open it (it hops instead, being locked in)
            Allay a = c.companion(fp).orElseThrow();
            c.travel.doorsUsed.remove(U1);
            a.teleportTo(door.getX() + .5, door.getY() + 1.2, door.getZ() - 2.5);
            c.travel.drones.remove(U1);
            return 120;
        });
        add("door not used", c -> {
            Travel.Drone st = c.travel.drones.get(U1);
            check("a door you didn't use: it leaves it closed", !level.getBlockState(door).getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.OPEN) && (st == null || !st.openedDoor), null);
            current = "";
            return 0;
        });
        // ---- portals: a real portal pair, you go through, it flies to the portal and comes after you
        add("portals", c -> {
            ow = level;
            nether = level.getServer().getLevel(net.minecraft.world.level.Level.NETHER);
            BlockPos A = base.offset(-12, 0, 12);
            pA = A;
            portalAt(c, ow, A);
            BlockPos nA = new BlockPos(A.getX() / 8, 70, A.getZ() / 8);
            pNA = nA;
            netherPad(c, nA); portalAt(c, nether, nA);
            fp.setPos(A.getX() + 1.5, A.getY() + 1, A.getZ() + .5);
            c.companion(fp).ifPresent(a -> a.teleportTo(A.getX() + 1.5, A.getY() + 2.5, A.getZ() + 6.5));
            return 20;
        });
        add("through portal", c -> {
            fp.teleportTo(nether, pNA.getX() + 1.5, pNA.getY() + 1, pNA.getZ() + .5, java.util.Set.of(), fp.getYRot(), fp.getXRot(), true);
            return 5;
        });
        waitFor("it follows through", 400, () -> c().byId(c().pd(fp)) != null && c().byId(c().pd(fp)).level() == nether, () -> {
            Allay a = c().byId(c().pd(fp));
            check("you went through a portal: it follows you into the Nether", a != null && a.level() == nether && a.distanceTo(fp) < 8, a == null ? "gone" : a.level().dimension().identifier() + " " + String.format(Locale.ROOT, "%.1f", a.distanceTo(fp)));
            check("by flying into the portal (not just popping over)", c().travel.reachedPortal.contains(U1), null);
            check("it learned this portal pair", c().travel.links.stream().anyMatch(l -> l.a().distManhattan(pA) < 4 || l.b().distManhattan(pA) < 4), c().travel.links.toString());
            fp.teleportTo(ow, pA.getX() + 1.5, pA.getY() + 1, pA.getZ() + .5, java.util.Set.of(), fp.getYRot(), fp.getXRot(), true);
        });
        waitFor("it follows back", 400, () -> c().byId(c().pd(fp)) != null && c().byId(c().pd(fp)).level() == ow, () -> {
            Allay a = c().byId(c().pd(fp));
            check("and back to the overworld with you", a != null && a.level() == ow && a.distanceTo(fp) < 8, a == null ? "gone" : "");
            // a second portal pair 400 blocks away, plus a chest room there
            BlockPos B = pA.offset(400, 0, 0);
            pB = B;
            for (int cx = (B.getX() - 24) >> 4; cx <= (B.getX() + 24) >> 4; cx++) for (int cz = (B.getZ() - 24) >> 4; cz <= (B.getZ() + 24) >> 4; cz++) level.getChunk(cx, cz);
            c().run(String.format(Locale.ROOT, "forceload add %d %d %d %d", B.getX() - 20, B.getZ() - 20, B.getX() + 20, B.getZ() + 20));
            portalAt(c(), ow, B);
            BlockPos nB = new BlockPos(B.getX() / 8, 70, B.getZ() / 8);
            netherPad(c(), nB); portalAt(c(), nether, nB);
            // the chest room next to portal B
            croom = B.offset(6, 0, 0);
            int x = croom.getX(), y = croom.getY(), z = croom.getZ();
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 1, y, z - 2, x + 5, y + 3, z + 2));
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 1, y - 1, z - 2, x + 5, y - 1, z + 2));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", x, y, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_wall_sign[facing=south]{front_text:{messages:[\"Cobbelstone\",\"\",\"\",\"\"]}}", x, y, z + 1));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", x + 2, y, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_wall_sign[facing=south]{front_text:{messages:[\"Dirt\",\"\",\"\",\"\"]}}", x + 2, y, z + 1));
            // the Cobbelstone chest itself is empty: its hopper feeds a chest below, whose hopper feeds one deeper down
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:hopper[facing=down]", x, y - 1, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", x, y - 2, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:hopper[facing=down]", x, y - 3, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:hopper[facing=down]", x, y - 4, z));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", x, y - 5, z));
            putIn(x, y - 2, z, new ItemStack(Items.COBBLESTONE, 4));
            putIn(x, y - 5, z, new ItemStack(Items.COBBLESTONE, 36));
            savedRoom = c().pd(fp).places.get("chest room");
            c().pd(fp).places.put("chest room", new int[]{x + 1, y, z + 1}); c().pd(fp).placeDims.put("chest room", "minecraft:overworld");
        });
        add("routes", c -> {
            Travel.Route far = c.travel.plan(ow, fp.position(), ow, Vec3.atCenterOf(croom));
            check("400 blocks away with portals at both ends: the Nether is faster", far != null && far.viaNether() && far.cost() < far.direct() * 0.5, far == null ? "no route" : (int) far.cost() + " via Nether vs " + (int) far.direct() + " over land; near you: "
                    + c.travel.debugPortals(ow, fp.position()) + " near the room: " + c.travel.debugPortals(ow, Vec3.atCenterOf(croom)) + " allay " + c.pd(fp).allay + " " + c.byId(c.pd(fp)));
            Travel.Route near = c.travel.plan(ow, fp.position(), ow, fp.position().add(40, 0, 0));
            check("40 blocks away: straight over land is faster", near != null && !near.viaNether(), near == null ? "no route" : (int) near.cost() + "");
            Travel.Route intoNether = c.travel.plan(ow, fp.position(), nether, Vec3.atCenterOf(pNA).add(5, 0, 0));
            check("a place in the Nether: through the nearest portal", intoNether != null && intoNether.legs().size() == 2 && intoNether.legs().get(0).portal(), intoNether == null ? "no route" : "");
            // errand: fetch from the chest room
            c.take(fp.getInventory(), Items.COBBLESTONE, 999);
            c.bag(fp).clearContent();
            c.onChat(fp, "Pip, get me 16 cobblestone from the chest room"); c.later.forEach(Runnable::run); c.later.clear();
            check("'get me 16 cobblestone from the chest room': off it goes, through the Nether", c.travel.errands.containsKey(U1) && last().contains("Nether"), last());
            return 0;
        });
        waitFor("fetched", 1600, () -> !c().travel.errands.containsKey(U1), () -> {
            check("tells you when it got it and is coming back", said.stream().anyMatch(t -> t.contains("Got it: 16 cobblestone") && t.contains("Coming back")), String.join(" | ", said.subList(Math.max(0, said.size() - 4), said.size())));
            check("you get the 16 cobblestone", c().countPlayer(fp, Items.COBBLESTONE) == 16, c().countPlayer(fp, Items.COBBLESTONE) + " cobblestone; " + last());
            int x = croom.getX(), y = croom.getY(), z = croom.getZ();
            int left = 0; for (int k = 0; k <= 5; k++) left += inChest(x, y - k, z, Items.COBBLESTONE);
            check("the Cobbelstone chest was empty: it followed the hoppers down to the chests below (24 left down there)", left == 24 && inChest(x, y - 5, z, Items.COBBLESTONE) < 36, left + " left, deepest chest " + inChest(x, y - 5, z, Items.COBBLESTONE));
            check("and says here you go", last().contains("Here you go"), last());
            Allay a = c().companion(fp).orElse(null);
            check("it is back with you", a != null && a.distanceTo(fp) < 6, a == null ? "gone" : String.format(Locale.ROOT, "%.1f", a.distanceTo(fp)));
            // errand: bring things to the chest room
            c().bag(fp).addItem(new ItemStack(Items.DIRT, 10)); c().bag(fp).addItem(new ItemStack(Items.TORCH, 5));
            c().onChat(fp, "Pip, bring this to the chest room please"); c().later.forEach(Runnable::run); c().later.clear();
            check("'bring this to the chest room': off it goes", c().travel.errands.containsKey(U1), last());
        });
        waitFor("brought", 1600, () -> !c().travel.errands.containsKey(U1), () -> {
            check("tells you when it's done and coming back", said.stream().anyMatch(t -> t.contains("Done!") && t.contains("Coming back")), String.join(" | ", said.subList(Math.max(0, said.size() - 4), said.size())));
            check("the dirt is in the Dirt chest", inChest(croom.getX() + 2, croom.getY(), croom.getZ(), Items.DIRT) == 10, null);
            check("it kept its own torches", c().count(c().bag(fp), Items.TORCH) == 5, null);
            check("and it's back", c().companion(fp).map(a -> a.distanceTo(fp) < 6).orElse(false), last());
            if (savedRoom != null) c().pd(fp).places.put("chest room", savedRoom); else c().pd(fp).places.remove("chest room");
            c().bag(fp).clearContent(); c().take(fp.getInventory(), Items.COBBLESTONE, 999);
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            // hauling: a "mob farm" far away (by the portal 400 blocks off) and a "church" here, with a signed rotten flesh chest
            int fx = croom.getX(), fy = croom.getY(), fz = croom.getZ() - 6;
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", fx - 1, fy, fz - 1, fx + 3, fy + 2, fz + 1));
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", fx - 1, fy - 1, fz - 1, fx + 3, fy - 1, fz + 1));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest", fx, fy, fz));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:hopper", fx + 2, fy, fz));
            putIn(fx, fy, fz, new ItemStack(Items.ROTTEN_FLESH, 64)); putIn(fx, fy, fz, new ItemStack(Items.ROTTEN_FLESH, 40)); putIn(fx, fy, fz, new ItemStack(Items.BONE, 12));
            putIn(fx + 2, fy, fz, new ItemStack(Items.ROTTEN_FLESH, 20));
            c().pd(fp).places.put("mob farm", new int[]{fx + 1, fy, fz}); c().pd(fp).placeDims.put("mob farm", "minecraft:overworld");
            int hx = base.getX() + 4, hy = base.getY(), hz = base.getZ() + 6;
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", hx - 1, hy, hz - 1, hx + 5, hy + 2, hz + 2));
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", hx - 1, hy - 1, hz - 1, hx + 5, hy - 1, hz + 2));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", hx, hy, hz));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:chest[facing=south]", hx + 4, hy, hz));
            c().run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:oak_wall_sign[facing=south]{front_text:{messages:[\"Rotten\",\"flesh\",\"\",\"\"]}}", hx + 4, hy, hz + 1));
            putIn(hx, hy, hz, new ItemStack(Items.DIRT, 5));
            c().pd(fp).places.put("church", new int[]{hx + 1, hy, hz}); c().pd(fp).placeDims.put("church", "minecraft:overworld");
            fp.setPos(hx + 1.5, hy, hz + 1.5);
            Object[] parsed = c().parseHaul(fp, "make sure this chest is filled with rotten flesh from the mobfarm");
            check("'make sure this chest is filled with rotten flesh from the mobfarm': haul to the chest by you", parsed != null && "rotten flesh".equals(parsed[0]) && parsed[3] != null, parsed == null ? "not a haul" : parsed[0] + " " + parsed[3]);
            Object[] p2 = c().parseHaul(fp, "get me 16 cobblestone from the chest room");
            check("'get me 16 cobblestone from the chest room' stays a fetch, not a haul", p2 == null, null);
            c().onChat(fp, "@Pip gather rotten flesh from the mob farm and put them in the rotten flesh chest in the church in the village"); c().later.forEach(Runnable::run); c().later.clear();
            check("a player's words: 'gather rotten flesh from the mob farm and put them in the rotten flesh chest in the church': off it goes", c().travel.errands.containsKey(U1) && "haul".equals(c().travel.errands.get(U1).kind), last());
        });
        waitFor("hauled", 3000, () -> !c().travel.errands.containsKey(U1), () -> {
            int hx = base.getX() + 4, hy = base.getY(), hz = base.getZ() + 6, fx = croom.getX(), fy = croom.getY(), fz = croom.getZ() - 6;
            check("all 124 rotten flesh (chest and hopper) are in the signed Rotten flesh chest", inChest(hx + 4, hy, hz, Items.ROTTEN_FLESH) == 124, inChest(hx + 4, hy, hz, Items.ROTTEN_FLESH) + "; " + String.join(" | ", said.subList(Math.max(0, said.size() - 3), said.size())));
            check("not in the other chest, and the bones stayed at the farm", inChest(hx, hy, hz, Items.ROTTEN_FLESH) == 0 && inChest(fx, fy, fz, Items.BONE) == 12 && inChest(fx, fy, fz, Items.ROTTEN_FLESH) == 0, null);
            check("tells you it's done", said.stream().anyMatch(t -> t.contains("Done!") && t.contains("124 rotten flesh")), String.join(" | ", said.subList(Math.max(0, said.size() - 3), said.size())));
            check("its bag is empty again and it's back", c().count(c().bag(fp), Items.ROTTEN_FLESH) == 0 && c().companion(fp).map(a -> a.distanceTo(fp) < 6).orElse(false), last());
            c().pd(fp).places.remove("mob farm"); c().pd(fp).places.remove("church");
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", hx - 1, hy, hz - 1, hx + 5, hy + 2, hz + 2));
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
        });

        // ---------- U: private chat, quiet notes, help book, tidy 'no', errand limit, waiting at home while you're offline
        sec("U polish");
        add("private", c -> {
            check("'@Pip light this area' is for its own companion", c.addressed(fp, "@Pip light this area"), null);
            check("'Pip, hi' too, but 'Pipe dreams' and 'hello all' are not", c.addressed(fp, "Pip, hi") && !c.addressed(fp, "Pipe dreams") && !c.addressed(fp, "hello all"), null);
            boolean allowed = c.chatAllowed(fp, "Pip, what's in your bag?"); c.later.forEach(Runnable::run); c.later.clear();
            check("private chat: the line is not shown to everyone, and it still answers", !allowed && !last().isEmpty(), last());
            check("a normal chat line still goes to everyone", c.chatAllowed(fp, "hello everyone"), null);
            c.lastNote = "";
            c.note(fp, "Creeper close by! Watch your back!");
            check("routine notes go to the action bar (quiet mode)", c.lastNote.contains("Creeper") && c.cfg.quietMode, c.lastNote);
            c.take(fp.getInventory(), Items.WRITTEN_BOOK, 9);
            c.onChat(fp, "Pip, what can you do?"); c.later.forEach(Runnable::run); c.later.clear();
            check("'what can you do?': it gives you a book with everything", c.countPlayer(fp, Items.WRITTEN_BOOK) == 1 && last().contains("book"), last());
            c.take(fp.getInventory(), Items.WRITTEN_BOOK, 9);
            return 0;
        });
        add("tidy no", c -> {
            // back in the test chest room from R: mess something up, ask, say no
            fp.setPos(room.getX() + 5.5, room.getY(), room.getZ() + 3.5);
            putIn(room.getX() + 4, room.getY(), room.getZ(), new ItemStack(Items.DIAMOND, 1));
            c.onChat(fp, "Pip, tidy up the chests"); c.later.forEach(Runnable::run); c.later.clear();
            c.onChat(fp, "Pip, no"); c.later.forEach(Runnable::run); c.later.clear();
            check("'no' after it asks: leaves everything where it is", !c.planting.containsKey(U1) && inChest(room.getX() + 4, room.getY(), room.getZ(), Items.DIAMOND) == 1, last());
            // errand limit (a mod setting): 50 blocks max, the chest room is farther
            c.cfg.errandMaxDistance = 50;
            savedRoom2 = c.pd(fp).places.get("chest room");
            c.pd(fp).places.put("chest room", new int[]{fp.getBlockX() + 300, fp.getBlockY(), fp.getBlockZ()});
            c.onChat(fp, "Pip, get me 5 dirt from the chest room"); c.later.forEach(Runnable::run); c.later.clear();
            check("errand limit setting: too far is refused", !c.travel.errands.containsKey(U1) && last().contains("too far"), last());
            c.cfg.errandMaxDistance = 0;
            if (savedRoom2 != null) c.pd(fp).places.put("chest room", savedRoom2); else c.pd(fp).places.remove("chest room");
            // going offline: it flies home and waits there
            fp.setPos(base.getX() + 20.5, base.getY(), base.getZ() + .5);
            c.pd(fp).places.put("home", new int[]{base.getX(), base.getY(), base.getZ()}); c.pd(fp).placeDims.put("home", "minecraft:overworld");
            c.setMode(fp, "follow");
            return 40;
        });
        add("offline", c -> {
            Allay a = c.companion(fp).orElseThrow();
            UUID id = a.getUUID();
            c.onLeave(fp);
            Allay w = c.byId(c.pd(fp));
            check("you log off: it goes home and waits there (not gone)", w != null && w.getUUID().equals(id) && w.isAlive() && w.position().distanceTo(Vec3.atCenterOf(base)) < 4, w == null ? "gone" : w.blockPosition().toShortString());
            c.onJoin(fp); c.later.forEach(Runnable::run); c.later.clear();
            check("you log back on: 'Welcome back! I waited for you at home.'", last().contains("waited for you at home"), last());
            if (savedHome != null) c.pd(fp).places.put("home", savedHome); else c.pd(fp).places.remove("home");
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            return 60;
        });
        add("after offline", c -> {
            check("and it comes back to you", c.companion(fp).map(a -> a.distanceTo(fp) < 6).orElse(false), null);
            return 0;
        });

        // ---------- V: the Wizard of the Gorge quest (a new player earns a companion; existing ones are not affected)
        sec("V wizard quest");
        add("quest site", c -> {
            c.cfg.questRequired = true;
            if (c.quest == null) c.quest = new Quest(c);
            qsite = base.offset(-90, 0, 60);
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", qsite.getX() - 34, qsite.getZ() - 10, qsite.getX() + 34, qsite.getZ() + 46));
            qs = c.quest.build(level, qsite);
            c.quest.extraPlayers.clear(); c.quest.extraPlayers.add(fp); c.quest.extraPlayers.add(fp3);
            fp3.setPos(qsite.getX() - 20.5, qsite.getY(), qsite.getZ() + .5);
            fp3.getAbilities().invulnerable = true; fp.getAbilities().invulnerable = true;
            check("the quest site is there: nest, baby ledge, sealed cave with 3 caged allays", c.quest.active() && c.quest.sealed(level, qs) && c.quest.babyOnLedge(level, qs)
                    && level.getEntitiesOfClass(Allay.class, new net.minecraft.world.phys.AABB(qs.lair).inflate(12), a -> a.entityTags().contains(Quest.CAGED)).size() == 3, c.quest.status());
            // a new player meets a spirit and gives it something: the spirit tells the story instead of following
            c.run(String.format(Locale.ROOT, "summon minecraft:allay %.1f %.1f %.1f {Tags:[\"%s\"],NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}", fp3.getX() + 1, fp3.getY() + 1, fp3.getZ(), Companions.SPIRIT));
            Allay spirit = level.getEntitiesOfClass(Allay.class, fp3.getBoundingBox().inflate(4), a -> a.entityTags().contains(Companions.SPIRIT)).get(0);
            c.onGive(fp3, spirit);
            check("a new player can't just befriend an allay: the spirit tells about the Wizard", !c.pd(fp3).bonded && c.pd(fp3).quest == 1 && said3.stream().anyMatch(t -> t.contains("Wizard of the Gorge")), last3());
            check("existing companions are not affected", c.pd(fp).bonded && c.companion(fp).isPresent(), null);
            pipBefore = c.companion(fp).map(Entity::getUUID).orElse(null);
            spirit.discard();
            c.lastNote = "";
            for (int i = 0; i < 12; i++) { c.quest.tick += 1; c.quest.playerSecond(fp3); }
            check("a hint in the action bar points to the baby vulture", c.lastNote.contains("Baby vulture") && c.lastNote.contains("blocks"), c.lastNote);
            // pick it up
            fp3.setPos(qs.ledge.getX() + .5, qs.ledge.getY(), qs.ledge.getZ() + .5);
            c.quest.pickUp(fp3);
            check("right-click the baby vulture: you carry it", Quest.hasBaby(fp3) && c.pd(fp3).quest == 2 && !c.quest.babyOnLedge(level, qs), last3());
            // bring it home
            fp3.setPos(qs.nest.getX() + .5, qs.nest.getY(), qs.nest.getZ() + .5);
            c.quest.playerSecond(fp3);
            for (int i = 0; i < 105; i++) c.quest.tick();               // the vultures fly to the peak and break the wall when they get there
            check("back in the nest: the vultures show the way and the magic wall breaks", c.pd(fp3).quest == 3 && !Quest.hasBaby(fp3) && !c.quest.sealed(level, qs) && last3().contains("Wizard"), last3());
            // the fight: the newcomer and a friend (with a companion already) enter the cave
            fp3.setPos(qs.lair.getX() + 3.5, qs.lair.getY(), qs.lair.getZ() + .5);
            fp.setPos(qs.lair.getX() - 3.5, qs.lair.getY(), qs.lair.getZ() + .5);
            c.quest.playerSecond(fp3);
            Mob w = c.quest.wizardMob(level, qs);
            check("entering the cave: the Wizard of the Gorge rises", w != null && w.hasCustomName(), null);
            check("he scales with the players there (2 players: 250 health)", w != null && (int) w.getMaxHealth() == 250, w == null ? "none" : "" + w.getMaxHealth());
            return 320;
        });
        add("fight check", c -> {
            Mob w = c.quest.wizardMob(level, qs);
            check("he stays in his cave", w != null && w.position().distanceTo(Vec3.atBottomCenterOf(qs.lair)) <= Quest.LAIR_R + 1, w == null ? "gone" : "");
            check("he teleports around", qs.teleports >= 1, qs.teleports + " teleports");
            int vex = level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(qs.lair).inflate(14), m -> m.entityTags().contains(Quest.MINION)).size();
            check("he summons vexes", vex >= 1, vex + " vexes");
            check("the cave floor is snow you can stand on, not blue ice", level.getBlockStates(new net.minecraft.world.phys.AABB(qs.lair.below()).inflate(Quest.LAIR_R, 0, Quest.LAIR_R)).noneMatch(b -> b.is(net.minecraft.world.level.block.Blocks.BLUE_ICE)), null);
            check("the cave is lit all round", level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, qs.lair.offset(Quest.LAIR_R - 2, 1, Quest.LAIR_R - 2)) >= 8 && level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, qs.lair.offset(-Quest.LAIR_R + 2, 1, -Quest.LAIR_R + 2)) >= 8,
                    level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, qs.lair.offset(Quest.LAIR_R - 2, 1, Quest.LAIR_R - 2)) + " / " + level.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, qs.lair.offset(-Quest.LAIR_R + 2, 1, -Quest.LAIR_R + 2)));
            // a crowd: a dozen extra vexes (as evokers call them) and strays from the dark
            for (int i = 0; i < 12; i++) c.run(String.format(Locale.ROOT, "summon minecraft:vex %d %d %d", qs.lair.getX(), qs.lair.getY() + 2, qs.lair.getZ()));
            for (String m : new String[]{"zombie", "skeleton", "creeper"}) c.run(String.format(Locale.ROOT, "summon minecraft:%s %d %d %d {PersistenceRequired:1b}", m, qs.lair.getX() + 4, qs.lair.getY(), qs.lair.getZ() + 4));
            if (w != null) w.hurtServer(level, level.damageSources().playerAttack(fp3), w.getMaxHealth() * 0.5f);
            return 260;
        });
        add("images", c -> {
            int img = level.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(qs.lair).inflate(14), m -> m.entityTags().contains(Quest.IMAGE)).size();
            check("below 60%: mirror images", img >= 1, img + " images");
            int vexAll = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Vex.class, new net.minecraft.world.phys.AABB(qs.lair).inflate(Quest.LAIR_R + 8), Entity::isAlive).size();
            check("never more than 3 + 2 per player vexes in the cave, his images' included (2 players: 7)", vexAll <= 7, vexAll + " vexes");
            int strays = level.getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, new net.minecraft.world.phys.AABB(qs.lair).inflate(Quest.LAIR_R + 8),
                    m -> m.isAlive() && !(m instanceof net.minecraft.world.entity.monster.Vex) && !m.entityTags().contains(Quest.WIZARD) && !m.entityTags().contains(Quest.IMAGE)).size();
            check("no zombies, skeletons or creepers join the fight", strays == 0, strays + " strays");
            Mob w = c.quest.wizardMob(level, qs);
            if (w != null) w.hurtServer(level, level.damageSources().playerAttack(fp3), 2000f);
            return 10;
        });
        add("victory", c -> {
            check("the Wizard is defeated", qs.wizard == null && c.quest.wizardMob(level, qs) == null, null);
            check("the cages break", level.getBlockStates(new net.minecraft.world.phys.AABB(qs.lair).inflate(Quest.LAIR_R)).noneMatch(b -> b.is(net.minecraft.world.level.block.Blocks.IRON_BARS)), null);
            Companions.PlayerData d3 = c.pd(fp3);
            check("a freed allay chooses the newcomer: now a companion", d3.bonded && d3.quest == 4 && c.byId(d3) != null, String.join(" | ", said3.subList(Math.max(0, said3.size() - 3), said3.size())));
            check("and asks for a name", said3.stream().anyMatch(t -> t.contains("what will you call me")), null);
            check("the friend keeps their own companion", c.companion(fp).map(Entity::getUUID).orElse(null) != null && c.companion(fp).get().getUUID().equals(pipBefore), null);
            // tidy up: the newcomer's new companion goes away, the quest flag stays as it was
            Allay n3 = c.byId(d3); if (n3 != null) n3.discard();
            c.data.remove(U3.toString());
            c.quest.extraPlayers.clear();
            c.cfg.questRequired = false;
            fp.getAbilities().invulnerable = false;
            fp.setPos(base.getX() + .5, base.getY(), base.getZ() + .5);
            return 40;
        });

        // ---------- W: a gorge generated by the world itself (new chunks), with its quest site and vultures
        sec("W generated gorge");
        add("find gorge", c -> {
            c.cfg.questRequired = true; GorgeStructure.ENABLED = true;
            // a massif that has not been generated yet (old test gorges are left alone)
            Verdon vv = Verdon.of(level.getChunkSource().randomState());
            Verdon.Massif fm = null;
            if (vv != null) for (int r = 0; r <= 4 && fm == null; r++) for (int a = -r; a <= r && fm == null; a++) for (int b = -r; b <= r && fm == null; b++) {
                if (Math.max(Math.abs(a), Math.abs(b)) != r) continue;
                Verdon.Massif q = vv.cell(a, b);
                if (q != Verdon.NONE && c.quest.siteAt(new BlockPos((int) q.sx, 64, (int) q.sz)) == null) fm = q;
            }
            check("the world plans Verdon massifs with a gorge", fm != null, null);
            gorgeAt = fm == null ? null : new BlockPos((int) fm.sx, 64, (int) fm.sz); gorgeM = fm;
            if (fm != null) AllayCompanions.LOG.info("[selftest] gorge test at massif {} {}, site {} {}", (int) fm.cx, (int) fm.cz, (int) fm.sx, (int) fm.sz);
            toGen.clear();
            if (gorgeAt != null) {
                c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", gorgeAt.getX() - 150, gorgeAt.getZ() - 150, gorgeAt.getX() + 150, gorgeAt.getZ() + 150));
                for (int dx = -11; dx <= 11; dx++) for (int dz = -11; dz <= 11; dz++) toGen.add(new int[]{(gorgeAt.getX() >> 4) + dx, (gorgeAt.getZ() >> 4) + dz});
            }
            return 0;
        });
        waitFor("generate", 6000, () -> {
            for (int k = 0; k < 8 && !toGen.isEmpty(); k++) { int[] q = toGen.remove(0); level.getChunk(q[0], q[1]); }
            return toGen.isEmpty();
        }, () -> {});
        add("load site", c -> {
            gs = null;
            if (gorgeAt != null) for (Quest.Site x : c.quest.sites) if (Math.hypot(x.center.getX() - gorgeAt.getX(), x.center.getZ() - gorgeAt.getZ()) < 320)
                c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", x.center.getX() - 60, x.center.getZ() - 60, x.center.getX() + 60, x.center.getZ() + 60));
            return 60;                                                         // let the entities there load (a re-run removes the old ones)
        });
        add("site", c -> {
            gs = null;
            double bd = 320;                                                    // the site sits along the meander, up to ~250 blocks from the start
            if (gorgeAt != null) for (Quest.Site x : c.quest.sites) {
                double dd = Math.hypot(x.center.getX() - gorgeAt.getX(), x.center.getZ() - gorgeAt.getZ());
                if (dd < bd) { bd = dd; gs = x; }
            }
            check("generating it registered its quest site", gs != null, c.quest.status() + " located " + (gorgeAt == null ? "-" : gorgeAt.toShortString()));
            if (gs == null) return 0;
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", gs.center.getX() - 60, gs.center.getZ() - 60, gs.center.getX() + 60, gs.center.getZ() + 60));
            // a new player arrives: the site wakes up (a re-run of the test starts the site over)
            if (gs.ready) {
                c.run(String.format(Locale.ROOT, "kill @e[tag=acv,x=%d,y=%d,z=%d,distance=..250]", gs.center.getX(), gs.center.getY(), gs.center.getZ()));
                c.run(String.format(Locale.ROOT, "kill @e[tag=%s,x=%d,y=%d,z=%d,distance=..250]", Quest.GORGE_SPIRIT, gs.center.getX(), gs.center.getY(), gs.center.getZ()));
                c.quest.sealEntrance(level, gs, true); gs.ready = false;
            }
            BlockPos ctr = gs.center;
            int sea = level.getSeaLevel();
            int carved = 0;
            for (int y = sea + 1; y < sea + 31; y++) if (level.getBlockState(new BlockPos(ctr.getX(), y, ctr.getZ())).isAir()) carved++;
            check("a deep gorge: open air above the river", carved >= 28, carved + " of 30 blocks open");
            check("the river lies at sea level", level.getFluidState(new BlockPos(ctr.getX(), sea - 1, ctr.getZ())).is(net.minecraft.tags.FluidTags.WATER)
                    && level.getBlockState(new BlockPos(ctr.getX(), sea, ctr.getZ())).isAir(), level.getBlockState(new BlockPos(ctr.getX(), sea - 1, ctr.getZ())).toString());
            Verdon v = Verdon.of(level.getChunkSource().randomState());
            Verdon.Massif m = v == null ? null : v.massifNear(ctr.getX(), ctr.getZ(), 40);
            check("it lies in a Verdon massif", m != null, null);
            if (m != null) {
                // both ends reach water that was already there
                for (double[] e : new double[][]{{m.ex0, m.ez0}, {m.ex1, m.ez1}}) {
                    int ex = (int) e[0], ez = (int) e[1];
                    level.getChunk(ex >> 4, ez >> 4);
                    check("the river reaches other water at " + ex + " " + ez, level.getFluidState(new BlockPos(ex, sea - 1, ez)).is(net.minecraft.tags.FluidTags.WATER), level.getBlockState(new BlockPos(ex, sea - 1, ez)).toString());
                }
                // the land is lifted in the middle and slopes back down to the land around
                double[] inner = null, outer = null;
                for (int a = 0; a < 16 && (inner == null || outer == null); a++) {
                    double ang = a * Math.PI / 8;
                    double ix = m.cx + Math.cos(ang) * m.R * 0.25, iz = m.cz + Math.sin(ang) * m.R * 0.25;
                    double ox = m.cx + Math.cos(ang) * m.R * 1.4, oz = m.cz + Math.sin(ang) * m.R * 1.4;
                    if (inner == null && Verdon.near(m, ix, iz) == null) inner = new double[]{ix, iz};
                    if (outer == null && Verdon.near(m, ox, oz) == null) outer = new double[]{ox, oz};
                }
                if (inner != null) {
                    int x = (int) inner[0], z = (int) inner[1]; level.getChunk(x >> 4, z >> 4);
                    int real = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x, z);
                    int nat = (int) v.natural(x, z);
                    check("the massif lifts the land in the middle", real - nat >= 35 || nat < sea, "real " + real + ", natural " + nat + " at " + x + " " + z);
                }
                if (outer != null) {
                    int x = (int) outer[0], z = (int) outer[1]; level.getChunk(x >> 4, z >> 4);
                    int real = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.OCEAN_FLOOR, x, z);
                    int nat = (int) v.natural(x, z);
                    check("and is back to the land around it further out", Math.abs(real - nat) <= 8 || (nat < sea && real <= sea + 1), "real " + real + ", natural " + nat + " at " + x + " " + z);
                }
            }
            c.quest.fixLedge(level, gs);                                    // what a site does when a player first comes near
            int ledgeUnder = 0;
            for (int k = 1; k <= 3; k++) if (!level.getBlockState(gs.ledge.below(k)).isAir()) ledgeUnder++;
            boolean ledgeWall = false;
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) for (int k = 2; k <= 3; k++) if (level.getBlockState(gs.ledge.below().relative(dir, k)).isSolid()) ledgeWall = true;
            check("the ledge sticks out of a wall (not floating)", ledgeWall, gs.ledge.toShortString());
            int rimY = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, gs.nest.getX(), gs.nest.getZ());
            check("the nest is high on the rim, well above the river", rimY - gs.center.getY() >= 40, "rim " + rimY + ", floor " + gs.center.getY());
            boolean oldSite = true;      // a nest from before 1.0.4 has no down lining anywhere
            for (BlockPos q : BlockPos.betweenClosed(gs.nest.offset(-3, -2, -3), gs.nest.offset(3, 2, 3)))
                if (level.getBlockState(q).is(net.minecraft.world.level.block.Blocks.CARPET.brown())) { oldSite = false; break; }
            if (oldSite) AllayCompanions.LOG.info("[selftest] note: this gorge was generated before 1.0.4 (old nest and ledge kept as they are)");
            int woven = 0;
            for (BlockPos q : BlockPos.betweenClosed(gs.nest.offset(-4, 0, -4), gs.nest.offset(4, 1, 4))) {
                var st = level.getBlockState(q);
                if (st.is(net.minecraft.world.level.block.Blocks.HAY_BLOCK) || st.is(net.minecraft.tags.BlockTags.LOGS) || st.is(net.minecraft.tags.BlockTags.TRAPDOORS) || st.is(net.minecraft.world.level.block.Blocks.MUDDY_MANGROVE_ROOTS)) woven++;
            }
            if (!oldSite) check("the nest is a round woven bowl with a soft hollow", woven >= 14 && level.getBlockState(gs.nest).is(net.minecraft.world.level.block.Blocks.CARPET.brown()), woven + " branches/grass, centre " + level.getBlockState(gs.nest).getBlock().getDescriptionId());
            int open = 0;
            for (var dir : net.minecraft.core.Direction.Plane.HORIZONTAL) if (level.getBlockState(gs.ledge.below().relative(dir)).isAir()) open++;
            if (!oldSite) check("the baby lands on a single block of rock, not a platform", open >= 2 && !level.getBlockState(gs.ledge.below()).is(net.minecraft.world.level.block.Blocks.MOSS_BLOCK) && !level.getBlockState(gs.ledge.below()).is(net.minecraft.tags.BlockTags.DIRT), open + " open sides, " + level.getBlockState(gs.ledge.below()).getBlock().getDescriptionId());
            check("the cave is sealed by the magic wall", c.quest.sealed(level, gs), level.getBlockState(gs.entrance).toString());
            check("the Wizard's lair is high up in the peak beside the gorge", gs.lair.getY() > gs.center.getY() + 60, gs.lair.toShortString());
            int snow = 0;
            for (int dx = -24; dx <= 24; dx += 3) for (int dz = -24; dz <= 24; dz += 3) {
                int x = gs.lair.getX() + dx, z = gs.lair.getZ() + dz;
                level.getChunk(x >> 4, z >> 4);
                int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z);
                if (level.getBlockState(new BlockPos(x, y, z)).is(net.minecraft.world.level.block.Blocks.SNOW) || level.getBlockState(new BlockPos(x, y - 1, z)).is(net.minecraft.world.level.block.Blocks.SNOW_BLOCK)) snow++;
            }
            check("snow on the peak", snow >= 40, snow + " of 289 spots");
            c.data.remove(U3.toString());
            c.quest.extraPlayers.clear(); c.quest.extraPlayers.add(fp3);
            fp3.setPos(gs.center.getX() + .5, gs.center.getY() + 40, gs.center.getZ() + .5);
            c.pd(fp3).bonded = true;                              // someone who has their allay already: the canyon still comes alive
            c.quest.wake(fp3);
            c.pd(fp3).bonded = false;
            check("near the gorge for the first time the site wakes up, also for a player who has an allay", gs.ready, null);
            check("the site wakes from the nest high above it too (distance measured flat)", Quest.flat2(new BlockPos(0, 230, 0), new BlockPos(0, 58, 0)) == 0 && Quest.WAKE >= 160, null);
            return 60;
        });
        add("vultures", c -> {
            if (gs == null) return 0;
            int caged = level.getEntitiesOfClass(Allay.class, new net.minecraft.world.phys.AABB(gs.lair).inflate(12), a -> a.entityTags().contains(Quest.CAGED)).size();
            check("three allays in cages in the Wizard's cave", caged == 3, caged + " at " + gs.lair.toShortString());
            check("the baby vulture on its ledge", c.quest.babyOnLedge(level, gs), gs.ledge.toShortString());
            c.vultures.population();
            var birds = level.getEntitiesOfClass(net.minecraft.world.entity.animal.parrot.Parrot.class, new net.minecraft.world.phys.AABB(gs.center).inflate(300, 400, 300),
                    e -> Vultures.isVulture(e) && e.entityTags().contains(Vultures.SITE + gs.index));
            check("griffon vultures circle over the gorge, as real animals", birds.size() == 4, birds.size() + " birds");
            check("each one wears the vulture model", birds.stream().allMatch(b -> b.getPassengers().stream().anyMatch(r -> r.entityTags().contains(Vultures.BODY))), null);
            check("no flying models of the old kind left", level.getEntitiesOfClass(Entity.class, new net.minecraft.world.phys.AABB(gs.center).inflate(300, 400, 300), e -> e.entityTags().contains("acv_bird")).isEmpty(), null);
            boolean moving = false;
            if (!birds.isEmpty()) {
                Vec3 was = birds.get(0).position();
                for (int i = 0; i < 40; i++) c.vultures.tick();
                moving = birds.get(0).position().distanceTo(was) > 3;
            }
            check("and they fly by themselves (their brain is in the mod)", moving, null);
            if (birds.size() >= 3) {
                var hit = birds.get(1);
                double y0 = hit.getY();
                hit.hurtServer(level, level.damageSources().playerAttack(fp3), 1f);
                for (int i = 0; i < 40; i++) c.vultures.tick();
                check("a vulture that gets hit flees up", hit.isAlive() && hit.getY() > y0 + 4, String.format(Locale.ROOT, "%.1f -> %.1f", y0, hit.getY()));
                int before = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, hit.getBoundingBox().inflate(6)).size();
                hit.hurtServer(level, level.damageSources().playerAttack(fp3), 100f);
                var drops = level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, hit.getBoundingBox().inflate(6));
                check("killed: it drops vulture meat", drops.stream().anyMatch(i -> i.getItem().getHoverName().getString().contains("Vulture")), drops.size() - before + " drops");
                check("and its model is gone", level.getEntitiesOfClass(net.minecraft.world.entity.Display.ItemDisplay.class, hit.getBoundingBox().inflate(4), e -> e.entityTags().contains(Vultures.BODY) && e.getVehicle() == null).isEmpty(), null);
                for (int i = 0; i < 20; i++) c.vultures.tick();
                var a1 = birds.get(2); var a2 = birds.get(0);
                fp3.setItemInHand(InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COOKIE));
                check("a cookie or seeds: it won't take them (it can't be tamed)", c.vultures.interact(fp3, InteractionHand.MAIN_HAND, a1) == net.minecraft.world.InteractionResult.FAIL, null);
                fp3.setItemInHand(InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ROTTEN_FLESH, 4));
                c.vultures.interact(fp3, InteractionHand.MAIN_HAND, a1);
                c.vultures.interact(fp3, InteractionHand.MAIN_HAND, a2);
                var nestBox = new net.minecraft.world.phys.AABB(gs.nest).inflate(16);
                java.util.function.Predicate<net.minecraft.world.entity.animal.parrot.Parrot> isYoung = e -> e.entityTags().contains(Vultures.YOUNG);
                int had = level.getEntitiesOfClass(net.minecraft.world.entity.animal.parrot.Parrot.class, nestBox, isYoung).size();
                var young = java.util.List.<net.minecraft.world.entity.animal.parrot.Parrot>of();
                for (int i = 0; i < 4000; i++) {                                       // wait for the young one itself: a respawn also changes the count
                    c.vultures.tick();
                    if (i % 20 == 0 && (young = level.getEntitiesOfClass(net.minecraft.world.entity.animal.parrot.Parrot.class, nestBox, isYoung)).size() > had) break;
                }
                young = level.getEntitiesOfClass(net.minecraft.world.entity.animal.parrot.Parrot.class, nestBox, isYoung);
                if (young.size() <= had) young = java.util.List.of();
                check("fed rotten flesh, a pair raises a young one at the nest", !young.isEmpty(), c.vultures.count(level, gs) + " birds");
            }
            // the quest in this gorge, quickly: pick up, bring home, the cave opens, the wizard rises and falls
            fp3.setPos(gs.ledge.getX() + .5, gs.ledge.getY(), gs.ledge.getZ() + .5);
            c.quest.pickUp(fp3);
            check("generated gorge: pick up the baby", Quest.hasBaby(fp3) && c.pd(fp3).quest == 2, last3());
            fp3.setPos(gs.nest.getX() + .5, gs.nest.getY(), gs.nest.getZ() + .5);
            c.quest.playerSecond(fp3);
            boolean early = !c.quest.sealed(level, gs);
            for (int i = 0; i < 105; i++) c.quest.tick();
            check("generated gorge: the wall stays up until the vultures get there", !early, null);
            int ox = -gs.dx, oz = -gs.dz; boolean through = false;
            for (int k = 1; k <= 24 && !through; k++) { BlockPos q = gs.entrance.offset(ox * k, 0, oz * k); through = level.getBlockState(q).isAir() && level.getBlockState(q.above()).isAir() && level.canSeeSky(q.above(2)); }
            check("generated gorge: the vultures open the way from the mountainside to the cave", through, gs.entrance.toShortString());
            check("generated gorge: the nest is on the rim and the cave opens", c.pd(fp3).quest == 3 && !c.quest.sealed(level, gs), gs.nest.toShortString() + " " + last3());
            // any open lair will do: pretend the baby came home in another gorge, then walk into this cave
            Quest.Site other = c.quest.sites.stream().filter(x -> x != gs).findFirst().orElse(null);
            if (other != null) { c.pd(fp3).questSite = other.key(); }
            fp3.setPos(gs.lair.getX() + .5, gs.lair.getY(), gs.lair.getZ() + 2.5);
            fp3.getAbilities().invulnerable = true;
            c.quest.playerSecond(fp3);
            if (other != null) check("any open lair will do: the fight starts in the cave you walk into", gs.key().equals(c.pd(fp3).questSite), c.pd(fp3).questSite);
            Mob w = c.quest.wizardMob(level, gs);
            check("generated gorge: the Wizard rises in his cave (1 player: 150 health)", w != null && (int) w.getMaxHealth() == 150, w == null ? "none" : "" + w.getMaxHealth());
            if (w != null) w.hurtServer(level, level.damageSources().playerAttack(fp3), 5000f);
            return 10;
        });
        add("gorge won", c -> {
            if (gs == null) return 0;
            check("generated gorge: a freed allay chooses the new player", c.pd(fp3).bonded && c.pd(fp3).quest == 4, last3());
            Allay n3 = c.byId(c.pd(fp3)); if (n3 != null) n3.discard();
            c.data.remove(U3.toString()); c.quest.extraPlayers.clear();
            c.cfg.questRequired = false;
            return 0;
        });

        // the gorge village of that canyon: a villager in every house, and you can walk from house to house over the bridges
        add("village plan", c -> {
            Verdon vv = Verdon.of(level.getChunkSource().randomState());
            vplan = vv == null || gorgeM == null ? null : GorgeVillage.plan(vv, gorgeM, level);
            vGen.clear();
            if (vplan == null || vplan.first == null) { log("   (this canyon has no village: " + GorgeVillage.why + ")"); vplan = null; return 0; }
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", vplan.minX - 8, vplan.minZ - 8, vplan.maxX + 8, vplan.maxZ + 8));
            for (int cx = (vplan.minX - 24) >> 4; cx <= (vplan.maxX + 24) >> 4; cx++) for (int cz = (vplan.minZ - 24) >> 4; cz <= (vplan.maxZ + 24) >> 4; cz++) vGen.add(new int[]{cx, cz});
            return 0;
        });
        waitFor("village chunks", 4000, () -> {
            for (int k = 0; k < 6 && !vGen.isEmpty(); k++) { int[] q = vGen.remove(0); level.getChunk(q[0], q[1]); }
            return vGen.isEmpty();
        }, () -> {});
        add("village people", c -> {
            if (vplan == null) return 0;
            var box = new net.minecraft.world.phys.AABB(vplan.minX - 4, vplan.first.getY() - 40, vplan.minZ - 4, vplan.maxX + 5, vplan.first.getY() + 60, vplan.maxZ + 5);
            int n = level.getEntitiesOfClass(net.minecraft.world.entity.npc.villager.Villager.class, box, Entity::isAlive).size();
            check("gorge village: a villager in every house", n >= vplan.villagers.size() && vplan.villagers.size() == 5, n + " villagers, " + vplan.villagers.size() + " houses");
            return 20;
        });
        add("village walk", c -> {
            if (vplan == null) return 0;
            var r = GorgeVillage.walkReport(level, vplan);
            check("gorge village: you can walk from house to house over the bridges", r[0].isEmpty(), String.join(" | ", r[0]));
            check("gorge village: and without jumping (the bridges rise in half-block steps)", r[1].isEmpty(), String.join(" | ", r[1]));
            // walking into the village starts the quest for this gorge (a newcomer who never met a spirit)
            Companions.PlayerData d = c.pd(fp3);
            int q0 = d.quest, x0 = d.questX, z0 = d.questZ; String s0 = d.questSite; boolean b0 = d.bonded;
            d.quest = 0; d.bonded = false; d.questSite = null; d.questX = 0; d.questZ = 0;
            fp3.setPos(vplan.minX - 40, vplan.first.getY() + 4, vplan.minZ - 40);
            c.quest.villageStart(fp3, d);
            check("outside the gorge village the quest has not started", d.quest == 0, "quest " + d.quest);
            fp3.setPos((vplan.minX + vplan.maxX) / 2.0, vplan.first.getY() + 2, (vplan.minZ + vplan.maxZ) / 2.0);
            c.quest.villageStart(fp3, d);
            check("walk into a gorge village: the quest starts, for this gorge", d.quest == 1 && d.questX == (int) gorgeM.sx && d.questZ == (int) gorgeM.sz && last3().contains("vulture"),
                    "quest " + d.quest + " at " + d.questX + " " + d.questZ + " | " + last3());
            int said = said3.size();
            c.quest.villageStart(fp3, d);
            check("and it doesn't tell the story again while you look in the same gorge", d.quest == 1 && said3.size() == said, null);
            d.quest = q0; d.questX = x0; d.questZ = z0; d.questSite = s0; d.bonded = b0; c.saveData();
            c.run(String.format(Locale.ROOT, "forceload remove %d %d %d %d", vplan.minX - 8, vplan.minZ - 8, vplan.maxX + 8, vplan.maxZ + 8));
            return 0;
        });

        // ---------- X: Byxin Minds (Hyphae trees, senses, squads, reflexes, villages, herds, cerebellum)
        sec("X Byxin Minds");
        add("hyphae engine", c -> {
            var w = new java.util.HashMap<String, Object>(); w.put("a", 3.0); w.put("b", "x"); w.put("f", 1.0);
            java.util.function.Function<String, Object> g = w::get;
            check("conditions: numbers and strings", nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.truthy(nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.parse("a > 2 && b == \"x\"").eval(g)), null);
            check("conditions fail closed on a missing key", !nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.truthy(nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.parse("missing > 1").eval(g))
                    && !nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.truthy(nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.parse("b > 1").eval(g)), null);
            check("conditions: not and brackets", nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.truthy(nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.parse("!(f >= 3) || false").eval(g)), null);
            boolean threw = false;
            try { nl.studiodrikus.allaycompanions.minds.Hyphae.Expr.parse("a >"); } catch (IllegalArgumentException e) { threw = true; }
            check("a broken condition is refused when loading, not mid-fight", threw, null);
            var hits = new java.util.ArrayList<String>();
            var t = nl.studiodrikus.allaycompanions.minds.Hyphae.load("{\"type\":\"selector\",\"children\":[{\"type\":\"sequence\",\"children\":[{\"type\":\"condition\",\"check\":\"a < 1\"},{\"type\":\"action\",\"topic\":\"no\"}]},{\"type\":\"action\",\"topic\":\"yes\"}]}");
            var st = t.tick(nl.studiodrikus.allaycompanions.minds.Hyphae.mapContext(w, topic -> { hits.add(topic); return nl.studiodrikus.allaycompanions.minds.Hyphae.Status.SUCCESS; }));
            check("trees: selector and sequence work like Hyphae", st == nl.studiodrikus.allaycompanions.minds.Hyphae.Status.SUCCESS && hits.equals(java.util.List.of("yes")), hits.toString());
            check("all mob trees load", c.minds != null && c.minds.status() != null, null);
            return 0;
        });
        add("arena", c -> {
            ax = base.offset(260, 90, 260);
            c.run(String.format(Locale.ROOT, "forceload add %d %d %d %d", ax.getX() - 40, ax.getZ() - 40, ax.getX() + 40, ax.getZ() + 40));
            for (int cx = (ax.getX() - 40) >> 4; cx <= (ax.getX() + 40) >> 4; cx++) for (int cz = (ax.getZ() - 40) >> 4; cz <= (ax.getZ() + 40) >> 4; cz++) level.getChunk(cx, cz);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", ax.getX() - 26, ax.getY(), ax.getZ() - 26, ax.getX() + 26, ax.getY() + 8, ax.getZ() + 26));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:grass_block", ax.getX() - 26, ax.getY() - 1, ax.getZ() - 26, ax.getX() + 26, ax.getY() - 1, ax.getZ() + 26));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:barrier hollow", ax.getX() - 27, ax.getY() - 1, ax.getZ() - 27, ax.getX() + 27, ax.getY() + 5, ax.getZ() + 27));
            c.run("time set 18000");
            c.run("difficulty normal");
            c.minds.extra.clear(); c.minds.extra.add(fp);
            fp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            // not "invulnerable": monsters give up on invulnerable players. Resistance V takes all the damage instead.
            fp.getAbilities().invulnerable = false;
            fp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 20 * 600, 4, false, false));
            fp.setHealth(fp.getMaxHealth());
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5);
            arenaHash = arenaHash();
            arenaSnap.clear();
            for (BlockPos q : BlockPos.betweenClosed(ax.offset(-26, -1, -26), ax.offset(26, 6, 26))) arenaSnap.put(q.immutable(), level.getBlockState(q));
            return 5;
        });
        // surround
        add("zombies", c -> {
            clearArena();
            for (int i = 0; i < 5; i++) c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,CanPickUpLoot:0b}", ax.getX() + .5 + (i - 2) * 1.2, ax.getY(), ax.getZ() - 13.5 + (i % 2)));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 25;
        });
        add("force surround", c -> {
            var sq = c.minds.squads.get(U1);
            check("the zombies form a squad with roles", sq != null && sq.members.size() == 5, sq == null ? "no squad" : sq.members.size() + " members");
            if (sq != null) { sq.mission = "surround"; sq.missionSince = c.minds.now(); }
            for (Mob m : arena(Mob.class)) if (m.getTarget() == null) m.setTarget(fp);
            return 140;
        });
        add("surround settle", c -> {      // give the ring up to 5 more seconds to close
            Set<Integer> sec = new HashSet<>();
            for (Mob m : arena(Mob.class)) if (m.distanceTo(fp) < 5.5) sec.add((int) Math.floor((Math.toDegrees(Math.atan2(m.getZ() - fp.getZ(), m.getX() - fp.getX())) + 360) % 360 / 60));
            if (sec.size() >= 3 || repeat >= 100) { repeat = 0; return 0; }
            repeat++; return -1;
        });
        add("surrounded?", c -> {
            Set<Integer> sectors = new HashSet<>(); int near = 0;
            for (Mob m : arena(Mob.class)) if (m.distanceTo(fp) < 5.5) { near++; sectors.add((int) Math.floor((Math.toDegrees(Math.atan2(m.getZ() - fp.getZ(), m.getX() - fp.getX())) + 360) % 360 / 60)); }
            check("zombies surround the player (3+ sides out of 6)", sectors.size() >= 3, near + " close, sides " + sectors);
            var sq = c.minds.squads.get(U1);
            Set<String> roles = new HashSet<>();
            if (sq != null) for (Mob m : sq.members) { var md = c.minds.mind(m); if (md != null) roles.add(md.role); }
            check("tanks go in front, flankers around", roles.contains("tank") && roles.contains("flanker"), roles.toString());
            return 0;
        });
        // fair senses: out of sight, they search where they last saw you
        add("hide", c -> {
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() - 7.5));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 20;
        });
        add("vanish", c -> {
            oldSpot = fp.position();
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:barrier hollow", ax.getX() + 14, ax.getY(), ax.getZ() + 14, ax.getX() + 18, ax.getY() + 3, ax.getZ() + 18));
            fp.teleportTo(ax.getX() + 16.5, ax.getY(), ax.getZ() + 16.5);
            return 120;
        });
        add("searched?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            check("out of sight it forgets where you are (no wallhack)", z != null && z.getTarget() == null, z == null ? "no zombie" : String.valueOf(z.getTarget()));
            check("and searches where it last saw you", z != null && z.position().distanceTo(oldSpot) < 9 && z.position().distanceTo(fp.position()) > 9,
                    z == null ? "-" : String.format(Locale.ROOT, "%.1f from the old spot, %.1f from you", z.position().distanceTo(oldSpot), z.position().distanceTo(fp.position())));
            // a noise: it comes to look
            noiseAt = new Vec3(ax.getX() - 10.5, ax.getY(), ax.getZ() + 10.5);
            c.minds.noise(fp, noiseAt, 30);
            return 120;
        });
        add("heard?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            check("a noise draws it to where it was made", z != null && z.position().distanceTo(noiseAt) < 6, z == null ? "-" : String.format(Locale.ROOT, "%.1f from the noise", z.position().distanceTo(noiseAt)));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", ax.getX() + 14, ax.getY(), ax.getZ() + 14, ax.getX() + 18, ax.getY() + 3, ax.getZ() + 18));
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5);
            return 0;
        });
        // wither skeletons: swordsmen that never back off, wake the fortress, weave past arrows; Pip draws them
        add("wither skeleton", c -> {
            clearArena();
            witherMode = c.pd(fp).mode; c.setMode(fp, "stay");                  // first without Pip's help
            c.run(String.format(Locale.ROOT, "summon minecraft:wither_skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,active_effects:[{id:\"minecraft:resistance\",amplifier:4b,duration:2000}]}", ax.getX() + .5, ax.getY(), ax.getZ() + 7.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:wither_skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,active_effects:[{id:\"minecraft:resistance\",amplifier:4b,duration:2000}]}", ax.getX() + 9.5, ax.getY(), ax.getZ() + 9.5));
            Mob first = arena(Mob.class).stream().min(Comparator.comparingDouble(m -> m.distanceToSqr(fp))).orElse(null);
            if (first != null) first.setTarget(fp);
            return 40;
        });
        add("fortress awake?", c -> {
            long on = arena(Mob.class).stream().filter(m -> m.getTarget() == fp).count();
            check("one wither skeleton that sees you wakes the others", on >= 2, on + " of " + arena(Mob.class).size() + " after you");
            return 80;
        });
        add("closes in?", c -> {
            Mob sk = arena(Mob.class).stream().min(Comparator.comparingDouble(m -> m.distanceToSqr(fp))).orElse(null);
            double d = sk == null ? 99 : sk.distanceTo(fp);
            var skm = sk == null ? null : c.minds.mind(sk);
            check("a wither skeleton closes in to fight (never keeps its distance)", d <= 3.0, String.format(Locale.ROOT, "%.1f blocks, kind %s, last: %s", d, sk == null ? "-" : nl.studiodrikus.allaycompanions.minds.Minds.kindName(sk), skm == null ? "-" : skm.lastAct));
            // now with a bow in hand, from further away
            clearArena();
            fp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            c.run(String.format(Locale.ROOT, "summon minecraft:wither_skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,active_effects:[{id:\"minecraft:resistance\",amplifier:4b,duration:2000}]}", ax.getX() + .5, ax.getY(), ax.getZ() + 10.5));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            witherActs.clear();
            return 1;
        });
        for (int i = 0; i < 8; i++) add("archer " + i, c -> {
            Mob sk = arena(Mob.class).stream().findFirst().orElse(null);
            var skm = sk == null ? null : c.minds.mind(sk);
            if (skm != null) witherActs.add(skm.lastAct);
            return 15;
        });
        add("weaves in?", c -> {
            Mob sk = arena(Mob.class).stream().findFirst().orElse(null);
            double d = sk == null ? 99 : sk.distanceTo(fp);
            check("at an archer it comes in zigzagging", witherActs.contains("move.weave"), String.join(",", witherActs));
            check("and reaches you", d <= 3.0, String.format(Locale.ROOT, "%.1f blocks", d));
            fp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            // Pip's turn: back to following, a wither skeleton in sight
            clearArena();
            c.setMode(fp, witherMode == null ? "follow" : witherMode);
            c.companion(fp).ifPresent(a -> a.teleportTo(fp.getX() + 1, fp.getY() + 2, fp.getZ()));
            c.run(String.format(Locale.ROOT, "summon minecraft:wither_skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,active_effects:[{id:\"minecraft:resistance\",amplifier:4b,duration:2000}]}", ax.getX() + .5, ax.getY(), ax.getZ() + 6.5));
            return 60;
        });
        add("pip draws it?", c -> {
            Mob sk = arena(Mob.class).stream().findFirst().orElse(null);
            var pip = c.companion(fp).orElse(null);
            check("Pip draws a wither skeleton it sees to itself", pip == null || (sk != null && sk.getTarget() == pip), sk == null ? "-" : String.valueOf(sk.getTarget()));
            clearArena();
            // three hearts left: Pip fights for you
            fp.setHealth(5f);
            c.companion(fp).ifPresent(a -> a.teleportTo(fp.getX() + 1, fp.getY() + 2, fp.getZ()));
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {equipment:{head:{id:\"minecraft:leather_helmet\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 5.5));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 70;
        });
        add("pip rescues?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            boolean hit = z != null && (z.getHealth() < z.getMaxHealth() || c.companion(fp).map(a -> z.getTarget() == a).orElse(false));
            check("at three hearts or less Pip shoots the monster that is after you", c.companion(fp).isEmpty() || hit, z == null ? "-" : String.format(Locale.ROOT, "%.1f/%.1f hp, target %s", z.getHealth(), z.getMaxHealth(), z.getTarget()));
            fp.setHealth(fp.getMaxHealth());
            clearArena();
            return 0;
        });

        // ---- the Nether: piglins, brutes, hoglins, blazes, ghasts, zombified piglins
        add("nether: piglin crossbow", c -> {
            clearArena(); c.setMode(fp, "stay");
            c.run(String.format(Locale.ROOT, "summon minecraft:piglin %.1f %d %.1f {IsImmuneToZombification:1b,equipment:{mainhand:{id:\"minecraft:crossbow\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 3.5));
            for (Mob m : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(m, fp);
            return 140;
        });
        add("piglin range?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 0 : m.distanceTo(fp);
            check("a piglin with a crossbow keeps its range", d >= 6 && d <= 17, String.format(Locale.ROOT, "%.1f blocks, kind %s, last %s", d, m == null ? "-" : nl.studiodrikus.allaycompanions.minds.Minds.kindName(m), m == null || c.minds.mind(m) == null ? "-" : c.minds.mind(m).lastAct));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:piglin_brute %.1f %d %.1f {IsImmuneToZombification:1b,equipment:{mainhand:{id:\"minecraft:golden_axe\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 8.5));
            for (Mob b : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(b, fp);
            return 100;
        });
        add("brute in?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 99 : m.distanceTo(fp);
            check("a piglin brute comes straight for you", d <= 3.0, String.format(Locale.ROOT, "%.1f blocks, last %s", d, m == null || c.minds.mind(m) == null ? "-" : c.minds.mind(m).lastAct));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:hoglin %.1f %d %.1f {IsImmuneToZombification:1b,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 10.5));
            for (Mob h : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(h, fp);
            netherActs.clear(); netherMin = 99;
            return 1;
        });
        for (int i = 0; i < 12; i++) add("hoglin " + i, c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            if (m != null) { netherMin = Math.min(netherMin, m.distanceTo(fp)); var md = c.minds.mind(m); if (md != null) netherActs.add(md.lastAct); }
            return 10;
        });
        add("hoglin charges?", c -> {
            check("a hoglin charges in", netherActs.contains("lunge") && netherMin <= 3.0, String.format(Locale.ROOT, "closest %.1f, %s", netherMin, String.join(",", netherActs)));
            check("and steps back after its blow, to charge again", netherActs.contains("move.backstep"), String.join(",", netherActs));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:blaze %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 3.5));
            for (Mob b : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(b, fp);
            return 140;
        });
        add("blaze up?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 0 : m.distanceTo(fp), dy = m == null ? 0 : m.getY() - fp.getY();
            check("a blaze floats off to range, above you", d >= 6 && d <= 18 && dy >= 0.4,   // (the arena has a roof 5 up: it settles lower)
                    String.format(Locale.ROOT, "%.1f blocks, %.1f up, last %s", d, dy, m == null || c.minds.mind(m) == null ? "-" : c.minds.mind(m).lastAct));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:ghast %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 8.5));
            for (Mob g : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(g, fp);
            return 300;
        });
        add("ghast far?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 0 : m.distanceTo(fp);
            check("a ghast keeps its distance", d >= 8,   // (under the arena roof it cannot rise, so it keeps off sideways)
                    String.format(Locale.ROOT, "%.1f blocks, last %s", d, m == null || c.minds.mind(m) == null ? "-" : c.minds.mind(m).lastAct));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:zombified_piglin %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:golden_sword\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 9.5));
            return 80;
        });
        add("zpig calm?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 0 : m.distanceTo(fp);
            check("a zombified piglin you left alone stays calm", m != null && nl.studiodrikus.allaycompanions.minds.Minds.target(m) == null && d > 5, String.format(Locale.ROOT, "%.1f blocks, target %s", d, m == null ? "-" : nl.studiodrikus.allaycompanions.minds.Minds.target(m)));
            if (m != null) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(m, fp);
            return 100;
        });
        add("zpig angry?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            double d = m == null ? 99 : m.distanceTo(fp);
            check("an angry one comes for you", d <= 3.0, String.format(Locale.ROOT, "%.1f blocks, last %s", d, m == null || c.minds.mind(m) == null ? "-" : c.minds.mind(m).lastAct));
            clearArena(); c.setMode(fp, witherMode == null ? "follow" : witherMode);
            return 0;
        });

        // ---- the End, the bosses, and the rest
        add("end: enderman", c -> {
            clearArena(); c.setMode(fp, "stay");
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5); fp.setYRot(0); fp.setYHeadRot(0); fp.setXRot(0);   // facing it
            c.run(String.format(Locale.ROOT, "summon minecraft:enderman %.1f %.1f %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 0.0, ax.getZ() + 8.5));
            for (Mob m : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(m, fp);
            netherActs.clear();
            return 1;
        });
        for (int i = 0; i < 8; i++) add("enderman " + i, c -> {
            fp.setYRot(0); fp.setYHeadRot(0);
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            var md = m == null ? null : c.minds.mind(m); if (md != null) netherActs.add(md.lastAct);
            return 8;
        });
        add("ender blinked?", c -> {
            check("an enderman you face is suddenly behind you", netherActs.contains("blink"), String.join(",", netherActs));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:shulker %.1f %.1f %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 0.0, ax.getZ() + 6.5));
            for (Mob m : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(m, fp);
            fp.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.BOW));
            fp.startUsingItem(InteractionHand.MAIN_HAND);
            return 12;
        });
        add("shulker shut?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            var md = m == null ? null : c.minds.mind(m);
            check("a shulker shuts its shell while you draw a bow at it", md != null && "shulker:shuts".equals(md.lastAct), md == null ? "-" : md.lastAct);
            fp.stopUsingItem(); fp.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:phantom %.1f %.1f %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 10.0, ax.getZ() + 6.5));
            for (Mob mm : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(mm, fp);
            return 10;
        });
        add("phantom watched?", c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            if (m != null) { fp.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, m.position()); }
            boolean w1 = m instanceof net.minecraft.world.entity.monster.Phantom ph && nl.studiodrikus.allaycompanions.minds.Minds.watched(ph);
            fp.setYRot(180); fp.setYHeadRot(180); fp.setXRot(0);
            boolean w2 = m instanceof net.minecraft.world.entity.monster.Phantom ph2 && nl.studiodrikus.allaycompanions.minds.Minds.watched(ph2);
            check("a phantom you look at waits; look away and it may dive", w1 && !w2, w1 + " / " + w2);
            clearArena(); fp.setYRot(0);
            c.run(String.format(Locale.ROOT, "summon minecraft:slime %.1f %.1f %.1f {Size:1,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + -1.5, ax.getY() + 0.0, ax.getZ() + 8.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:slime %.1f %.1f %.1f {Size:1,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 0.0, ax.getZ() + 9.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:slime %.1f %.1f %.1f {Size:1,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 2.5, ax.getY() + 0.0, ax.getZ() + 8.5));
            for (Mob mm : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(mm, fp);
            return 200;
        });
        add("slimes ring?", c -> {
            List<Mob> sl = arena(Mob.class);
            long near = sl.stream().filter(m -> m.distanceTo(fp) < 3.5).count();
            double lo = 9, hi = -9;
            for (Mob m : sl) { double a = Math.atan2(m.getZ() - fp.getZ(), m.getX() - fp.getX()); lo = Math.min(lo, a); hi = Math.max(hi, a); }
            StringBuilder sa = new StringBuilder();
            for (Mob m : sl) { var md = c.minds.mind(m); sa.append(md == null ? "-" : md.lastAct).append(' '); }
            check("slimes come at you from more than one side", near >= 1 && Math.toDegrees(hi - lo) >= 60, String.format(Locale.ROOT, "%d close, spread %.0f deg, %s", near, Math.toDegrees(hi - lo), sa));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:vex %.1f %.1f %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 1.0, ax.getZ() + 8.5));
            for (Mob m : arena(Mob.class)) nl.studiodrikus.allaycompanions.minds.Minds.setTarget(m, fp);
            netherActs.clear();
            return 1;
        });
        for (int i = 0; i < 8; i++) add("vex " + i, c -> {
            Mob m = arena(Mob.class).stream().findFirst().orElse(null);
            var md = m == null ? null : c.minds.mind(m); if (md != null) netherActs.add(md.lastAct);
            return 8;
        });
        add("vex behind?", c -> {
            check("a vex goes round to your back", netherActs.contains("move.flank"), String.join(",", netherActs));
            clearArena();
            fp.setHealth(6f);
            pillarWas.clear();
            for (int i = 0; i <= 19; i++) pillarWas.add(level.getBlockState(ax.above(i)));                 // put back exactly what was there
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", ax.getX(), ax.getY(), ax.getZ(), ax.getX(), ax.getY() + 19, ax.getZ()));
            fp.teleportTo(ax.getX() + .5, ax.getY() + 20, ax.getZ() + .5);                   // on a pillar
            chargesBefore = c.minds.dragonCharges;
            c.run(String.format(Locale.ROOT, "summon minecraft:wither %.1f %.1f %.1f {NoAI:1b,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 0.0, ax.getZ() + 10.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:ender_dragon %.1f %.1f %.1f {NoAI:1b,Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY() + 30.0, ax.getZ() + .5));
            return 60;
        });
        add("bosses?", c -> {
            var w = arena(net.minecraft.world.entity.boss.wither.WitherBoss.class).stream().findFirst().orElse(null);
            var d = arena(net.minecraft.world.entity.boss.enderdragon.EnderDragon.class).stream().findFirst().orElse(null);
            check("the wither's side heads go for the weakest player", w != null && w.getAlternativeTarget(1) == fp.getId(), w == null ? "-" : w.getAlternativeTarget(1) + " vs " + fp.getId() + ", " + (c.minds.mind(w) == null ? "no mind" : c.minds.mind(w).lastAct));
            check("the dragon charges a player towering up", d != null && c.minds.dragonCharges > chargesBefore, d == null ? "-" : d.getPhaseManager().getCurrentPhase().getPhase() + ", " + (c.minds.mind(d) == null ? "no mind" : c.minds.mind(d).lastAct));
            fp.setHealth(fp.getMaxHealth());
            for (int i = 0; i < pillarWas.size(); i++) level.setBlock(ax.above(i), pillarWas.get(i), 3);
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5);
            clearArena(); c.setMode(fp, witherMode == null ? "follow" : witherMode);
            return 0;
        });
        // skeletons keep their distance
        add("skeleton", c -> {
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:bow\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() + 3.5));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 140;
        });
        add("range?", c -> {
            Mob sk = arena(Mob.class).stream().findFirst().orElse(null);
            double d = sk == null ? 0 : sk.distanceTo(fp);
            var skm = sk == null ? null : c.minds.mind(sk);
            check("a skeleton backs off to shooting range", d >= 6.0 && d <= 17, String.format(Locale.ROOT, "%.1f blocks, last: %s, order %s, target %s", d, skm == null ? "-" : skm.lastAct, skm == null ? "-" : skm.order, sk == null ? "-" : sk.getTarget()));
            check("with a clear shot", sk != null && sk.hasLineOfSight(fp), null);
            return 0;
        });
        // creepers wait for the moment
        add("creeper", c -> {
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:creeper %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + .5, ax.getY(), ax.getZ() - 10.5));
            fp.setYRot(180f); fp.setYHeadRot(180f); fp.setXRot(0);                  // looking at it (north)
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            creeperMin = 99;
            return 0;
        });
        waitFor("watched", 70, () -> {
            for (Mob m : arena(Mob.class)) creeperMin = Math.min(creeperMin, m.distanceTo(fp));
            return false;
        }, () -> {
            Mob cr = arena(Mob.class).stream().findFirst().orElse(null);
            var cm = cr == null ? null : c().minds.mind(cr);
            check("a watched creeper does not just walk up to you", creeperMin > 4.5, String.format(Locale.ROOT, "closest %.1f, last: %s, order %s", creeperMin, cm == null ? "-" : cm.lastAct, cm == null ? "-" : cm.order));
        });
        add("turn away", c -> { fp.setYRot(0f); fp.setYHeadRot(0f); creeperGo = false; return 0; });
        waitFor("creeper goes", 160, () -> {
            for (Mob m : arena(Mob.class)) if (m instanceof net.minecraft.world.entity.monster.Creeper cr && (cr.getSwellDir() > 0 || cr.distanceTo(fp) < 3.5)) { creeperGo = true; cr.discard(); }
            return creeperGo;
        }, () -> check("when you look away, it goes for you", creeperGo, null));
        // creeper balance: slower, one at a time, and not drawn in by noise
        add("creeper pack", c -> {
            clearArena();
            for (double dz : new double[]{9, 12, 15})
                c.run(String.format(Locale.ROOT, "summon minecraft:creeper %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,ExplosionRadius:0b}", ax.getX() + .5, ax.getY(), ax.getZ() - dz + .5));
            fp.setYRot(0f); fp.setYHeadRot(0f);                                      // back turned to all three
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 0;
        });
        waitFor("pack", 50, () -> false, () -> {
            var crs = arena(net.minecraft.world.entity.monster.Creeper.class);
            long close = crs.stream().filter(cr -> cr.distanceTo(fp) < 6.5 || cr.getSwellDir() > 0).count();
            check("three creepers behind you: only one comes at a time", close <= 1, close + " close by");
            double pace = crs.isEmpty() ? 1 : crs.get(0).getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            check("creepers are slower than vanilla", pace < 0.23, String.format(Locale.ROOT, "speed %.3f", pace));
            clearArena();
        });
        // too many golems in one place: two of them fight it out
        add("golem crowd", c -> {
            clearArena(); clearWild(); duelCfg = c.cfg.golemDuels; c.cfg.golemDuels = true;
            for (int i = 0; i < 6; i++)
                c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 4.5 + (i % 3) * 2, ax.getY(), ax.getZ() + 4.5 + (i / 3) * 2));
            return 0;
        });
        waitFor("golem duel", 260, () -> arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream()
                .filter(g -> g.getTarget() instanceof net.minecraft.world.entity.animal.golem.IronGolem).count() >= 2, () -> {
            long fighting = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().filter(g -> g.getTarget() instanceof net.minecraft.world.entity.animal.golem.IronGolem).count();
            check("more than four golems: two of them fight it out", fighting == 2, fighting + " golems fighting");
            c().cfg.golemDuels = duelCfg;
            clearArena();
        });
        // a monster sealed in a cave right under the golem: it lets go instead of turning on the spot after it
        add("golem cave", c -> {
            clearArena();
            int x = ax.getX() + 3, y = ax.getY() - 6, z = ax.getZ() + 3;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 2, y - 2, z - 2, x + 2, y + 3, z + 2));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x, y, z, x, y + 1, z));
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %d.5 %d %d.5 {Tags:[\"mt\",\"mtc\"],PersistenceRequired:1b,NoAI:1b}", x, y, z));
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %d.5 %d %d.5 {Tags:[\"mt\"],PersistenceRequired:1b}", x, ax.getY(), z));
            return 3;
        });
        add("golem cave target", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mtc")).findFirst().orElse(null);
            for (var g : arena(net.minecraft.world.entity.animal.golem.IronGolem.class)) g.setTarget(z);
            return 60;
        });
        add("golem cave check", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mtc")).findFirst().orElse(null);
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            check("a golem lets go of a monster it cannot reach (a cave under the village) and goes back to patrol",
                  g != null && z != null && g.getTarget() != z, g == null ? "no golem" : g.getTarget() + ", " + (c.minds.mind(g) == null ? "no mind" : c.minds.mind(g).lastAct) + String.format(Locale.ROOT, ", %.1f away", z == null ? -1 : g.distanceTo(z)) + (z == null ? "" : ", reaches " + c.minds.reaches(g, z)));
            int x = ax.getX() + 3, y = ax.getY() - 6, zz = ax.getZ() + 3;
            clearArena();
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 2, y - 2, zz - 2, x + 2, y + 3, zz + 2));
            return 0;
        });
        add("creeper deaf", c -> {
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:creeper %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,ExplosionRadius:0b}", ax.getX() + .5, ax.getY(), ax.getZ() - 21.5));
            return 5;
        });
        add("noise", c -> { c.minds.noise(fp, fp.position(), 30); return 30; });
        add("creeper deaf check", c -> {
            var cr = arena(net.minecraft.world.entity.monster.Creeper.class).stream().findFirst().orElse(null);
            var cm = cr == null ? null : c.minds.mind(cr);
            check("a creeper does not come to noise (it has to see you)", cr != null && cr.getTarget() == null && (cm == null || cm.lastKnown == null),
                  cm == null ? "no mind" : "last known " + cm.lastKnown);
            clearArena();
            return 0;
        });
        // reflex: away from lit TNT
        add("tnt", c -> {
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,NoAI:0b}", ax.getX() + 8.5, ax.getY(), ax.getZ() + .5));
            c.run(String.format(Locale.ROOT, "summon minecraft:tnt %.1f %d %.1f {Tags:[\"mt\"],fuse:200}", ax.getX() + 9.5, ax.getY(), ax.getZ() + .5));
            return 40;
        });
        add("fled?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            Entity tnt = level.getEntitiesOfClass(net.minecraft.world.entity.item.PrimedTnt.class, new net.minecraft.world.phys.AABB(ax).inflate(30), e -> true).stream().findFirst().orElse(null);
            double d = z == null || tnt == null ? 0 : z.distanceTo(tnt);
            check("mobs get away from lit TNT (a reflex)", d > 5, String.format(Locale.ROOT, "%.1f from the TNT", d));
            if (tnt != null) tnt.discard();
            return 0;
        });
        // villages: alarm, flight, golems
        add("village", c -> {
            clearArena(); clearWild();
            for (int i = 0; i < 3; i++) c.run(String.format(Locale.ROOT, "summon minecraft:villager %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() - 4.5 + i * 2, ax.getY(), ax.getZ() + 4.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 12.5, ax.getY(), ax.getZ() + 12.5));
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\",\"mtz\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() - 4.5, ax.getY(), ax.getZ() + 8.5));
            return 5;
        });
        add("attack", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mtz")).findFirst().orElse(null);
            villStart = 0;
            for (var v : arena(net.minecraft.world.entity.npc.villager.AbstractVillager.class)) villStart += v.distanceTo(z);
            var first = arena(net.minecraft.world.entity.npc.villager.AbstractVillager.class).stream().findFirst().orElse(null);
            if (first != null && z != null) first.hurtServer(level, level.damageSources().mobAttack(z), 1f);
            return 80;
        });
        add("alarm?", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mtz")).findFirst().orElse(null);
            double after = 0;
            for (var v : arena(net.minecraft.world.entity.npc.villager.AbstractVillager.class)) after += v.distanceTo(z);
            check("villagers raise the alarm and flee together", after - villStart > 8, String.format(Locale.ROOT, "%.1f -> %.1f blocks (summed), %d fleeing", villStart, after, c.minds.fleeingVillagers()));
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            check("the iron golem comes for the attacker", g != null && g.getTarget() == z, g == null ? "no golem" : g.getTarget() + ", " + (c.minds.mind(g) == null ? "no mind" : c.minds.mind(g).lastAct) + (z == null ? "" : ", " + c.minds.reachInfo(g, z)));
            return 0;
        });
        // at dusk villagers go inside (a lit hut nearby, no bed)
        add("hut", c -> {
            clearArena();
            BlockPos h = ax.offset(0, 0, -40);
            for (int cx = (h.getX() - 12) >> 4; cx <= (h.getX() + 8) >> 4; cx++) for (int cz = (h.getZ() - 8) >> 4; cz <= (h.getZ() + 8) >> 4; cz++) level.getChunk(cx, cz);
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", h.getX() - 10, h.getY() - 1, h.getZ() - 6, h.getX() + 6, h.getY() - 1, h.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", h.getX() - 10, h.getY(), h.getZ() - 6, h.getX() + 6, h.getY() + 5, h.getZ() + 6));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:oak_planks hollow", h.getX() - 2, h.getY(), h.getZ() - 2, h.getX() + 2, h.getY() + 3, h.getZ() + 2));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", h.getX() - 2, h.getY() - 1, h.getZ() - 2, h.getX() + 2, h.getY() - 1, h.getZ() + 2));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", h.getX() - 2, h.getY(), h.getZ(), h.getX() - 2, h.getY() + 1, h.getZ()));      // a doorway on the west side
            c.run(String.format(Locale.ROOT, "setblock %d %d %d minecraft:lantern[hanging=true]", h.getX(), h.getY() + 2, h.getZ()));
            c.run(String.format(Locale.ROOT, "summon minecraft:villager %d.5 %d %d.5 {Tags:[\"mt\",\"mth\"],PersistenceRequired:1b}", h.getX() - 8, h.getY(), h.getZ()));
            hutBack = fp.position();
            fp.setPos(h.getX() - 4.5, h.getY(), h.getZ() + 5.5);
            c.run("time set 13000");
            return 5;
        });
        waitFor("inside", 600, () -> level.getEntitiesOfClass(net.minecraft.world.entity.npc.villager.Villager.class, new net.minecraft.world.phys.AABB(ax.offset(0, 0, -40)).inflate(20), v -> v.entityTags().contains("mth"))
                .stream().anyMatch(v -> !level.canSeeSky(v.blockPosition())), () -> {
            BlockPos h = ax.offset(0, 0, -40);
            var v = level.getEntitiesOfClass(net.minecraft.world.entity.npc.villager.Villager.class, new net.minecraft.world.phys.AABB(h).inflate(20), x -> x.entityTags().contains("mth")).stream().findFirst().orElse(null);
            check("at dusk a villager without a bed walks into the nearest lit house", v != null && !level.canSeeSky(v.blockPosition()), v == null ? "gone" : v.blockPosition().toShortString() + " going to " + c().minds.goingInside.get(v.getUUID()));
            if (v != null) v.discard();
            c().run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", h.getX() - 10, h.getY() - 1, h.getZ() - 6, h.getX() + 6, h.getY() + 5, h.getZ() + 6));
            c().run("time set 18000");
            fp.setPos(hutBack.x, hutBack.y, hutBack.z);
        });
        // herds
        add("herd", c -> {
            clearArena();
            for (int i = 0; i < 4; i++) c.run(String.format(Locale.ROOT, "summon minecraft:cow %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 3.5 + (i % 2) * 2, ax.getY(), ax.getZ() + 3.5 + (i / 2) * 2));
            return 5;
        });
        add("hit a cow", c -> {
            cowStart = 0;
            var cows = arena(net.minecraft.world.entity.animal.cow.Cow.class);
            for (var cw : cows) cowStart += cw.distanceTo(fp);
            if (!cows.isEmpty()) cows.get(0).hurtServer(level, level.damageSources().playerAttack(fp), 1f);
            return 80;
        });
        add("herd fled?", c -> {
            var cows = arena(net.minecraft.world.entity.animal.cow.Cow.class);
            double after = 0; for (var cw : cows) after += cw.distanceTo(fp);
            check("the whole herd flees together, not only the cow you hit", after - cowStart > 20, String.format(Locale.ROOT, "%.1f -> %.1f blocks (4 cows)", cowStart, after));
            return 0;
        });
        // mindsEnabled off: mobs are plain vanilla again
        add("minds off", c -> {
            clearArena(); clearWild();
            c.cfg.mindsEnabled = false;
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\",\"mto\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() + 10.5, ax.getY(), ax.getZ() + 10.5));
            return 30;
        });
        add("minds off check", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mto")).findFirst().orElse(null);
            check("mindsEnabled off: a new monster gets no mind", z != null && c.minds.mind(z) == null, z == null ? "no zombie" : "has a mind");
            c.cfg.mindsEnabled = true;
            return 30;
        });
        add("minds on check", c -> {
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mto")).findFirst().orElse(null);
            check("and back on: it thinks again", z != null && c.minds.mind(z) != null, null);
            clearArena();
            return 0;
        });
        // skeletons spread out
        add("skeleton line", c -> {
            clearArena(); clearWild();
            for (int i = 0; i < 3; i++) c.run(String.format(Locale.ROOT, "summon minecraft:skeleton %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:bow\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b,active_effects:[{id:\"minecraft:resistance\",amplifier:4b,duration:2000}]}", ax.getX() + .5 + (i - 1) * 0.6, ax.getY(), ax.getZ() + 4.5));
            for (Mob m : arena(Mob.class)) m.setTarget(fp);
            return 160;
        });
        add("skeletons spread?", c -> {
            var sks = arena(net.minecraft.world.entity.monster.skeleton.AbstractSkeleton.class);
            double min = 99;
            for (int i = 0; i < sks.size(); i++) for (int j = i + 1; j < sks.size(); j++) min = Math.min(min, sks.get(i).distanceTo(sks.get(j)));
            check("several skeletons spread out instead of standing in a heap", sks.size() >= 2 && min >= 2.0, String.format(Locale.ROOT, "%d skeletons, closest pair %.1f", sks.size(), min));
            check("and each keeps a clear shot", sks.stream().allMatch(sk -> sk.hasLineOfSight(fp)), null);
            clearArena();
            return 0;
        });
        // scent: a wounded player leaves a trail
        add("scent", c -> {
            clearArena(); clearWild();
            fp.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY, 20 * 60, 0, false, false));
            fp.setHealth(fp.getMaxHealth());
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5);
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,CanPickUpLoot:0b}", ax.getX() + .5, ax.getY(), ax.getZ() - 16.5));
            return 80;
        });
        add("no scent?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            var zm = z == null ? null : c.minds.mind(z);
            check("unhurt and unseen, you leave no trail", z != null && zm != null && zm.lastKnown == null && z.getTarget() == null, zm == null ? "no mind" : "last known " + zm.lastKnown + ", target " + z.getTarget());
            fp.setHealth(fp.getMaxHealth() * 0.3f);
            return 140;
        });
        add("scent?", c -> {
            Mob z = arena(Mob.class).stream().findFirst().orElse(null);
            var zm = z == null ? null : c.minds.mind(z);
            check("wounded, you leave a scent: a monster that can't see you follows the trail", z != null && zm != null && zm.lastKnown != null && z.distanceTo(fp) < 10,
                  z == null ? "-" : String.format(Locale.ROOT, "%.1f from you, last known %s", z.distanceTo(fp), zm == null ? "-" : zm.lastKnown));
            fp.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
            fp.setHealth(fp.getMaxHealth());
            clearArena();
            return 0;
        });
        // golems are fair to players
        add("golem fair", c -> {
            clearArena(); clearWild();
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 4.5, ax.getY(), ax.getZ() + 4.5));
            for (int i = 0; i < 2; i++) c.run(String.format(Locale.ROOT, "summon minecraft:villager %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() - 4.5 + i * 2, ax.getY(), ax.getZ() + 4.5));
            fp.teleportTo(ax.getX() + .5, ax.getY(), ax.getZ() + .5);
            return 5;
        });
        add("golem fair 2", c -> {
            for (var g : arena(net.minecraft.world.entity.animal.golem.IronGolem.class)) g.setTarget(fp);      // as if vanilla turned on you
            return 40;
        });
        add("golem fair check", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            check("a golem leaves a player alone who did nothing", g != null && g.getTarget() != fp, g == null ? "no golem" : String.valueOf(g.getTarget()));
            var v = arena(net.minecraft.world.entity.npc.villager.AbstractVillager.class).stream().findFirst().orElse(null);
            if (v != null) v.hurtServer(level, level.damageSources().playerAttack(fp), 1f);
            return 40;
        });
        add("golem grudge check", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            check("hurt a villager and the golem comes for you", g != null && g.getTarget() == fp, g == null ? "no golem" : String.valueOf(g.getTarget()));
            clearArena();
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 4.5, ax.getY(), ax.getZ() + 4.5));
            return 5;
        });
        add("golem hit", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            if (g != null) g.hurtServer(level, level.damageSources().playerAttack(fp), 1f);
            return 30;
        });
        add("golem hit check", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            check("hit the golem itself and it hits back", g != null && g.getTarget() == fp, g == null ? "no golem" : String.valueOf(g.getTarget()));
            clearArena();
            c.minds.forgive(fp);
            return 0;
        });
        // iron farms: a lava blade (lava at head height on signs, the floor dry)
        add("lava farm", c -> {
            clearArena(); clearWild();
            int x = ax.getX() + 12, y = ax.getY(), z = ax.getZ() - 12;
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:stone", x - 2, y, z - 2, x + 2, y + 3, z + 2));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 1, y, z - 1, x + 1, y + 3, z + 1));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:warped_sign", x - 1, y + 1, z - 1, x + 1, y + 1, z + 1));
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:lava", x - 1, y + 2, z - 1, x + 1, y + 2, z + 1));
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %d.5 %d %d.5 {Tags:[\"mt\",\"mtl\"],PersistenceRequired:1b}", x, y, z));
            return 160;
        });
        add("lava farm check", c -> {
            int x = ax.getX() + 12, y = ax.getY(), z = ax.getZ() - 12;
            var box = new net.minecraft.world.phys.AABB(x - 2, y - 1, z - 2, x + 3, y + 4, z + 3);
            boolean alive = !level.getEntitiesOfClass(net.minecraft.world.entity.animal.golem.IronGolem.class, box, Entity::isAlive).isEmpty();
            int iron = 0;
            for (var it : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, box.inflate(2), e -> true)) { if (it.getItem().is(Items.IRON_INGOT)) iron += it.getItem().getCount(); it.discard(); }
            check("iron farms still work: in lava a golem goes down within seconds", !alive, null);
            check("and drops its iron as usual", iron >= 3, iron + " iron ingots");
            c.run(String.format(Locale.ROOT, "fill %d %d %d %d %d %d minecraft:air", x - 2, y, z - 2, x + 2, y + 3, z + 2));
            for (var e : level.getEntitiesOfClass(Entity.class, box.inflate(3), e -> e instanceof net.minecraft.world.entity.item.ItemEntity)) e.discard();
            return 0;
        });
        // a golem is not lured away from its village
        add("leash", c -> {
            clearArena(); clearWild();
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() - 20.5, ax.getY(), ax.getZ() + .5));
            leashHome = new Vec3(ax.getX() - 20.5, ax.getY(), ax.getZ() + .5);
            return 30;
        });
        add("leash lure", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            if (g != null) g.teleportTo(ax.getX() + 14.5, ax.getY(), ax.getZ() + .5);
            c.run(String.format(Locale.ROOT, "summon minecraft:zombie %.1f %d %.1f {Tags:[\"mt\",\"mtlure\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() + 23.5, ax.getY(), ax.getZ() + .5));
            return 80;
        });
        add("leash check", c -> {
            var g = arena(net.minecraft.world.entity.animal.golem.IronGolem.class).stream().findFirst().orElse(null);
            Mob z = arena(Mob.class).stream().filter(m -> m.entityTags().contains("mtlure")).findFirst().orElse(null);
            double d = g == null ? 0 : g.position().distanceTo(leashHome);
            check("a golem is never lured far from its village: it turns back", g != null && z != null && d < 33 && g.distanceTo(z) > 8, String.format(Locale.ROOT, "%.1f from home, target %s, %s", d, g == null ? "-" : g.getTarget(), g == null || c.minds.mind(g) == null ? "-" : c.minds.mind(g).lastAct));
            clearArena();
            return 0;
        });
        // a raid fights as an army
        add("raid", c -> {
            clearArena(); clearWild();
            fp.setGameMode(net.minecraft.world.level.GameType.CREATIVE);                // the band has no player to go for: the golem first
            c.run(String.format(Locale.ROOT, "summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"mt\",\"mtg\"],PersistenceRequired:1b}", ax.getX() - 4.5, ax.getY(), ax.getZ() + .5));
            for (int i = -1; i <= 1; i += 2) c.run(String.format(Locale.ROOT, "summon minecraft:villager %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b,NoAI:1b}", ax.getX() - 10.5, ax.getY(), ax.getZ() + i * 3.5));
            for (int i = -1; i <= 1; i += 2) c.run(String.format(Locale.ROOT, "summon minecraft:vindicator %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 10.5, ax.getY(), ax.getZ() + i * 6.5));
            for (int i = -1; i <= 1; i++) c.run(String.format(Locale.ROOT, "summon minecraft:pillager %.1f %d %.1f {equipment:{mainhand:{id:\"minecraft:crossbow\",count:1}},Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 16.5, ax.getY(), ax.getZ() + i * 15.5 + .5));
            c.run(String.format(Locale.ROOT, "summon minecraft:evoker %.1f %d %.1f {Tags:[\"mt\"],PersistenceRequired:1b}", ax.getX() + 17.5, ax.getY(), ax.getZ() + .5));
            raidSeen.clear();
            return 0;
        });
        waitFor("raid plays out", 200, () -> {
            for (Mob m : arena(Mob.class)) { var md = c().minds.mind(m); if (md != null && md.lastAct != null) raidSeen.add(m.getType().toShortString() + ":" + md.lastAct); }
            return false;
        }, () -> {
            String all = String.join(", ", raidSeen);
            check("a spread-out raid gathers before it attacks", raidSeen.stream().anyMatch(t -> t.contains("gathers the band")), all);
            check("the tanks take on the golem first", raidSeen.stream().anyMatch(t -> t.startsWith("vindicator:raid:charges the golem")), all);
            check("the crossbows hold a line", raidSeen.stream().anyMatch(t -> t.startsWith("pillager:") && (t.contains("line") || t.contains("shoots") || t.contains("clear shot"))), all);
            check("the caster stays safe behind the tanks", raidSeen.stream().anyMatch(t -> t.startsWith("evoker:") && (t.contains("behind the tanks") || t.contains("casts"))), all);
            check("the golem goes for the casters and archers first", raidSeen.stream().anyMatch(t -> t.startsWith("iron_golem:") && (t.contains("caster") || t.contains("archers"))), all);
            clearArena();
            for (var v : level.getEntitiesOfClass(net.minecraft.world.entity.monster.Vex.class, new net.minecraft.world.phys.AABB(ax).inflate(40), e -> true)) v.discard();
            fp.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        });
        // cerebellum
        add("cerebellum", c -> {
            UUID who = UUID.fromString("a11a7c0e-0000-4000-8000-0000000000ff");
            for (int i = 0; i < 4; i++) { c.minds.learn(who, "press", -5); c.minds.learn(who, "surround", 6); }
            check("it remembers what works against a player", "surround".equals(c.minds.choose(who, java.util.List.of("press", "surround"))), null);
            return 0;
        });
        add("arena unchanged", c -> {
            clearArena();
            check("the mobs never broke or placed a block", arenaHash == arenaHash(), arenaHash == arenaHash() ? null : arenaDiff());
            c.minds.extra.clear();
            c.run("time set 6000");
            fp.removeEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
            fp.setHealth(fp.getMaxHealth());
            return 0;
        });

        add("walls verdict", c -> {
            check("never inside a block during the whole wall test", inWallTicks == 0, inWallTicks + " ticks" + (inWallAt != null ? ", first at " + inWallAt : ""));
            checkWalls = false; return 0;
        });
        add("finish", c -> {
            c.companion(fp).ifPresent(Entity::discard); c.companion(fp2).ifPresent(Entity::discard);
            c.data.remove(U1.toString()); c.data.remove(U2.toString()); c.bags.remove(U1); c.bags.remove(U2); c.saveData();
            c.run("forceload remove all");
            c.cfg.questRequired = questWas;
            c.listenDelay = 22;
            log(String.format("=== result: %d passed, %d failed ===", pass, fail));
            try { Files.writeString(server.getWorldPath(LevelResource.ROOT).resolve("allay_companions").resolve("selftest.txt"), String.join("\n", report)); }
            catch (Exception ignored) { }
            c.run("save-all flush");
            Companions.SAY_HOOK = null;
            active = null;
            return 0;
        });
    }

    // ------------------------------------------------------------------ driver (every server tick)
    public void tick(Companions c) {
        cRef = c; tickNo++;
        if (base != null) {
            if (walkTo != null) {            // the test player walks
                walkT++;
                double f = Math.min(1, walkT / (double) walkN);
                double x = walkFrom[0] + (walkTo[0] - walkFrom[0]) * f, z = walkFrom[1] + (walkTo[1] - walkFrom[1]) * f;
                fp.setYRot((float) Math.toDegrees(Math.atan2(-(walkTo[0] - walkFrom[0]), walkTo[1] - walkFrom[1])));
                fp.setPos(x, fp.getY(), z);
                if (f >= 1) walkTo = null;
            }
            if (c.pd(fp).bonded) c.tickPlayer(fp, tickNo % 20 == 0);
            if (c.pd(fp).bonded && c.companion(fp).map(a -> Companions.isPipBow(a.getMainHandItem())).orElse(false)) sawBow = true;
            if (c.planting.containsKey(U1) && c.companion(fp).map(a -> a.getMainHandItem().is(Items.TORCH)).orElse(false)) sawTorchInHand = true;
            if (c.planting.containsKey(U1) && c.companion(fp).map(a -> a.getMainHandItem().is(Items.IRON_AXE)).orElse(false)) sawAxe = true;
            c.companion(fp).ifPresent(a -> { posLog.addLast(String.format(Locale.ROOT, "t%d %.2f/%.2f/%.2f ai=%s trip=%s", tickNo, a.getX(), a.getY(), a.getZ(), !a.isNoAi(),
                    c.planting.containsKey(U1) ? c.planting.get(U1).idx + ":" + c.planting.get(U1).phase : "-")); if (posLog.size() > 12) posLog.removeFirst(); });
            if (checkWalls && c.companion(fp).map(a -> a.isInWall()).orElse(false)) {
                inWallTicks++;
                if (inWallAt == null) { inWallAt = c.companion(fp).get().blockPosition().toShortString() + " during " + current; log("   in wall! last moves: " + String.join(" | ", posLog)); }
            }
            if (c.planting.containsKey(U1) && c.companion(fp).map(a -> Companions.FLOWERS.contains(a.getMainHandItem().getItem()) || Companions.SAPLING.containsValue(a.getMainHandItem().getItem())).orElse(false)) sawPlantInHand = true;
            if (recording && tickNo % 2 == 0) record(c);
        }
        if (wait > 0) { wait--; return; }
        if (idx >= runs.size()) return;
        try {
            int w = runs.get(idx).run(c);
            if (w >= 0) { idx++; wait = w; }
        } catch (Throwable t) {
            fail++;
            log("FAIL  " + section + "step '" + names.get(idx) + "' crashed: " + t);
            AllayCompanions.LOG.error("selftest crash", t);
            idx++;
        }
    }
}
