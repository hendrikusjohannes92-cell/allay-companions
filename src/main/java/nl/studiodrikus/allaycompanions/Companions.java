package nl.studiodrikus.allaycompanions;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.NonNullList;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.util.ProblemReporter;

import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** All companion behaviour. Runs on the server thread. */
public class Companions {
    static final String TAG = "ac", SPIRIT = "ac_spirit";
    static final String[] LEGACY = {"ba", "ba_spirit"};   // tags of the Byxin prototype

    static final Map<String, float[]> COLORS = new LinkedHashMap<>();
    static final Map<String, String> COLOR_WORDS = new HashMap<>();
    static final Map<String, String> BIOMES = new LinkedHashMap<>();
    static final Map<String, String> STRUCTS = new LinkedHashMap<>();
    static {
        Object[][] c = {{"white", 1f, 1f, 1f}, {"gray", .67f, .67f, .67f}, {"dark_gray", .33f, .33f, .33f}, {"black", .1f, .1f, .1f},
                {"red", 1f, .33f, .33f}, {"dark_red", .67f, 0f, 0f}, {"gold", 1f, .67f, 0f}, {"yellow", 1f, 1f, .33f},
                {"green", .33f, 1f, .33f}, {"dark_green", 0f, .67f, 0f}, {"aqua", .33f, 1f, 1f}, {"dark_aqua", 0f, .67f, .67f},
                {"blue", .33f, .33f, 1f}, {"dark_blue", 0f, 0f, .67f}, {"light_purple", 1f, .33f, 1f}, {"dark_purple", .67f, 0f, .67f}};
        for (Object[] o : c) COLORS.put((String) o[0], new float[]{(float) o[1], (float) o[2], (float) o[3]});
        String[][] w = {{"pink", "light_purple"}, {"roze", "light_purple"}, {"magenta", "light_purple"}, {"purple", "dark_purple"},
                {"paars", "dark_purple"}, {"violet", "dark_purple"}, {"orange", "gold"}, {"oranje", "gold"}, {"goud", "gold"},
                {"golden", "gold"}, {"geel", "yellow"}, {"lime", "green"}, {"groen", "green"}, {"cyan", "aqua"},
                {"turquoise", "aqua"}, {"turkoois", "aqua"}, {"light_blue", "aqua"}, {"lichtblauw", "aqua"}, {"blauw", "blue"},
                {"navy", "dark_blue"}, {"rood", "red"}, {"wit", "white"}, {"grijs", "gray"}, {"grey", "gray"}, {"zwart", "black"},
                {"teal", "dark_aqua"}, {"donkergroen", "dark_green"}, {"rose", "light_purple"}, {"roos", "light_purple"}, {"rosa", "light_purple"},
                {"lila", "dark_purple"}, {"lilac", "dark_purple"}, {"lichtblauw", "aqua"}, {"light_blue", "aqua"}, {"donkerblauw", "dark_blue"},
                {"lichtgroen", "green"}, {"light_green", "green"}, {"rosy", "light_purple"}, {"rozig", "light_purple"}, {"pinkish", "light_purple"}, {"hot_pink", "light_purple"}, {"lime", "green"}, {"cyan", "aqua"}, {"turquoise", "aqua"}, {"turquoise_blue", "aqua"}};
        for (String[] o : w) COLOR_WORDS.put(o[0], o[1]);
        String[][] b = {{"forest", "#minecraft:is_forest"}, {"jungle", "#minecraft:is_jungle"}, {"taiga", "#minecraft:is_taiga"},
                {"savanna", "#minecraft:is_savanna"}, {"badlands", "#minecraft:is_badlands"}, {"mountain", "#minecraft:is_mountain"},
                {"hill", "#minecraft:is_hill"}, {"ocean", "#minecraft:is_ocean"}, {"river", "#minecraft:is_river"},
                {"beach", "#minecraft:is_beach"}, {"desert", "minecraft:desert"}, {"plains", "minecraft:plains"},
                {"swamp", "minecraft:swamp"}, {"cherry_grove", "minecraft:cherry_grove"}, {"mushroom_fields", "minecraft:mushroom_fields"},
                {"snowy_plains", "minecraft:snowy_plains"}, {"meadow", "minecraft:meadow"}, {"flower_forest", "minecraft:flower_forest"},
                {"dark_forest", "minecraft:dark_forest"}, {"birch_forest", "minecraft:birch_forest"}, {"lush_caves", "minecraft:lush_caves"},
                {"deep_dark", "minecraft:deep_dark"}};
        for (String[] o : b) BIOMES.put(o[0], o[1]);
        String[][] s = {{"village", "#minecraft:village"}, {"mineshaft", "#minecraft:mineshaft"}, {"shipwreck", "#minecraft:shipwreck"},
                {"ruined_portal", "#minecraft:ruined_portal"}, {"ocean_ruin", "#minecraft:ocean_ruin"}, {"trial_chambers", "minecraft:trial_chambers"},
                {"desert_pyramid", "minecraft:desert_pyramid"}, {"jungle_pyramid", "minecraft:jungle_pyramid"}, {"igloo", "minecraft:igloo"},
                {"pillager_outpost", "minecraft:pillager_outpost"}, {"mansion", "minecraft:mansion"}, {"monument", "minecraft:monument"},
                {"stronghold", "minecraft:stronghold"}, {"ancient_city", "minecraft:ancient_city"}, {"trail_ruins", "minecraft:trail_ruins"},
                {"buried_treasure", "minecraft:buried_treasure"}, {"swamp_hut", "minecraft:swamp_hut"}};
        for (String[] o : s) STRUCTS.put(o[0], o[1]);
    }

    /** Saved per player (allay_companions/players.json in the world folder). */
    public static class PlayerData {
        public String name; public String color; public String mode = "follow";
        /** Its body colour (one of the 16 dyes or rainbow), when colorBody is on. */
        public String body;
        public Map<String, int[]> places = new LinkedHashMap<>();
        public boolean bonded, awaitingName = true, hinted, away;
        /** UUID of this player's one companion allay; any other allay with the player's tag is a stray copy. */
        public String allay;
        /** Where it waits in stay mode (x, y, z). */
        public double[] stayAt;
        /** Places torches by itself when it gets dark around the player (caves, night). */
        public boolean autoLight;
        /** Which dimension each saved place is in (missing = overworld). */
        public Map<String, String> placeDims = new LinkedHashMap<>();
        /** Set while its player is offline and it waits at home. */
        public String waitingHome;
        /** The Wizard of the Gorge quest: 0 not started, 1 find the baby vulture, 2 carrying it, 3 fight the wizard, 4 done. */
        public int quest;
        /** Which gorge the quest is in (its cave, "x,y,z"), and roughly where it was pointed to before the site was known. */
        public String questSite; public int questX, questZ;
    }

    private final MinecraftServer server;
    MinecraftServer serverRef() { return server; }
    long tickCount() { return ticks; }
    Path dirRef() { return dir; }
    Travel travel;
    Quest quest;
    public nl.studiodrikus.allaycompanions.minds.Minds minds;
    /** Guiding to a place in another dimension (or through the Nether): {level, position, label}. */
    final Map<UUID, Object[]> guideFinal = new HashMap<>();
    Config cfg;
    private final Path dir, cfgFile;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    Map<String, PlayerData> data = new HashMap<>();
    final Map<UUID, SimpleContainer> bags = new HashMap<>();
    private final Map<UUID, List<JsonObject>> history = new HashMap<>();
    final Map<UUID, double[]> guides = new HashMap<>();
    private final Map<UUID, String> guideLabel = new HashMap<>();
    final Map<UUID, Long> lastWarn = new HashMap<>();
    private final Random rnd = new Random();
    private long ticks;
    final Knowledge kb = new Knowledge();

    public Companions(MinecraftServer server) {
        this.server = server;
        this.cfgFile = FabricLoader.getInstance().getConfigDir().resolve("allay_companions.json");
        this.cfg = Config.load(cfgFile);
        this.dir = server.getWorldPath(LevelResource.ROOT).resolve("allay_companions");
        try {
            Files.createDirectories(dir.resolve("bags"));
            Path f = dir.resolve("players.json");
            if (Files.exists(f)) {
                Type t = new TypeToken<Map<String, PlayerData>>() {}.getType();
                Map<String, PlayerData> m = gson.fromJson(Files.readString(f), t);
                if (m != null) data = m;
            }
        } catch (Exception e) { AllayCompanions.LOG.error("Could not load companion data", e); }
        loadUsedSpirits();
        AllayCompanions.LOG.info("Allay Companions: learned recipes for {} items from the game data", kb.load(server));
    }

    public String debug(String q) { return "run: [" + run("execute if entity @e[type=minecraft:allay]").trim() + "] | kb: " + kb.lookup(q); }

    public void startSelfTest() { SelfTest.active = new SelfTest(server); }

    public void reloadConfig() { cfg = Config.load(cfgFile); kb.load(server); GorgeStructure.ENABLED = cfg.generateGorges; GorgeVillage.ENABLED = cfg.gorgeVillages; Terraces.apply(cfg); }

    // ------------------------------------------------------------------ persistence
    public PlayerData pd(ServerPlayer p) { return data.computeIfAbsent(p.getUUID().toString(), k -> new PlayerData()); }

    void saveData() {
        try { Files.writeString(dir.resolve("players.json"), gson.toJson(data)); }
        catch (Exception e) { AllayCompanions.LOG.error("Could not save companion data", e); }
    }

    public SimpleContainer bag(ServerPlayer p) {
        return bags.computeIfAbsent(p.getUUID(), u -> {
            int size = Math.max(1, Math.min(6, cfg.bagRows)) * 9;
            SimpleContainer c = new SimpleContainer(Arms.bagSize(size / 9));   // its sword, shield and bow have a window of their own (Arms)
            Path f = dir.resolve("bags").resolve(u + ".dat");
            if (Files.exists(f)) {
                try {
                    CompoundTag tag = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
                    NonNullList<ItemStack> items = NonNullList.withSize(size, ItemStack.EMPTY);
                    ContainerHelper.loadAllItems(TagValueInput.create(ProblemReporter.DISCARDING, server.registryAccess(), tag), items);
                    for (int i = 0; i < c.getContainerSize(); i++) c.setItem(i, items.get(i));
                    arms.migrate(u, items, c);
                } catch (Exception e) { AllayCompanions.LOG.error("Could not read bag {}", f, e); }
            }
            return c;
        });
    }

    void saveBags() {
        for (Map.Entry<UUID, SimpleContainer> e : bags.entrySet()) {
            try {
                SimpleContainer c = e.getValue();
                NonNullList<ItemStack> items = NonNullList.withSize(c.getContainerSize(), ItemStack.EMPTY);
                for (int i = 0; i < items.size(); i++) items.set(i, c.getItem(i));
                TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, server.registryAccess());
                ContainerHelper.saveAllItems(out, items, true);
                NbtIo.writeCompressed(out.buildResult(), dir.resolve("bags").resolve(e.getKey() + ".dat"));
            } catch (Exception ex) { AllayCompanions.LOG.error("Could not save bag", ex); }
        }
        arms.save();
    }

    public void shutdown() {
        try { costume.removeAll(); } catch (Exception ignored) {}
        for (ServerPlayer p : server.getPlayerList().getPlayers()) onLeave(p);
        saveBags(); saveData();
    }

    // ------------------------------------------------------------------ helpers
    /** Run a command as the server and return what it printed. */
    public String run(String cmd) {
        StringBuilder sb = new StringBuilder();
        CommandSource src = new CommandSource() {
            public void sendSystemMessage(Component c) { sb.append(c.getString()).append('\n'); }
            public boolean acceptsSuccess() { return true; }
            public boolean acceptsFailure() { return true; }
            public boolean shouldInformAdmins() { return false; }
        };
        try { server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSource(src), cmd); }
        catch (Exception e) { sb.append("ERROR ").append(e.getMessage()); }
        return sb.toString();
    }

    static String n(ServerPlayer p) { return p.getScoreboardName(); }
    /** "execute in <dim> positioned <x y z>" — works for every player object, also test players. */
    static String at(ServerPlayer p) {
        return String.format(Locale.ROOT, "execute in %s positioned %.2f %.2f %.2f", p.level().dimension().identifier(), p.getX(), p.getY(), p.getZ());
    }
    public static java.util.function.BiConsumer<ServerPlayer, String> SAY_HOOK = null;
    static String tag(ServerPlayer p) { return TAG + "_" + n(p).toLowerCase(Locale.ROOT); }
    static String legacyTag(ServerPlayer p) { return LEGACY[0] + "_" + n(p).toLowerCase(Locale.ROOT); }
    static String q(String s) { return gsonStr(s); }
    static String gsonStr(String s) { return new Gson().toJson(s); }

    public Optional<Allay> companion(ServerPlayer p) {
        PlayerData d = pd(p);
        Allay main = byId(d);
        List<Allay> l = p.level().getEntitiesOfClass(Allay.class, p.getBoundingBox().inflate(160),
                a -> a.isAlive() && (a.entityTags().contains(tag(p)) || a.entityTags().contains(legacyTag(p))));
        if (main == null && !l.isEmpty()) {
            l.sort(Comparator.comparingDouble(a -> a.distanceToSqr(p)));
            main = l.get(0); d.allay = main.getStringUUID(); saveData();
            if (d.name != null) main.setCustomName(Component.literal(d.name));   // adopted copy: it gets the player's chosen name
        }
        for (Allay x : l) if (x != main) x.discard();              // never more than one
        if (main == null || main.level() != p.level() || main.distanceToSqr(p) > 160 * 160) return Optional.empty();
        return Optional.of(main);
    }

    /** The registered companion, if it is loaded anywhere. */
    Allay byId(PlayerData d) {
        if (d.allay == null) return null;
        UUID u; try { u = UUID.fromString(d.allay); } catch (Exception e) { return null; }
        for (net.minecraft.server.level.ServerLevel lv : server.getAllLevels())
            if (lv.getEntity(u) instanceof Allay a && a.isAlive()) return a;
        return null;
    }

    public boolean isCompanionOf(Allay a, ServerPlayer p) {
        return a.entityTags().contains(tag(p)) || a.entityTags().contains(legacyTag(p));
    }

    void say(ServerPlayer p, String text, boolean everyone) {
        PlayerData d = pd(p);
        JsonArray msg = new JsonArray();
        JsonObject a = new JsonObject(); a.addProperty("text", "[" + (d.name == null ? "Allay" : d.name) + "] ");
        a.addProperty("color", d.color != null ? d.color : "aqua"); msg.add(a);
        JsonObject b = new JsonObject(); b.addProperty("text", text); b.addProperty("color", "white"); msg.add(b);
        if (SAY_HOOK != null) SAY_HOOK.accept(p, text);
        AllayCompanions.LOG.info("[{} -> {}] {}", d.name == null ? "Allay" : d.name, p.getName().getString(), text);
        run("tellraw " + (everyone ? "@a" : n(p)) + " " + msg);
        companion(p).ifPresent(al -> run("execute at " + al.getStringUUID() + " run particle minecraft:note ~ ~0.6 ~ 0.2 0.2 0.2 1 3"));
    }
    void say(ServerPlayer p, String text) { say(p, text, false); }
    /** Routine things (warnings, "placed 3 torches", "I'm back"): in the action bar with a soft chime, not in chat (quietMode). */
    void note(ServerPlayer p, String text) {
        if (!cfg.quietMode) { say(p, text); return; }
        PlayerData d = pd(p);
        if (SAY_HOOK != null) SAY_HOOK.accept(p, text);
        lastNote = text;
        AllayCompanions.LOG.info("[{} -> {} (note)] {}", d.name == null ? "Allay" : d.name, p.getName().getString(), text);
        JsonArray msg = new JsonArray();
        JsonObject a = new JsonObject(); a.addProperty("text", (d.name == null ? "Allay" : d.name) + ": "); a.addProperty("color", d.color != null ? d.color : "aqua"); msg.add(a);
        JsonObject b = new JsonObject(); b.addProperty("text", text); b.addProperty("color", "white"); msg.add(b);
        run("title " + n(p) + " actionbar " + msg);
        run("execute at " + n(p) + " run playsound minecraft:block.amethyst_block.chime neutral " + n(p) + " ~ ~ ~ 0.6 1.4");
    }
    String lastNote = "";
    /** Is this chat line for the player's own companion? (then it is handled privately) */
    boolean addressed(ServerPlayer p, String text) {
        PlayerData d = pd(p);
        String low = text.trim().replaceFirst("^@\\s+", "@").toLowerCase(Locale.ROOT);
        if (low.startsWith("allay name ")) return true;
        if (d.bonded && d.awaitingName && d.name == null) return low.split("\\s+").length <= 6;
        if (d.name == null) return false;
        return bodyFor(d.name.toLowerCase(Locale.ROOT), text) != null;
    }
    /** What you said to it, without its name; null when it wasn't for it. Its name first ("bruno, ..."), after a greeting
     *  ("hey bruno ..."), last ("come here bruno"), or @name anywhere. A name in the middle of a sentence to someone else isn't. */
    static String bodyFor(String nm, String text) {
        String t = text.trim().replaceFirst("^@\\s+", "@");
        String q = Pattern.quote(nm), w = "(?![\\p{L}\\d_])";
        java.util.regex.Matcher m;
        if ((m = Pattern.compile("(?iu)^@?" + q + w + "[\\s,:!]*").matcher(t)).find()) return t.substring(m.end());
        if ((m = Pattern.compile("(?iu)^(hey|hi|hoi|hallo|hee|hej|yo|oi|dag|ey)[\\s,!]+@?" + q + w + "[\\s,:!]*").matcher(t)).find()) return t.substring(m.end());
        if ((m = Pattern.compile("(?iu)[\\s,]+@?" + q + "[\\s?!.]*$").matcher(t)).find()) return t.substring(0, m.start()).trim();
        if ((m = Pattern.compile("(?iu)(?<![\\p{L}\\d_])@" + q + w + "[\\s,:!]*").matcher(t)).find()) return (t.substring(0, m.start()) + " " + t.substring(m.end())).trim();
        return null;
    }
    /** Chat hook: messages for your own companion stay between you and it (privateChat). Returns whether the line goes to everyone. */
    public boolean chatAllowed(ServerPlayer p, String text) {
        if (!cfg.privateChat || !addressed(p, text)) return true;
        PlayerData d = pd(p);
        JsonObject m = new JsonObject(); m.addProperty("text", "You \u2192 " + (d.name == null ? "Allay" : d.name) + ": " + text.trim()); m.addProperty("color", "gray"); m.addProperty("italic", true);
        run("tellraw " + n(p) + " " + m);
        AllayCompanions.LOG.info("[{} -> {} (private)] {}", p.getName().getString(), d.name == null ? "Allay" : d.name, text.trim());
        onChat(p, text);
        return false;
    }

    // ------------------------------------------------------------------ lifecycle
    public void onJoin(ServerPlayer p) {
        PlayerData d = pd(p);
        if (d.waitingHome != null) {
            String h = d.waitingHome; d.waitingHome = null; saveData();
            later.add(() -> note(p, "Welcome back! I waited for you at " + h + "."));
        }
        if (!d.bonded && !d.hinted && cfg.hintOnFirstJoin) {
            d.hinted = true; saveData();
            JsonObject m = new JsonObject(); m.addProperty("text", cfg.hintText); m.addProperty("color", "aqua"); m.addProperty("italic", true);
            run("tellraw " + n(p) + " " + m);
        }
    }

    public void onLeave(ServerPlayer p) {
        PlayerData d = pd(p);
        if (d.bonded) {
            Optional<Allay> oa = companion(p);
            String home = d.places.keySet().stream().filter(k -> HOME_WORD.matcher(k.toLowerCase(Locale.ROOT)).find() && !k.toLowerCase(Locale.ROOT).contains("chest")).findFirst().orElse(null);
            net.minecraft.server.level.ServerLevel hl = home == null ? null : levelOf(d.placeDims.getOrDefault(home, "minecraft:overworld"));
            if (oa.isPresent() && hl != null && hl == p.level() && !travel.errands.containsKey(p.getUUID())) {
                // goes home and waits there (others can see it), instead of vanishing
                int[] h = d.places.get(home);
                Allay a = oa.get();
                hl.getChunk(h[0] >> 4, h[2] >> 4);
                safeTp(a, h[0] + 0.5, h[1] + 1.6, h[2] + 0.5, null);
                a.setNoAi(true); a.setNoGravity(true); a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                d.waitingHome = home;
            } else {
                oa.ifPresent(Allay::discard);
                d.away = true;
            }
        }
        guides.remove(p.getUUID());
        saveData(); saveBags();
    }

    void spawn(ServerPlayer p) {
        PlayerData d = pd(p);
        int[] u = UUIDUtil.uuidToIntArray(p.getUUID());
        String nbt = "{Tags:[\"" + TAG + "\",\"" + tag(p) + "\"],PersistenceRequired:1b,CustomNameVisible:1b,"
                + "CustomName:" + q(d.name == null ? "Allay" : d.name)
                + ",Brain:{memories:{\"minecraft:liked_player\":{value:[I;" + u[0] + "," + u[1] + "," + u[2] + "," + u[3] + "]}}}}";
        d.allay = null;
        run(at(p) + " run summon minecraft:allay ~1 ~1.5 ~1 " + nbt);
        p.level().getEntitiesOfClass(Allay.class, p.getBoundingBox().inflate(4), a -> a.isAlive() && a.entityTags().contains(tag(p)))
                .stream().max(Comparator.comparingInt(Entity::getId)).ifPresent(a -> { d.allay = a.getStringUUID(); saveData(); });
        applyColor(p);
    }

    void applyColor(ServerPlayer p) {
        PlayerData d = pd(p);
        companion(p).ifPresent(a -> {
            if (d.color == null) { a.setGlowingTag(false); return; }
            String team = ("ac_" + n(p).toLowerCase(Locale.ROOT));
            if (team.length() > 16) team = team.substring(0, 16);
            run("team add " + team);
            run("team modify " + team + " color " + d.color);
            run("team join " + team + " " + a.getStringUUID());
            a.setGlowingTag(true);
        });
    }

    // ------------------------------------------------------------------ tick
    final List<Runnable> later = new ArrayList<>();
    final List<Object[]> laterAt = new ArrayList<>();          // {tick, Runnable}
    /** when you speak to it: it comes to hover in front of you first, then does what you asked */
    final Map<UUID, Long> listening = new HashMap<>();
    long listenDelay = 22;                                     // ticks it hovers before it goes and does the task (the self-test sets 1)
    void listenThen(ServerPlayer p, Runnable r) {
        later.add(() -> { endListening(p); r.run(); });     // a task: it lets go of the hover and gets on with it straight away
    }
    void endListening(ServerPlayer p) {
        if (listening.remove(p.getUUID()) == null) return;
        PlayerData d = pd(p); Allay a = byId(d);
        if (a != null && !("stay".equals(d.mode) && d.stayAt != null) && !travel.droneWanted(p, a)) a.setNoAi(false);
    }
    void startListening(ServerPlayer p) {
        PlayerData d = pd(p);
        if (!d.bonded || travel == null || travel.busy(p) || planting.containsKey(p.getUUID()) || !p.isAlive() || p.isSpectator()) return;
        if ("stay".equals(d.mode) && d.stayAt != null) return;   // waiting at its spot: it stays put
        Allay a = byId(d);
        if (a == null || a.level() != p.level() || hiding.containsKey(a.getUUID()) || a.distanceToSqr(p) > 40 * 40) return;
        listening.put(p.getUUID(), ticks + 60);
        listenAt.put(p.getUUID(), p.position());
    }
    /** where you stood when it came to listen: walk away and it goes back to hovering around you */
    final Map<UUID, net.minecraft.world.phys.Vec3> listenAt = new HashMap<>();
    /** the player looks straight at the allay (within 24 blocks, nothing in between) */
    static boolean looksAt(ServerPlayer p, Allay a, double dot) {
        net.minecraft.world.phys.Vec3 to = a.position().add(0, 0.3, 0).subtract(p.getEyePosition());
        double len = to.length();
        if (len > 24 || len < 0.01) return false;
        return p.getLookAngle().dot(to.scale(1 / len)) > dot && p.hasLineOfSight(a);
    }
    /** the hover in front of the player: a little ahead of the eyes, facing them, bobbing gently */
    void listenTick(ServerPlayer p, PlayerData d) {
        Long until = listening.get(p.getUUID());
        if (until == null) return;
        Allay a = byId(d);
        if (a == null || ticks > until || travel.busy(p) || planting.containsKey(p.getUUID()) || a.level() != p.level()
                || ("stay".equals(d.mode) && d.stayAt != null)) {
            listening.remove(p.getUUID());
            if (a != null && !("stay".equals(d.mode) && d.stayAt != null) && !travel.droneWanted(p, a)) a.setNoAi(false);
            return;
        }
        net.minecraft.world.phys.Vec3 at = listenAt.get(p.getUUID());
        if (at != null && Math.hypot(p.getX() - at.x, p.getZ() - at.z) > 1.2) {   // you walk on: it lets go and follows
            listening.remove(p.getUUID()); listenAt.remove(p.getUUID());
            if (!travel.droneWanted(p, a)) a.setNoAi(false);
            return;
        }
        if (looksAt(p, a, 0.93)) listening.put(p.getUUID(), Math.max(until, ticks + 20));   // you keep looking at it: it keeps listening
        net.minecraft.world.phys.Vec3 look = p.getLookAngle().multiply(1, 0, 1);
        look = look.lengthSqr() < 1e-4 ? new net.minecraft.world.phys.Vec3(0, 0, 1) : look.normalize();
        double tx = p.getX() + look.x * 1.8, ty = p.getEyeY() - 0.45 + Math.sin(ticks * 0.15) * 0.08, tz = p.getZ() + look.z * 1.8;
        net.minecraft.server.level.ServerLevel sl = (net.minecraft.server.level.ServerLevel) a.level();
        if (!fits(sl, a, tx, ty, tz)) { tx = p.getX() + look.x * 1.1; tz = p.getZ() + look.z * 1.1; }   // a wall right in front: closer in
        if (!fits(sl, a, tx, ty, tz)) { listening.remove(p.getUUID()); a.setNoAi(false); return; }
        a.setNoAi(true);
        double dx = tx - a.getX(), dy = ty - a.getY(), dz = tz - a.getZ(), dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        float face = (float) Math.toDegrees(Math.atan2(-(p.getX() - tx), p.getZ() - tz));   // looking at the player
        if (dist > 14) safeTp(a, tx, ty, tz, p);
        else if (dist > 0.12) { if (!flyStep(a, tx, ty, tz, Math.min(dist, Math.max(0.5, dist * 0.45)), face)) safeTp(a, tx, ty, tz, p); }
        a.setYRot(face); a.setYHeadRot(face); a.setYBodyRot(face);
    }

    /** Verdon massifs near players are planned in the background, so generating new land never has to wait for it. */
    void planVerdonAhead() {
        try {
            var ow = server.overworld();
            Verdon v = Verdon.of(ow.getChunkSource().randomState());
            if (v == null) return;
            if (ticks < 200) { var sp = server.getRespawnData().pos(); v.planAround(sp.getX(), sp.getZ()); }
            for (ServerPlayer p : server.getPlayerList().getPlayers())
                if (p.level() == ow) v.planAround(p.getBlockX(), p.getBlockZ());
        } catch (Exception e) { AllayCompanions.LOG.warn("Allay Companions: planning ahead", e); }
    }

    public final Costume costume = new Costume(this);
    public final ColourRig colourRig = new ColourRig(this);
    public final Vultures vultures = new Vultures(this);
    public final Tricks tricks = new Tricks(this);
    public final Arms arms = new Arms(this);

    public void tick() {
        ticks++;
        if (quest == null && !GorgeStructure.NEW_SITES.isEmpty()) quest = new Quest(this);   // gorges generated with nobody on (pregeneration): keep their sites
        if (quest != null) { try { quest.tick(); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: wizard fight", e); } }
        if (!later.isEmpty()) { List<Runnable> l = new ArrayList<>(later); later.clear(); l.forEach(Runnable::run); }
        if (!laterAt.isEmpty()) {
            List<Object[]> due = new ArrayList<>();
            laterAt.removeIf(o -> { if ((long) o[0] <= ticks) { due.add(o); return true; } return false; });
            for (Object[] o : due) ((Runnable) o[1]).run();
        }
        if (ticks % 1200 == 0) saveBags();
        if (ticks % 100 == 1) planVerdonAhead();
        if (minds == null) minds = new nl.studiodrikus.allaycompanions.minds.Minds(server);
        minds.enabled = cfg.mindsEnabled; minds.radius = cfg.mindsRadius; minds.golemDuels = cfg.golemDuels;
        try { minds.tick(); } catch (Exception e) { AllayCompanions.LOG.error("Byxin Minds", e); }
        boolean second = ticks % 20 == 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            try { tickPlayer(p, second); }
            catch (Exception e) { if (ticks % 200 == 0) AllayCompanions.LOG.error("Allay Companions: error for {}", p.getName().getString(), e); }   // never crash the server
        }
        try { costume.tick(); } catch (Exception e) { if (ticks % 200 == 0) AllayCompanions.LOG.error("Allay Companions: outfit", e); }
        try { vultures.tick(); } catch (Exception e) { if (ticks % 200 == 0) AllayCompanions.LOG.error("Allay Companions: vultures", e); }
        try { colourRig.tick(); } catch (Exception e) { if (ticks % 200 == 0) AllayCompanions.LOG.error("Allay Companions: coloured body", e); }
        if (SelfTest.active != null) SelfTest.active.tick(this);
    }

    public void tickPlayer(ServerPlayer p, boolean second) {
    PlayerData d = pd(p);
        if (travel == null) travel = new Travel(this);
        if (quest == null) quest = new Quest(this);
        try { travel.tick(p); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: travel", e); }
        if (ticks % 10 == 0 && guides.containsKey(p.getUUID()) && !listening.containsKey(p.getUUID())) guideStep(p);   // listening to you: the guiding waits a moment
        if ("stay".equals(d.mode) && d.stayAt != null && !planting.containsKey(p.getUUID()) && ticks % 2 == 0) {
            Allay sa = byId(d);
            if (sa != null && !hiding.containsKey(sa.getUUID())) holdStay(sa, d);
        }
        if (planting.containsKey(p.getUUID())) {
            Optional<Allay> pa = companion(p);
            if (pa.isPresent()) {
                try { plantTick(p, pa.get()); }
                catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: planting trip stopped", e); endPlanting(p, pa.get(), false); }
            } else planting.remove(p.getUUID());
        }
        if (p.isAlive() && !p.isSpectator()) {
            Allay da = byId(d);
            if (da != null && travel.droneWanted(p, da) && !listening.containsKey(p.getUUID()) && !tricks.active(da)) {   // listening to you: the drone flight waits
                try { travel.droneTick(p, da); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: drone flight", e); }
            }
            if (da != null && cfg.tricks && colourRig.coloured(da)) {   // tricks belong to the companion body; wild allays stay vanilla
                boolean idle = "follow".equals(d.mode) && !travel.droneWanted(p, da) && !listening.containsKey(p.getUUID())
                    && !planting.containsKey(p.getUUID()) && !guides.containsKey(p.getUUID()) && !hiding.containsKey(da.getUUID())
                    && da.level() == p.level() && d.quest != 2 && d.quest != 3 && !arms.busy(da);
                if (!idle && cfg.devTools && ticks % 200 == 0) AllayCompanions.LOG.info("Allay Companions: not idle: mode={} drone={} listening={} planting={} guide={} hiding={} quest={} fighting={}",
                        d.mode, travel.droneWanted(p, da), listening.containsKey(p.getUUID()), planting.containsKey(p.getUUID()), guides.containsKey(p.getUUID()), hiding.containsKey(da.getUUID()), d.quest, arms.busy(da));
                try { tricks.tick(p, da, idle); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: flight trick", e); }
            }
        }
        if (p.isAlive() && !p.isSpectator()) {                    // every tick, not once a second: fighting and noticing you need to be quick
            Allay fa = byId(d);
            if (fa != null && fa.level() == p.level() && !planting.containsKey(p.getUUID()) && !hiding.containsKey(fa.getUUID())) {
                if (arms.busy(fa) || ticks % 4 == 0) {           // looking for a monster 5x a second; once it fights, every tick
                    try { arms.tick(p, fa); } catch (Exception e) { arms.stop(fa); if (ticks % 200 == 0) AllayCompanions.LOG.error("Allay Companions: sword", e); }
                }
                if (p.isShiftKeyDown() && !listening.containsKey(p.getUUID()) && looksAt(p, fa, 0.97)) startListening(p);   // look at it and crouch: it comes to you
            }
        }
        Allay ta = byId(d);
        if (ta == null || !tricks.active(ta))                       // mid-trick it finishes its trick first
            try { listenTick(p, d); } catch (Exception e) { listening.remove(p.getUUID()); }
        if (!second) return;
        if (!p.isAlive() || p.isSpectator()) return;              // dead (respawn screen) or spectating: nothing to do
        recordTrail(p);
        spawnSpirits(p);
        sparkleSpirits(p);
        if (d.bonded && quest.active()) {                         // the canyons come alive for everyone: vultures, the baby on its ledge, the caged allays
            try { quest.wake(p); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: quest", e); }
        }
        if (!d.bonded) {
            if (quest.active()) {
                try { quest.playerSecond(p); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: quest", e); }
                boolean nearSpirit = !p.level().getEntitiesOfClass(Allay.class, p.getBoundingBox().inflate(5), a -> a.entityTags().contains(SPIRIT)).isEmpty();
                if (nearSpirit) quest.gate(p);
            }
            if (!d.bonded) tryBond(p);
            return;
        }
        if (travel.busy(p)) return;                                // through a portal, or out on an errand
        Optional<Allay> oa = companion(p);
        if (oa.isEmpty()) {
            if (d.away) {
                spawn(p); d.away = false; saveData();
                companion(p).ifPresent(a -> run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~ ~ 0.5 0.5 0.5 0.05 30"));
                note(p, "I missed you! Here I am again.");
            } else if (!"stay".equals(d.mode)) {
                // far away (teleport, respawn, other dimension): fly over if it is loaded somewhere, otherwise come back fresh
                Allay far = findAnywhere(p);
                if (far != null) {
                    far.teleportTo((net.minecraft.server.level.ServerLevel) p.level(), p.getX(), p.getY() + 1.1, p.getZ(), java.util.Set.of(), far.getYRot(), far.getXRot(), true);
                    companion(p).ifPresent(al -> safeTp(al, p.getX() + 1, p.getY() + 1.5, p.getZ() + 1, p));
                }
                else spawn(p);
                companion(p).ifPresent(a -> run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~ ~ 0.5 0.5 0.5 0.05 20"));
                if (far == null) note(p, "There you are! I lost you for a moment.");
            }
            return;
        }
        Allay a = oa.get();
        if (a.hasCustomName() && d.name != null && !a.getCustomName().getString().equals(d.name)
                && !a.getCustomName().getString().equals("Allay")) {           // renamed with a name tag
            d.name = a.getCustomName().getString(); d.awaitingName = false; saveData();
        }
        if (d.color != null) {
            float[] c = COLORS.get(d.color);
            run(String.format(Locale.ROOT, "execute at %s run particle minecraft:dust{color:[%.2f,%.2f,%.2f],scale:0.8} ~ ~0.35 ~ 0.25 0.2 0.25 0 3",
                    a.getStringUUID(), c[0], c[1], c[2]));
        }
        if (hiding.containsKey(a.getUUID())) { hide(p, a); return; }
        if (planting.containsKey(p.getUUID())) return;   // busy planting: it flies its own route
        if (a.isNoAi() && !("stay".equals(d.mode) && d.stayAt != null) && !travel.droneWanted(p, a) && !tricks.active(a) && !arms.busy(a)) a.setNoAi(false);   // e.g. left over from a restart while hiding
        if (a.isInvulnerable()) a.setPermanentlyInvulnerable(false); // companions from older versions
        absorb(p, a);
        arms.sync(p, a);
        double lim = travel.droneWanted(p, a) ? 64 : cfg.followDistance;
        if (!"stay".equals(d.mode) && a.distanceToSqr(p) > lim * lim) {
            safeTp(a, p.getX() + 1, p.getY() + 1.5, p.getZ() + 1, p);
        }
        unstick(a, p);
        if (!arms.busy(a)) { defend(p, a); if (isPipBow(a.getMainHandItem())) arms.fightOn(p, a); }   // shooting: its shield comes out too                     // its sword in a fight; else its bow, only for itself
        if (d.autoLight && !planting.containsKey(p.getUUID()) && cfg.allowTorches) autoLightStep(p);
        if (!planting.containsKey(p.getUUID())) autoSortStep(p);
        if (cfg.dangerWarnings && System.currentTimeMillis() - lastWarn.getOrDefault(p.getUUID(), 0L) > 90_000) danger(p);
    }

    void sparkleSpirits(ServerPlayer p) {
        for (String t : new String[]{SPIRIT, LEGACY[1]})
            run(at(p) + " as @e[type=minecraft:allay,tag=" + t + ",distance=..96] at @s run particle minecraft:end_rod ~ ~0.4 ~ 0.4 0.4 0.4 0.01 2 force");
    }

    void tryBond(ServerPlayer p) {
        if (quest != null && quest.active() && pd(p).quest < 4) return;
        List<Allay> near = p.level().getEntitiesOfClass(Allay.class, p.getBoundingBox().inflate(cfg.bondRadius), this::bondable);
        for (Allay a : near) {
            Optional<UUID> liked = a.getBrain().getMemory(MemoryModuleType.LIKED_PLAYER);
            if (liked.isPresent() && liked.get().equals(p.getUUID())) { bond(p, a); return; }
        }
    }

    /** A wild or spirit allay that is nobody's companion yet. */
    boolean bondable(Allay a) { return a.isAlive() && !a.entityTags().contains(TAG) && !a.entityTags().contains(LEGACY[0]); }

    /** Right-clicking a free allay with an item in hand befriends it directly (does not depend on the vanilla 'liked player' memory). */
    public void onGive(ServerPlayer p, Allay a) {
        if (pd(p).bonded || !bondable(a)) return;
        if (quest != null && quest.gate(p)) return;           // first the Wizard of the Gorge
        server.execute(() -> { if (!pd(p).bonded && bondable(a)) bond(p, a); });
    }

    void bond(ServerPlayer p, Allay a) {
        if (a.entityTags().contains(SPIRIT) || a.entityTags().contains(LEGACY[1])) markSpiritUsed(a);
        a.removeTag(SPIRIT); a.removeTag(LEGACY[1]);
        a.addTag(TAG); a.addTag(tag(p));
        a.setNoAi(false); a.setPermanentlyInvulnerable(false); a.setPersistenceRequired(); a.setCustomNameVisible(true);
        a.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, p.getUUID());
        PlayerData d = pd(p);
        d.bonded = true; d.away = false; d.awaitingName = true; d.name = null; d.allay = a.getStringUUID(); saveData();
        applyColor(p);
        run("execute at " + a.getStringUUID() + " run particle minecraft:heart ~ ~0.6 ~ 0.4 0.3 0.4 0 8");
        AllayCompanions.LOG.info("Allay Companions: {} befriended an allay", p.getName().getString());
        say(p, "You found me! I'll stay with you now. I don't have a name yet... what will you call me? Type one word in chat.");
        run("title " + n(p) + " times 10 80 20");
        run("title " + n(p) + " subtitle {\"text\":\"type one word in chat\",\"color\":\"gray\"}");
        run("title " + n(p) + " title {\"text\":\"Name your allay\",\"color\":\"aqua\"}");
    }

    /** Naming: greetings and sentences are not names; a name is confirmed with yes/no first. */
    final Map<UUID, String> pendingName = new HashMap<>();
    final Map<UUID, Long> nameNag = new HashMap<>();
    static final Pattern NOT_A_NAME = Pattern.compile("(?i)^(hi|hii+|hey|hello|hallo|hoi|heey|yo|sup|ok|okay|oke|yes|no|ja|nee|what|wat|why|how|huh|hm+|lol|thanks|thx|bedankt|dank|cool|nice|wow|help|allay|name|naam|you|jij|me|ik|hello there|good|goed)[.!?]*$");
    static final Pattern YES = Pattern.compile("(?i)^(yes|yess|yep|yeah|ja|jep|jazeker|ok|oke|okay|sure|y|j|klopt|correct|precies)[.!]*$");
    static final Pattern NO = Pattern.compile("(?i)^(no|nope|nee|neen|n|nah)[.!]*$");
    void naming(ServerPlayer p, String text) {
        String t = text.trim();
        String pend = pendingName.get(p.getUUID());
        if (pend != null && YES.matcher(t).matches()) { pendingName.remove(p.getUUID()); rename(p, pend); return; }
        if (pend != null && NO.matcher(t).matches()) { pendingName.remove(p.getUUID()); say(p, "Okay! Then what will you call me? Just one word."); return; }
        String cand = null;
        Matcher rn = RENAME_Q.matcher(t);
        if (rn.find()) cand = rn.group(1);
        else if (t.matches("[A-Za-z0-9_-]{2,16}[.!]*") && !NOT_A_NAME.matcher(t).matches()) cand = t.replaceAll("[.!]+$", "");
        if (cand == null) {
            long now = System.currentTimeMillis();
            if (now - nameNag.getOrDefault(p.getUUID(), 0L) > 8000) { nameNag.put(p.getUUID(), now);
                say(p, NOT_A_NAME.matcher(t).matches() && !YES.matcher(t).matches() && !NO.matcher(t).matches()
                        ? "Hi! But I still don't have a name... type just one word, like Lumi or Pip."
                        : "I don't have a name yet! Type just one word, like Lumi or Pip."); }
            return;
        }
        pendingName.put(p.getUUID(), cand);
        say(p, cand + "? Is that my name? Type yes or no.");
    }

    /** The spawn egg: an allay comes out; it becomes your companion if you have none (no quest), else it is a free allay to befriend. */
    public void hatch(ServerPlayer p, BlockPos at) {
        var lv = (net.minecraft.server.level.ServerLevel) p.level();
        Allay a = net.minecraft.world.entity.EntityTypes.ALLAY.create(lv, net.minecraft.world.entity.EntitySpawnReason.SPAWN_ITEM_USE);
        if (a == null) return;
        a.snapTo(at.getX() + 0.5, at.getY() + 0.2, at.getZ() + 0.5, p.getYRot() + 180, 0);
        lv.addFreshEntity(a);
        run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~0.5 ~ 0.3 0.3 0.3 0.02 12");
        if (!pd(p).bonded) { if (quest != null) { PlayerData d = pd(p); if (d.quest < 4) d.quest = 4; } bond(p, a); }
    }

    void danger(ServerPlayer p) {
        List<Monster> m = p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(18), x -> x.isAlive() && p.hasLineOfSight(x));
        boolean close = m.stream().anyMatch(x -> x.distanceToSqr(p) < 8 * 8);
        if (m.size() >= 2 || close) {
            lastWarn.put(p.getUUID(), System.currentTimeMillis());
            boolean creeper = !p.level().getEntitiesOfClass(Creeper.class, p.getBoundingBox().inflate(12)).isEmpty();
            note(p, creeper ? "Creeper close by! Watch your back!" : (m.size() == 1 ? "Careful, a " + m.get(0).getType().getDescription().getString().toLowerCase(Locale.ROOT) + " is right next to you!" : "Careful, " + m.size() + " monsters around you!"));
        }
    }

    // ------------------------------------------------------------------ bag
    void absorb(ServerPlayer p, Allay a) {
        ItemStack s = a.getInventory().getItem(0);
        if (s.isEmpty() || isPipBow(s)) return;
        ItemStack rest = bag(p).addItem(s.copy());
        a.getInventory().setItem(0, rest);
        if (!rest.isEmpty() && System.currentTimeMillis() - lastWarn.getOrDefault(new UUID(0, p.getUUID().hashCode()), 0L) > 120_000) {
            lastWarn.put(new UUID(0, p.getUUID().hashCode()), System.currentTimeMillis());
            say(p, "My bag is full! I'll hand things to you instead.");
        }
    }

    final Map<UUID, Long> lastBagOpen = new HashMap<>();
    public void openBag(ServerPlayer p) {
        lastBagOpen.put(p.getUUID(), System.currentTimeMillis());
        PlayerData d = pd(p);
        if (!d.bonded) { p.sendSystemMessage(Component.literal("You have no allay companion yet.")); return; }
        SimpleContainer c = bag(p);
        String title = (d.name == null ? "Allay" : d.name) + "'s bag";
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> arms.bagMenu(id, inv, c), Component.literal(title)));
    }

    /** the running instance, for the swap-key mixin */
    public static volatile Companions live;

    /** Crouch and press your swap-hands key (F): its gear window opens (your hands stay as they were). */
    public boolean swapKey(ServerPlayer p) {
        if (!p.isShiftKeyDown() || !pd(p).bonded || companion(p).isEmpty()) return false;
        openGear(p);
        p.inventoryMenu.sendAllDataToRemote();                       // your game may have swapped your hands already: put them right
        return true;
    }

    /** Its sword, shield and bow in a window of their own. */
    public void openGear(ServerPlayer p) {
        PlayerData d = pd(p);
        if (!d.bonded) { p.sendSystemMessage(Component.literal("You have no allay companion yet.")); return; }
        SimpleContainer g = arms.gear(p);
        String title = (d.name == null ? "Allay" : d.name) + "'s sword, shield and bow";
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> arms.gearMenu(id, inv, g), Component.literal(title)));
    }

    int count(SimpleContainer c, net.minecraft.world.item.Item item) {
        int n = 0; for (int i = 0; i < c.getContainerSize(); i++) if (c.getItem(i).is(item)) n += c.getItem(i).getCount(); return n;
    }
    int countPlayer(ServerPlayer p, net.minecraft.world.item.Item item) {
        int n = 0; for (int i = 0; i < p.getInventory().getContainerSize(); i++) if (p.getInventory().getItem(i).is(item)) n += p.getInventory().getItem(i).getCount(); return n;
    }
    int take(net.minecraft.world.Container c, net.minecraft.world.item.Item item, int n) {
        int t = 0;
        for (int i = c.getContainerSize() - 1; i >= 0 && t < n; i--) {
            ItemStack s = c.getItem(i);
            if (s.is(item)) { int k = Math.min(s.getCount(), n - t); s.shrink(k); t += k; }
        }
        c.setChanged();
        return t;
    }

    // ------------------------------------------------------------------ talking
    static final Pattern TRICK_Q = Pattern.compile("\\b(tricks?|trucj\\w*|kunstje\\w*|looping|salto|spiraal|spiral|figure.?eight|achtje|loop the loop)\\b");
    static final Pattern BAG_Q = Pattern.compile("\\b(bag|backpack|inventory|tas|rugzak|inventaris|open)\\b");
    static final Pattern RENAME_Q = Pattern.compile("(?i)(?:\\bname to|call you|your name is|your new name is|you are called|you're called|rename you(?:rself)?(?: to)?|rename to|name you|"
            + "noem (?:je|jou)(?:zelf)?(?: voortaan| nu)?|je heet(?: voortaan| nu)?|jouw naam is|je naam is|naam (?:naar|in)|heet voortaan)\\s+([A-Za-z0-9_-]{2,16})");
    static final Pattern GUIDE_Q = Pattern.compile("\\b(take|show|bring|guide|lead|go|way|back|breng|naar|toon|wijs|terug)\\b");
    static final Pattern DUTCH_Q = Pattern.compile("\\b(ik|je|jij|een|het|de|maak|zoek|waar|hoe|wat|naar|kun|kan|graag|alsjeblieft)\\b");
    static final Pattern STAY_Q = Pattern.compile("\\b(stay|wait|don'?t follow|dont follow|do not follow|stop following|blijf|wacht|niet volgen)\\b");
    static final Pattern FOLLOW_Q = Pattern.compile("\\b(follow me|follow|come with me|come here|come|volg|kom hier|kom mee|kom)\\b");
    static final Pattern LIGHT_Q = Pattern.compile("\\b(light|lights|verlicht|licht)\\b.*\\b(area|place|here|up|surroundings|around|hier|plek|omgeving|op)\\b|\\blight (it )?up\\b|\\bverlicht\\b");
    static final Pattern PATH_Q = Pattern.compile("(torch|torches|fakkel|fakkels).{0,15}\\b(path|pad|route|trail|weg)\\b|\\b(path|pad|route|trail)\\b.{0,12}(torch|fakkel)|fakkelpad|torch ?path|light \\w{2,4} (way|path) (home|back|to)|verlicht de weg (naar|terug)");
    static final Pattern PATH_TO = Pattern.compile("\\b(?:to|towards|toward|naar|back to|terug naar)\\s+(?:my |mijn |the |de |het |our |ons |onze )?([a-z0-9_]+)");
    static final Pattern ERRAND_FETCH_Q = Pattern.compile("\\b(?:get|fetch|bring|grab|haal|breng|pak)\\b(?: me| mij| us| ons)?\\s+(?:(\\d+|a stack of|a stack|some|wat|een stapel)\\s+)?([a-z][a-z _]{1,30}?)\\s+(?:from|uit|van)\\s+(?:the |de |het |our |onze )?(?:chest ?room|kistenkamer|kisten ?kamer|storage|opslag)");
    static final Pattern ERRAND_BRING_Q = Pattern.compile("\\b(?:bring|take|carry|put|store|breng|doe|zet|stop)\\b(?!\\s+(?:me|us|mij|ons)\\b).{0,30}\\b(?:to|in|into|naar|in de)\\s+(?:the |de |het |our |onze )?(?:chest ?room|kistenkamer|kisten ?kamer|storage|opslag)");
    static final Pattern HELP_Q = Pattern.compile("^(help|hulp|help me\\?|commands|commando'?s)\\W*$|what can you do|what do you do|how do i (use|talk to) you|wat kun je|wat kan je|wat doe je allemaal|welke commando");
    static final Pattern STRIP_Q = Pattern.compile("strip.?min|right side|rechterkant|rechter kant|aan de rechts|on my right");
    static final Pattern REMEMBER_Q = Pattern.compile("^(?:this is|this place is|here is|dit is|hier is)\\s+(?:(?:the|my|our|de|het|mijn|onze|ons)\\s+([a-z][a-z0-9 _']{1,23}?)|(home|thuis|huis|base|basis))[.!]*$|remember (?:this|here)(?: place)? as (?:the |my |our |de |het |mijn )?([a-z][a-z0-9 _']{1,23})");
    static final Pattern GIVE_Q = Pattern.compile("(?:give|hand)(?: me)?(?: back)? (?:my|mijn) ([a-z_ ]{3,20}?)(?: back)?[.!?]*$|(?:give|hand)(?: me)? (?:the |my )?([a-z_ ]{3,20}?) back[.!?]*$|geef (?:me )?(?:mijn |de |het )?([a-z_ ]{3,20}?) terug");
    static final Pattern GO_HOME_Q = Pattern.compile("\\b(go|fly|head|ga|vlieg)\\b.{0,12}\\b(home|huis|thuis)\\b|\\bgo (rest|sleep)\\b|ga (rusten|slapen)");
    static final Pattern GUIDE_ME_Q = Pattern.compile("\\b(me|us|mij|ons|take|bring|breng|show|toon|lead|guide|way)\\b");
    static final Pattern ORE_LEVEL_Q = Pattern.compile("\\b(level|levels|layer|height|depth|how deep|niveau|laag|hoogte|hoe diep)\\b|\\bwhat y\\b|\\bwelke y\\b");
    static final Pattern SORT_Q = Pattern.compile("\\b(sort|sorteer|sorteren|put (it|them|things|everything|your stuff|my stuff|the items) away|opruimen in de kisten|berg (alles |het )?op)\\b");
    static final Pattern TIDY_Q = Pattern.compile("\\b(tidy|organi[sz]e|clean up|reorgani[sz]e|ruim (de kisten |de kamer |alles )?op|opruimen)\\b");
    static final Pattern AUTO_LIGHT_Q = Pattern.compile("light (my|the) way|auto.?torch|auto.?light|torches automatically|verlicht (mijn|de) (weg|pad)|automatisch fakkels");
    static final Pattern OFF_Q = Pattern.compile("\\b(off|stop|no more|uit|niet meer)\\b");
    static final Pattern CHOP_Q = Pattern.compile("\\b(chop|cut down|cut|fell|hak|kap)\\b.*\\b(tree|trees|wood|log|logs|boom|bomen|hout)\\b|\\b(lumberjack|houthakken)\\b");
    static final Pattern DEPOSIT_Q = Pattern.compile("\\b(put|empty|store|deposit|dump|unload|leeg|doe|stop|stoppen|opbergen|zet|leg)\\b.*\\b(chest|barrel|kist|ton)\\b");
    static final Pattern ONE_TORCH = Pattern.compile("\\b(a|one|1|een|één) (torch|fakkel)\\b");
    static final Pattern RECIPE_Q = Pattern.compile("\\b(make|craft|crafting|recipe|maak|maken|recept|bouw)\\b");

    static final Pattern NOT_RECIPE = Pattern.compile("\\b(yourself|jezelf|itself|it|het|prettier|mooier|pretty|mooi|color|colour|kleur|light|licht)\\b");

    public void onChat(ServerPlayer p, String text) {
        PlayerData d = pd(p);
        text = text.trim().replaceFirst("^@\\s+", "@");
        String low = text.toLowerCase(Locale.ROOT).trim();
        if (low.startsWith("allay name ")) { rename(p, text.trim().substring(11)); return; }
        if (d.bonded && d.awaitingName && d.name == null) {
            if (text.trim().split("\\s+").length <= 6) { naming(p, text); return; }
        }
        if (d.name == null) return;
        String nm = d.name.toLowerCase(Locale.ROOT);
        String body = bodyFor(nm, text);
        if (body == null) return;
        if (body.isEmpty()) body = "hi";
        startListening(p);                                     // spoken to: first it comes to hover in front of you
        String lb = body.toLowerCase(Locale.ROOT);
        // renaming in normal words ("I want to call you Vince", "je heet voortaan Lumi")
        java.util.regex.Matcher rn = RENAME_Q.matcher(body);
        if (rn.find()) { String nn = rn.group(1); listenThen(p, () -> rename(p, nn)); return; }
        // stay / follow / light the area: clear commands are handled directly (the small model mixes them up)
        if (STAY_Q.matcher(lb).find()) {
            String place = null;
            for (String w : lb.split("[^a-z0-9_]+")) {
                String hit = d.places.keySet().stream().filter(k -> near(w, k)).findFirst().orElse(null);
                if (hit != null) { place = hit; break; }
                if ((near(w, "home") || w.equals("thuis") || w.equals("huis")) && !d.places.containsKey("home")) {
                    listenThen(p, () -> say(p, "You haven't shown me where home is yet. Stand there and say \"" + d.name + ", this is home\"."));
                    return;
                }
            }
            final String pl = place;
            listenThen(p, () -> stayAt(p, pl));
            return;
        }
        if (HELP_Q.matcher(lb).find()) { later.add(() -> giveHelpBook(p)); return; }
        if (STRIP_Q.matcher(lb).find()) { listenThen(p, () -> { pd(p).autoLight = true; saveData();
            say(p, "Got it! While you strip mine I put a torch on the wall to your right about every 10 blocks, so on the way back they're on your left."); }); return; }
        // hauling: "bring rotten flesh from the mob farm to the church", "fill this chest with bones from the farm"
        Object[] hl = parseHaul(p, lb);
        if (hl != null) { listenThen(p, () -> travel.startHaul(p, (String) hl[0], (Object[]) hl[1], (Object[]) hl[2], (BlockPos) hl[3], (String) hl[4])); return; }
        Matcher ef = ERRAND_FETCH_Q.matcher(lb);
        if (ef.find()) {
            String cnt = ef.group(1) == null ? "" : ef.group(1);
            int n = cnt.matches("\\d+") ? Integer.parseInt(cnt) : cnt.contains("stack") || cnt.contains("stapel") ? 64 : cnt.isEmpty() ? 0 : 16;
            String what = ef.group(2).trim().replaceAll("^(some|of|wat|the|de|het|a|an|een)\\s+", "");
            listenThen(p, () -> travel.startErrand(p, "fetch", what, n)); return;
        }
        if (ERRAND_BRING_Q.matcher(lb).find()) { listenThen(p, () -> travel.startErrand(p, "bring", "", 0)); return; }
        Matcher rm = REMEMBER_Q.matcher(lb);
        if (rm.find()) { String nm2 = (rm.group(1) != null ? rm.group(1) : rm.group(2) != null ? (rm.group(2).matches("thuis|huis") ? "home" : rm.group(2)) : rm.group(3)).trim(); later.add(() -> act(p, actObj("remember_place", "name", nm2))); return; }
        Matcher gb = GIVE_Q.matcher(lb);
        if (gb.find()) { String what = (gb.group(1) != null ? gb.group(1) : gb.group(2) != null ? gb.group(2) : gb.group(3)).trim(); later.add(() -> giveBack(p, what)); return; }
        if (GO_HOME_Q.matcher(lb).find() && !GUIDE_ME_Q.matcher(lb).find()) {
            String home = d.places.keySet().stream().filter(k -> HOME_WORD.matcher(k.toLowerCase(Locale.ROOT)).find()).findFirst().orElse(null);
            listenThen(p, () -> { if (home == null) say(p, "I don't know where home is yet. Stand there and say: this is home.");
                              else { stayAt(p, home); say(p, "Okay, I'm flying home to rest. Say \"" + d.name + ", come\" when you need me!"); } });
            return;
        }
        String ore = oreIn(lb);
        Object[] lo = lastOre.get(p.getUUID());
        if (ore == null && lo != null && System.currentTimeMillis() - (long) lo[1] < 180_000 && ORE_LEVEL_Q.matcher(lb).find()) ore = (String) lo[0];   // "what level would that be?"
        if (ore != null) {
            String o = ore; lastOre.put(p.getUUID(), new Object[]{o, System.currentTimeMillis()});
            later.add(() -> say(p, oreAnswer(o, p.getBlockY()), true)); return;
        }
        if (PATH_Q.matcher(lb).find()) {
            Matcher m = PATH_TO.matcher(lb); String w = m.find() ? m.group(1) : "home";
            listenThen(p, () -> torchPath(p, w)); return;
        }
        if (AUTO_LIGHT_Q.matcher(lb).find()) { boolean off = OFF_Q.matcher(lb).find(); listenThen(p, () -> setAutoLight(p, !off)); return; }
        if (tidyAsked.containsKey(p.getUUID()) && System.currentTimeMillis() - tidyAsked.get(p.getUUID()) < 90_000) {
            if (YES_Q.matcher(lb).find()) { tidyAsked.remove(p.getUUID()); listenThen(p, () -> tidyRoom(p)); return; }
            if (NO_Q.matcher(lb).find()) { tidyAsked.remove(p.getUUID()); listenThen(p, () -> say(p, "Okay, I'll leave everything where it is.")); return; }
        }
        if (TIDY_Q.matcher(lb).find()) { listenThen(p, () -> askTidy(p)); return; }
        if (SORT_Q.matcher(lb).find()) { listenThen(p, () -> sortBag(p, false)); return; }
        if (CHOP_Q.matcher(lb).find()) { listenThen(p, () -> chopTree(p)); return; }
        if (DEPOSIT_Q.matcher(lb).find()) { listenThen(p, () -> depositBag(p)); return; }
        if (FOLLOW_Q.matcher(lb).find()) { later.add(() -> { setMode(p, "follow"); startListening(p); }); return; }   // and then it comes to hover in front of you
        if (LIGHT_Q.matcher(lb).find() && !ONE_TORCH.matcher(lb).find()) { listenThen(p, () -> act(p, actObj("light_area", "x", "1"))); return; }
        // places: tolerate typos ("hiome") and say so when a place was never saved instead of searching the world
        if (GUIDE_Q.matcher(lb).find()) {
            String multi = d.places.keySet().stream().filter(k -> k.contains(" ") && lb.contains(k.toLowerCase(Locale.ROOT))).findFirst().orElse(null);
            if (multi != null) { listenThen(p, () -> act(p, actObj("guide", "place", multi))); return; }
            for (String w : lb.split("[^a-z0-9_]+")) {
                String place = d.places.keySet().stream().filter(k -> near(w, k)).findFirst().orElse(null);
                if (place != null) { listenThen(p, () -> act(p, actObj("guide", "place", place))); return; }
                if (near(w, "home") || w.equals("thuis") || w.equals("huis")) {
                    listenThen(p, () -> say(p, "You haven't shown me where home is yet. Stand there and say \"" + d.name + ", remember this as home\"."));
                    return;
                }
            }
        }
        String sys = String.format(Brain.SYSTEM, d.name, n(p), String.join(", ", STRUCTS.keySet()), String.join(", ", BIOMES.keySet()), context(p));
        String facts = kb.lookup(body);
        if (!facts.isEmpty() && RECIPE_Q.matcher(body.toLowerCase(Locale.ROOT)).find() && !NOT_RECIPE.matcher(body.toLowerCase(Locale.ROOT)).find()) {
            // recipe questions are answered straight from the game data, so the answer is always right
            String line = facts.substring(facts.indexOf("- ") + 2).split("\n")[0];
            int c = line.indexOf(": ");
            String ans = "To make " + line.substring(0, c) + ": " + line.substring(c + 2) + ".";
            later.add(() -> say(p, ans, true));          // next tick, so it shows after the player's own chat line
            return;
        }
        if (!facts.isEmpty()) sys += "\n" + facts;
        List<JsonObject> h = history.computeIfAbsent(p.getUUID(), k -> new ArrayList<>());
        List<JsonObject> recent = new ArrayList<>(h.subList(Math.max(0, h.size() - 6), h.size()));
        final String q = body;
        final String recipeHint = facts;
        Brain.ask(cfg, sys, recent, q).thenApply(res -> {
            if (res.has("recipe") && !recipeHint.isEmpty())      // rules mode: answer straight from the game's recipe data
                res.addProperty("say", recipeHint.substring(recipeHint.indexOf("- ") + 2).split("\n")[0]);
            return res;
        }).thenAccept(res -> server.execute(() -> {
            h.add(Brain.msg("user", q)); h.add(Brain.msg("assistant", res.toString()));
            if (res.has("say")) {
                say(p, truncate(noForeignScript(res.get("say").getAsString(), lb), 300), true);
            }
            if (res.has("actions") && res.get("actions").isJsonArray()) {
                int k = 0;
                for (JsonElement e : res.getAsJsonArray("actions")) {
                    if (k++ >= 3) break;
                    JsonObject ao = e.getAsJsonObject();
                    // the model sometimes adds open_bag on its own; only open the GUI when the player asked about the bag
                    if (ao.has("type") && "open_bag".equals(ao.get("type").getAsString()) && !BAG_Q.matcher(q.toLowerCase(Locale.ROOT)).find()) continue;
                    if (ao.has("type") && "light_area".equals(ao.get("type").getAsString()) && ONE_TORCH.matcher(q.toLowerCase(Locale.ROOT)).find())
                        ao.addProperty("type", "torch");   // "a torch here" means one torch, not the whole area
                    try { act(p, ao); } catch (Exception ex) { AllayCompanions.LOG.warn("action failed {}", e, ex); }
                }
            }
            boolean tricked = res.has("actions") && res.get("actions").isJsonArray() && res.getAsJsonArray("actions").asList().stream()
                    .anyMatch(e -> e.isJsonObject() && e.getAsJsonObject().has("type") && "trick".equals(e.getAsJsonObject().get("type").getAsString()));
            if (!tricked && TRICK_Q.matcher(q.toLowerCase(Locale.ROOT)).find()) doTrick(p, q);   // "do a trick": it asked for one, so it flies one
            // the small model sometimes says "pink it is!" but forgets the colour action: the player named one colour and it agreed
            boolean coloured = res.has("actions") && res.get("actions").isJsonArray() && res.getAsJsonArray("actions").asList().stream()
                    .anyMatch(e -> e.isJsonObject() && e.getAsJsonObject().has("type") && "color".equals(e.getAsJsonObject().get("type").getAsString()));
            if (!coloured && res.has("say")) {
                String sayL = res.get("say").getAsString().toLowerCase(Locale.ROOT);
                java.util.Set<String> named = new java.util.LinkedHashSet<>();
                String hit = null;
                for (String w : q.toLowerCase(Locale.ROOT).split("[^\\p{L}_]+")) {
                    String c0 = COLORS.containsKey(w) ? w : COLOR_WORDS.get(w);
                    if (c0 != null) { named.add(c0); if (sayL.contains(w)) hit = w; }
                }
                if (named.size() == 1 && hit != null) setColor(p, hit);
            }
        }));
    }

    /** The small local model sometimes drifts into Chinese: never show that to the player. */
    static String noForeignScript(String sy, String question) {
        if (sy.codePoints().anyMatch(cp -> (cp >= 0x3040 && cp <= 0x30ff) || (cp >= 0x3400 && cp <= 0x9fff) || (cp >= 0xac00 && cp <= 0xd7af)))
            return DUTCH_Q.matcher(question).find() ? "Komt eraan!" : "On it!";
        return sy;
    }

    /** Same word allowing one typo (for words of 4+ letters). */
    static boolean near(String a, String b) {
        if (a.equals(b)) return true;
        if (a.length() < 4 || b.length() < 4 || Math.abs(a.length() - b.length()) > 1) return false;
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++)
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()] <= 1;
    }

    static JsonObject actObj(String type, String k, String v) { JsonObject o = new JsonObject(); o.addProperty("type", type); o.addProperty(k, v); return o; }

    static String truncate(String s, int n) { return s.length() > n ? s.substring(0, n) : s; }

    String context(ServerPlayer p) {
        PlayerData d = pd(p);
        long t = p.level().getOverworldClockTime() % 24000;
        String tod = (t >= 13000 && t <= 23000) ? "night" : "day";
        int mobs = p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(24)).size();
        SimpleContainer b = bag(p);
        int used = 0; for (int i = 0; i < b.getContainerSize(); i++) if (!b.getItem(i).isEmpty()) used++;
        return String.format(Locale.ROOT, "- player position: [%d, %d, %d] in %s%n- health %.0f/20, food %d/20%n- time: %s%n"
                        + "- monsters within 24 blocks: %d%n- torches: %d in player inventory, %d in your bag%n- your bag: %d/%d slots used%n"
                        + "- saved places: %s%n- your mode: %s%n- biome: %s, weather: %s%n- player holds: %s",
                p.getBlockX(), p.getBlockY(), p.getBlockZ(), p.level().dimension().identifier().getPath(),
                p.getHealth(), p.getFoodData().getFoodLevel(), tod, mobs, countPlayer(p, Items.TORCH), count(b, Items.TORCH),
                used, b.getContainerSize(), d.places.isEmpty() ? "none" : gson.toJson(d.places), d.mode,
                p.level().getBiome(p.blockPosition()).getRegisteredName(),
                p.level().isThundering() ? "thunderstorm" : p.level().isRaining() ? "rain" : "clear",
                p.getMainHandItem().isEmpty() ? "nothing" : p.getMainHandItem().getCount() + " " + p.getMainHandItem().getHoverName().getString());
    }

    // ------------------------------------------------------------------ actions
    public void act(ServerPlayer p, JsonObject a) {
        PlayerData d = pd(p);
        String t = a.has("type") ? a.get("type").getAsString() : "";
        if (java.util.Set.of("stay", "guide", "locate_structure", "locate_biome", "torch", "light_area", "fetch", "beautify", "chop_tree", "torch_path",
                "deposit_bag", "sort_bag", "tidy_chests").contains(t)) endListening(p);   // it has to fly off for this: stop hovering, go and do it
        switch (t) {
            case "follow", "stay", "come" -> {
                d.mode = t.equals("stay") ? "stay" : "follow"; saveData();
                if (t.equals("come")) companion(p).ifPresent(al -> safeTp(al, p.getX() + 1, p.getY() + 1.5, p.getZ() + 1, p));
            }
            case "remember_place" -> {
                String nm = str(a, "name", "place");
                d.places.put(truncate(nm, 24), new int[]{p.getBlockX(), p.getBlockY(), p.getBlockZ()});
                d.placeDims.put(truncate(nm, 24), p.level().dimension().identifier().toString()); saveData();
                say(p, "Saved \"" + nm + "\" at " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ() + ".");
            }
            case "forget_place" -> { d.places.remove(str(a, "name", "")); saveData(); }
            case "list_places" -> listPlaces(p);
            case "guide" -> {
                String place = str(a, "place", null);
                if (place != null && d.places.containsKey(place)) {
                    int[] v = d.places.get(place);
                    net.minecraft.server.level.ServerLevel tl = levelOf(d.placeDims.getOrDefault(place, "minecraft:overworld"));
                    guideTo(p, tl == null ? (net.minecraft.server.level.ServerLevel) p.level() : tl, new net.minecraft.world.phys.Vec3(v[0] + .5, v[1], v[2] + .5), place);
                } else if (a.has("x") && a.has("z")) {
                    startGuide(p, a.get("x").getAsInt(), a.get("z").getAsInt(), a.get("x").getAsInt() + " " + a.get("z").getAsInt());
                } else say(p, "I don't know that place yet.");
            }
            case "stop_guide" -> { guides.remove(p.getUUID()); if (planting.containsKey(p.getUUID())) companion(p).ifPresent(ca -> endPlanting(p, ca, false)); }
            case "locate_structure", "locate_biome" -> { if (cfg.allowLocate) locate(p, t.equals("locate_structure"), str(a, "what", "")); }
            case "torch" -> { if (cfg.allowTorches) placeTorches(p, 1); }
            case "light_area" -> { if (cfg.allowTorches) placeTorches(p, 8); }
            case "fetch" -> { if (cfg.allowFetch) fetch(p, str(a, "item", "")); }
            case "beautify" -> {
                if (cfg.allowBeautify) beautify(p, str(a, "style", "mixed"), Math.max(4, Math.min(14, a.has("radius") ? a.get("radius").getAsInt() : 8)));
            }
            case "open_bag" -> openBag(p);
            case "chop_tree" -> chopTree(p);
            case "torch_path" -> torchPath(p, str(a, "place", "home"));
            case "deposit_bag" -> depositBag(p);
            case "sort_bag" -> sortBag(p, false);
            case "tidy_chests" -> askTidy(p);
            case "give_back" -> giveBack(p, str(a, "item", "*"));
            case "auto_light" -> setAutoLight(p, !a.has("on") || a.get("on").getAsBoolean());
            case "bag_contents" -> bagContents(p);
            case "color" -> setColor(p, str(a, "color", "none"));
            case "trick" -> doTrick(p, str(a, "asked", null));
            default -> { }
        }
    }

    static String str(JsonObject a, String k, String def) { return a.has(k) && !a.get(k).isJsonNull() ? a.get(k).getAsString() : def; }

    public void status(ServerPlayer p) {
        PlayerData d = pd(p);
        if (!d.bonded) { p.sendSystemMessage(Component.literal("You have no allay companion yet. " + cfg.hintText)); return; }
        SimpleContainer b = bag(p);
        int used = 0; for (int i = 0; i < b.getContainerSize(); i++) if (!b.getItem(i).isEmpty()) used++;
        p.sendSystemMessage(Component.literal("Your companion: " + (d.name == null ? "(no name yet)" : d.name) + ", colour " + (d.color == null ? "none" : d.color)
                + ", bag " + used + "/" + b.getContainerSize() + ", " + d.places.size() + " saved places, mode " + d.mode
                + ". Talk to it by starting a chat message with its name."));
    }

    public void rename(ServerPlayer p, String raw) {
        PlayerData d = pd(p);
        if (!d.bonded) { p.sendSystemMessage(Component.literal("You have no allay companion yet.")); return; }
        String nm = raw.replaceAll("[^A-Za-z0-9 _\\-]", "").trim();
        if (nm.isEmpty()) return;
        nm = truncate(nm, 16);
        d.name = nm; d.awaitingName = false; saveData();
        String fnm = nm;
        companion(p).ifPresent(a -> a.setCustomName(Component.literal(fnm)));
        say(p, nm + "! I love it. Talk to me by starting a message with \"" + nm + "\". Try: \"" + nm + ", what can you do?\"");
    }

    public void setMode(ServerPlayer p, String mode) {
        if (mode.equals("stay")) { stayAt(p, null); return; }
        PlayerData d = pd(p);
        d.mode = mode; d.stayAt = null; saveData();
        companion(p).ifPresent(a -> { if (!hiding.containsKey(a.getUUID()) && !planting.containsKey(p.getUUID())) a.setNoAi(false); });
        say(p, "Right behind you!");
    }

    /** Stay mode: waits right here, or flies to a saved place and waits there. */
    void stayAt(ServerPlayer p, String place) {
        PlayerData d = pd(p);
        d.mode = "stay";
        Optional<Allay> oa = companion(p);
        if (place != null && d.places.containsKey(place)) {
            int[] c = d.places.get(place);
            d.stayAt = new double[]{c[0] + 0.5, c[1] + 1.5, c[2] + 0.5};
            say(p, "I'll fly to " + place + " and wait for you there!");
        } else {
            d.stayAt = oa.map(a -> new double[]{a.getX(), a.getY(), a.getZ()}).orElse(new double[]{p.getX(), p.getY() + 1.5, p.getZ()});
            say(p, "I'll wait right here!");
        }
        saveData();
    }

    /** Keeps the companion at its stay spot: flies there smoothly, then hovers. */
    void holdStay(Allay a, PlayerData d) {
        double[] s = d.stayAt;
        double dx = s[0] - a.getX(), dy = s[1] - a.getY(), dz = s[2] - a.getZ(), dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        a.setNoAi(true);
        net.minecraft.server.level.ServerLevel sl = (net.minecraft.server.level.ServerLevel) a.level();
        if (!fits(sl, a, s[0], s[1], s[2])) { net.minecraft.world.phys.Vec3 v = freeSpot(sl, a, s[0], s[1], s[2], null); s[0] = v.x; s[1] = v.y; s[2] = v.z; }
        if (dist > 48) { safeTp(a, s[0], s[1], s[2], null); return; }   // far away (another area): just be there
        if (dist > 0.3) {
            float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
            if (!flyStep(a, s[0], s[1], s[2], Math.min(dist, 0.3), yaw)) {
                if (!fits(sl, a, a.getX(), a.getY(), a.getZ())) safeTp(a, a.getX(), a.getY(), a.getZ(), null);   // inside rock: hop free right here
                else safeTp(a, s[0], s[1], s[2], null);                                                           // boxed in: hop to the spot
            }
            a.setYHeadRot(yaw); a.setYBodyRot(yaw);
        } else if (fits(sl, a, s[0], s[1] + Math.sin(ticks * 0.1) * 0.15, s[2])) a.snapTo(s[0], s[1] + Math.sin(ticks * 0.1) * 0.15, s[2], a.getYRot(), 0);   // gentle hover
    }

    /** A flight trick on request: right away, where there is room for one. */
    public void doTrick(ServerPlayer p, String asked) {
        boolean nl = asked != null && DUTCH_Q.matcher(asked.toLowerCase(Locale.ROOT)).find();
        Allay a = companion(p).orElse(null);
        if (a == null) return;
        if (!colourRig.coloured(a)) { say(p, nl ? "Trucjes kan ik hier niet, sorry!" : "I can't do tricks here, sorry!"); return; }
        if (tricks.active(a)) return;
        listening.remove(p.getUUID()); listenAt.remove(p.getUUID());     // it heard you: off it goes
        if (!tricks.startAsked(p, a)) say(p, nl ? "Hier is te weinig ruimte, zoek wat open lucht voor me!" : "Not enough room here, find me some open sky!");
    }

    public void setColor(ServerPlayer p, String word) {
        PlayerData d = pd(p);
        String w = word.toLowerCase(Locale.ROOT).trim().replace(' ', '_').replace('-', '_');
        AllayCompanions.LOG.info("Allay Companions: colour '{}' for {}", word, p.getName().getString());
        // "rainbow colours", "all the colours", "full colour", "regenboogkleuren": the rainbow
        if (w.matches(".*(rainbow|regenboog|multi_?colou?r|all_(the_)?colou?rs|alle_kleuren|full_colou?r|kleurrijk|colou?rful|bont).*")) w = "rainbow";
        w = w.replaceAll("^(the_|de_|het_|your_|je_|jouw_|my_|mijn_|own_|eigen_)+", "").replaceAll("_?(colou?rs?|kleuren|kleur|ish|achtig)$", "");
        if (w.isEmpty() || Set.of("none", "off", "uit", "normal", "normaal", "geen", "no", "nothing", "remove", "weg", "standard", "standaard", "default", "vanilla",
                "original", "origineel", "oorspronkelijk", "plain", "gewoon", "reset", "own", "eigen", "allay", "back", "terug").contains(w)) { d.color = null; d.body = null; }
        else {
            String dye = Costume.dye(w);
            String c = COLORS.containsKey(w) ? w : COLOR_WORDS.get(w);
            if (c == null && dye != null) c = Map.ofEntries(Map.entry("white", "white"), Map.entry("light_gray", "gray"), Map.entry("gray", "dark_gray"), Map.entry("black", "black"),
                    Map.entry("brown", "gold"), Map.entry("red", "red"), Map.entry("orange", "gold"), Map.entry("yellow", "yellow"), Map.entry("lime", "green"),
                    Map.entry("green", "dark_green"), Map.entry("cyan", "dark_aqua"), Map.entry("light_blue", "aqua"), Map.entry("blue", "blue"),
                    Map.entry("purple", "dark_purple"), Map.entry("magenta", "light_purple"), Map.entry("pink", "light_purple"), Map.entry("rainbow", "light_purple")).get(dye);
            if (c == null) for (String k : COLOR_WORDS.keySet())      // "rosy", "pinky", "groenig": close enough to a word we know
                if (w.length() >= 4 && k.length() >= 4 && (w.startsWith(k.substring(0, k.length() - 1)) || k.startsWith(w.substring(0, w.length() - 1)))) { c = COLOR_WORDS.get(k); break; }
            if (c == null) { say(p, "I don't know the colour " + w + ". Try pink, gold, green, aqua, red, purple..."); return; }
            d.color = c;
            d.body = ColourRig.dyeOf(w, c);
        }
        saveData(); applyColor(p);
    }

    public void listPlaces(ServerPlayer p) {
        Map<String, int[]> pl = pd(p).places;
        if (pl.isEmpty()) { say(p, "No saved places yet."); return; }
        StringBuilder sb = new StringBuilder("Places: ");
        pl.forEach((k, v) -> sb.append(k).append(" (").append(v[0]).append(' ').append(v[2]).append("), "));
        say(p, sb.substring(0, sb.length() - 2));
    }

    void bagContents(ServerPlayer p) {
        SimpleContainer b = bag(p);
        Map<String, Integer> tot = new LinkedHashMap<>(); int used = 0;
        for (int i = 0; i < b.getContainerSize(); i++) {
            ItemStack s = b.getItem(i);
            if (s.isEmpty()) continue;
            used++; tot.merge(s.getHoverName().getString(), s.getCount(), Integer::sum);
        }
        if (tot.isEmpty()) { say(p, "My bag is empty."); return; }
        StringBuilder sb = new StringBuilder("In my bag (" + used + "/" + b.getContainerSize() + "): ");
        tot.forEach((k, v) -> sb.append(v).append(' ').append(k).append(", "));
        say(p, truncate(sb.substring(0, sb.length() - 2), 300));
    }

    // guiding
    net.minecraft.server.level.ServerLevel levelOf(String dim) {
        for (net.minecraft.server.level.ServerLevel l : server.getAllLevels()) if (l.dimension().identifier().toString().equals(dim)) return l;
        return null;
    }
    /** Guide by the fastest route: straight, or to the portal first when the Nether is quicker (or the place is in another dimension). */
    void guideTo(ServerPlayer p, net.minecraft.server.level.ServerLevel tl, net.minecraft.world.phys.Vec3 to, String label) {
        Travel.Route r = travel.plan((net.minecraft.server.level.ServerLevel) p.level(), p.position(), tl, to);
        if (r == null) { say(p, "I can't find a way to " + label + " from here (no portal nearby)."); return; }
        if (r.legs().size() == 1) { guideFinal.remove(p.getUUID()); startGuide(p, to.x, to.z, label); return; }
        guideFinal.put(p.getUUID(), new Object[]{tl, to, label});
        Travel.Leg first = r.legs().get(0);
        startGuide(p, first.to().x, first.to().z, "the portal to " + label);
        say(p, tl == p.level() ? "The fastest way to " + label + " is through the Nether (" + (int) r.cost() + " instead of " + (int) r.direct() + " blocks). Follow me to the portal!"
                : label + " is in the " + (tl.dimension() == net.minecraft.world.level.Level.NETHER ? "Nether" : "Overworld") + ". Follow me to the best portal!");
    }
    void continueGuide(ServerPlayer p) {
        Object[] f = guideFinal.get(p.getUUID());
        if (f == null) return;
        guides.remove(p.getUUID());
        guideTo(p, (net.minecraft.server.level.ServerLevel) f[0], (net.minecraft.world.phys.Vec3) f[1], (String) f[2]);
    }
    /** Summons its allay at a spot (used when it comes back from an errand). */
    void spawnAt(ServerPlayer p, net.minecraft.server.level.ServerLevel lv, net.minecraft.world.phys.Vec3 at) {
        PlayerData d = pd(p);
        int[] u = UUIDUtil.uuidToIntArray(p.getUUID());
        String nbt = "{Tags:[\"" + TAG + "\",\"" + tag(p) + "\"],PersistenceRequired:1b,CustomNameVisible:1b,NoAI:1b,NoGravity:1b,"
                + "CustomName:" + q(d.name == null ? "Allay" : d.name)
                + ",Brain:{memories:{\"minecraft:liked_player\":{value:[I;" + u[0] + "," + u[1] + "," + u[2] + "," + u[3] + "]}}}}";
        d.allay = null;
        run(String.format(Locale.ROOT, "execute in %s positioned %.2f %.2f %.2f run summon minecraft:allay ~ ~ ~ %s", lv.dimension().identifier(), at.x, at.y, at.z, nbt));
        lv.getEntitiesOfClass(Allay.class, new net.minecraft.world.phys.AABB(at, at).inflate(3), a -> a.isAlive() && a.entityTags().contains(tag(p)))
                .stream().max(Comparator.comparingInt(Entity::getId)).ifPresent(a -> { d.allay = a.getStringUUID(); saveData(); });
        applyColor(p);
    }

    /** A little book with everything it can do, in English and Dutch. */
    void giveHelpBook(ServerPlayer p) {
        String nm = pd(p).name == null ? "Allay" : pd(p).name;
        String[] pages = {
                "What " + nm + " can do\n\nTalk to me in chat:\n\"" + nm + ", ...\" or \"@" + nm + " ...\"\n\nOnly you see it.\n\nWat " + nm + " kan\nPraat met me in de chat: \"" + nm + ", ...\"",
                "Following\n- follow me / come\n- stay here / stay home\n- this is home (saves a place)\n- take me to home\n- go back home to rest\n\nVolgen\n- volg me / kom\n- blijf hier\n- dit is ons huis\n- breng me naar huis",
                "Light\n- light this area\n- a torch here\n- light my way (caves, on/off)\n- torch path home\nStrip mining: wall torches on your right.\n\nLicht\n- verlicht hier\n- verlicht mijn pad\n- fakkelpad naar huis",
                "Chest room\nSigns on chests (Wood, Ores, Food, Misc...)\n- sort your bag\n- tidy up the chests\n- this is the chest room\n- get me 32 cobblestone from the chest room\n- bring this to the chest room",
                "Hauling\nBetween two saved places, trip after trip:\n- bring rotten flesh from the mob farm to the church\n- fill this chest with bones from the farm\nIt picks the chest with a fitting sign, or one that already has it.",
                "Kistenkamer\n- sorteer je tas\n- ruim de kisten op\n- haal 32 cobblestone uit de kistenkamer\n- breng dit naar de kistenkamer\n\nI pick the fastest way, also through the Nether.",
                "More\n- chop this tree (I replant)\n- make it more beautiful\n- put your stuff in the chest\n- what's in your bag / open your bag\n- give me back my pickaxe\n- find a village / cherry grove",
                "Questions\n- how do I make a bed?\n- where are diamonds?\n- what level is iron?\n\nI defend myself and draw one monster away when many come at you.\n\nSneak + right-click me: my bag."};
        ItemStack book = new ItemStack(Items.WRITTEN_BOOK);
        List<net.minecraft.server.network.Filterable<Component>> ps = new ArrayList<>();
        for (String pg : pages) ps.add(net.minecraft.server.network.Filterable.passThrough(Component.literal(pg)));
        book.set(net.minecraft.core.component.DataComponents.WRITTEN_BOOK_CONTENT, new net.minecraft.world.item.component.WrittenBookContent(
                net.minecraft.server.network.Filterable.passThrough(nm + "'s book"), nm, 0, ps, true));
        handTo(p, book);
        say(p, "Here's a little book with everything I can do! (in English and Dutch)");
    }

    void startGuide(ServerPlayer p, double x, double z, String label) { guides.put(p.getUUID(), new double[]{x, z}); guideLabel.put(p.getUUID(), label); }

    void guideStep(ServerPlayer p) {
        double[] g = guides.get(p.getUUID());
        double dx = g[0] - p.getX(), dz = g[1] - p.getZ(), dist = Math.hypot(dx, dz);
        if (dist < 8) {
            guides.remove(p.getUUID());
            String lab = guideLabel.get(p.getUUID());
            if (guideFinal.containsKey(p.getUUID()) && lab.startsWith("the portal")) say(p, "Here's the portal, jump in! I'll show you the rest on the other side.");
            else { guideFinal.remove(p.getUUID()); say(p, "We are at " + lab + "!"); }
            return;
        }
        double ux = dx / dist, uz = dz / dist;
        companion(p).ifPresent(a -> {
            net.minecraft.server.level.ServerLevel gl = (net.minecraft.server.level.ServerLevel) p.level();
            double k = 5;                                                     // as far ahead as there is a clear line (max 5)
            while (k > 1 && !fits(gl, a, p.getX() + ux * k, p.getY() + 1.6, p.getZ() + uz * k)) k -= 1;
            travel.guideHover(p, new net.minecraft.world.phys.Vec3(p.getX() + ux * k, p.getY() + 1.6, p.getZ() + uz * k));   // it flies there, ahead of you
        });
        for (int k = 2; k < 12; k += 2)
            run(String.format(Locale.ROOT, "particle minecraft:end_rod %.1f %.1f %.1f 0 0 0 0 1 force %s", p.getX() + ux * k, p.getY() + 1.2, p.getZ() + uz * k, n(p)));
        if (ticks % 140 == 0) {
            JsonObject m = new JsonObject(); m.addProperty("text", guideLabel.get(p.getUUID()) + ": " + (int) dist + " blocks"); m.addProperty("color", "aqua");
            run("title " + n(p) + " actionbar " + m);
        }
    }

    static final Pattern LOCATED = Pattern.compile("at \\[(-?\\d+), ?(~|-?\\d+), ?(-?\\d+)\\] \\((\\d+) blocks");

    void locate(ServerPlayer p, boolean structure, String whatRaw) {
        Map<String, String> table = structure ? STRUCTS : BIOMES;
        String what = whatRaw.toLowerCase(Locale.ROOT).replace(' ', '_');
        String key = table.get(what);
        if (key == null) for (Map.Entry<String, String> e : table.entrySet()) if (what.contains(e.getKey()) || e.getKey().contains(what)) { key = e.getValue(); break; }
        String label = what.replace('_', ' ');
        if (key == null) { say(p, "I don't know how to find " + label + "."); return; }
        String out = run(at(p) + " run locate " + (structure ? "structure " : "biome ") + key);
        Matcher m = LOCATED.matcher(out);
        if (m.find()) {
            int x = Integer.parseInt(m.group(1)), z = Integer.parseInt(m.group(3));
            startGuide(p, x, z, label);
            say(p, "Found a " + label + " " + m.group(4) + " blocks away at " + x + " " + z + ". Follow me!");
        } else say(p, "No " + label + " found nearby.");
    }

    /** Picks the spots and starts a torch trip: it flies to each spot with a torch in hand and places it there. */
    void placeTorches(ServerPlayer p, int n) {
        int have = countPlayer(p, Items.TORCH) + count(bag(p), Items.TORCH);
        if (have == 0) { say(p, "No torches in your inventory or in my bag. Make some from coal and sticks!"); return; }
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        List<int[]> offs = new ArrayList<>();
        if (n == 1) { offs.add(new int[]{1, 0}); offs.add(new int[]{-1, 0}); offs.add(new int[]{0, 1}); offs.add(new int[]{0, -1}); }
        else { for (int dx = -10; dx <= 10; dx += 5) for (int dz = -10; dz <= 10; dz += 5) if (dx != 0 || dz != 0) offs.add(new int[]{dx, dz}); offs.add(new int[]{1, 1}); }
        List<Spot> spots = new ArrayList<>();
        for (int[] o : offs) {
            if (spots.size() >= Math.min(n, have)) break;
            int x = p.getBlockX() + o[0], z = p.getBlockZ() + o[1];
            int y = lv.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos at = new BlockPos(x, y, z);
            if (!torchSpot(lv, at)) continue;
            // light from torch and lamps only (sky light ignored), and keep torches apart so they light a wide area
            if (n > 1 && lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, at) > 7) continue;
            if (spots.stream().anyMatch(sp -> sp.pos().distSqr(at) < 25)) continue;
            spots.add(new Spot(at, "torch", Items.TORCH));
        }
        if (spots.isEmpty()) { say(p, n > 1 ? "Everything nearby is already bright!" : "I can't find a good spot for a torch here."); return; }
        startTrip(p, spots);
    }

    static boolean torchSpot(net.minecraft.server.level.ServerLevel lv, BlockPos at) {
        BlockState below = lv.getBlockState(at.below());
        return lv.getBlockState(at).isAir() && below.isFaceSturdy(lv, at.below(), net.minecraft.core.Direction.UP)
                && !below.is(net.minecraft.tags.BlockTags.LEAVES) && lv.getFluidState(at.below()).isEmpty();
    }

    void fetch(ServerPlayer p, String itemRaw) {
        String item = itemRaw.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_:]", "");
        if (item.isEmpty()) return;
        if (!item.contains(":")) item = "minecraft:" + item;
        String id = item;
        companion(p).ifPresent(a -> {
            String r = run("item replace entity " + a.getStringUUID() + " weapon.mainhand with " + id);
            if (!r.toLowerCase(Locale.ROOT).contains("replaced")) say(p, "I can't carry " + id + ".");
        });
    }

    static final net.minecraft.tags.TagKey<net.minecraft.world.level.block.Block> BUILT = net.minecraft.tags.TagKey.create(
            net.minecraft.core.registries.Registries.BLOCK, net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "built"));

    /** True if any player-built block is within r blocks (horizontally) of this ground spot. */
    boolean nearBuild(net.minecraft.server.level.ServerLevel lv, int x, int y, int z, int r) {
        for (net.minecraft.core.BlockPos q : net.minecraft.core.BlockPos.betweenClosed(x - r, y - 2, z - r, x + r, y + 6, z + r))
            if (lv.getBlockState(q).is(BUILT)) return true;
        return false;
    }

    // ------------------------------------------------------------------ planting (animated beautify)
    static final Map<String, net.minecraft.world.item.Item> SAPLING = Map.of(
            "oak", Items.OAK_SAPLING, "fancy_oak", Items.OAK_SAPLING, "birch", Items.BIRCH_SAPLING, "azalea_tree", Items.AZALEA);
    static final List<net.minecraft.world.item.Item> FLOWERS = List.of(Items.POPPY, Items.DANDELION, Items.CORNFLOWER, Items.OXEYE_DAISY,
            Items.AZURE_BLUET, Items.ALLIUM, Items.RED_TULIP, Items.PINK_TULIP);

    /** One planting spot: where, what feature grows there, and what the companion carries to it. */
    record Spot(BlockPos pos, String feature, net.minecraft.world.item.Item item) {
        boolean tree() { return SAPLING.containsKey(feature); }
        boolean torch() { return "torch".equals(feature) || feature.startsWith("wall:"); }
        boolean wall() { return feature.startsWith("wall:"); }
        boolean chop() { return "chop".equals(feature); }
        boolean deposit() { return "deposit".equals(feature); }
        boolean replant() { return feature.startsWith("replant:"); }
    }

    /** A planting trip: fly to each spot holding the sapling or flower, plant it, sprinkle bone meal, let it grow, sparkle. */
    static final class PlantJob {
        final List<Spot> spots; int idx, phase, timer, done, fromPlayer, fromBag; boolean outOfTorches, auto; int pathLen; String pathTo;
        net.minecraft.world.phys.Vec3 tgt; int tgtIdx = -1, stuck; String kind = ""; int chests;
        PlantJob(List<Spot> spots) { this.spots = new ArrayList<>(spots); }
    }
    final Map<UUID, PlantJob> planting = new HashMap<>();

    void beautify(ServerPlayer p, String style, int radius) {
        List<String> feats = switch (style) {
            case "flowers" -> List.of("flower_default", "flower_meadow", "flower_plain", "wildflower");
            case "grass" -> List.of("flower_plain");
            case "trees" -> List.of("oak", "birch", "fancy_oak", "azalea_tree");
            default -> List.of("flower_default", "wildflower", "birch", "flower_meadow", "oak");
        };
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        List<int[]> pts = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx += 4) for (int dz = -radius; dz <= radius; dz += 4) pts.add(new int[]{dx, dz});
        Collections.shuffle(pts, rnd);
        List<Spot> spots = new ArrayList<>();
        int trees = 0;
        for (int[] o : pts) {
            if (spots.size() >= 7) break;
            String f = feats.get(rnd.nextInt(feats.size()));
            boolean tree = SAPLING.containsKey(f);
            if (tree && trees >= 2) f = "flower_default";
            tree = SAPLING.containsKey(f);
            int x = p.getBlockX() + o[0], z = p.getBlockZ() + o[1];
            int y = lv.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos at = new BlockPos(x, y, z);
            if (!lv.getBlockState(at.below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK) || !lv.getBlockState(at).isAir()) continue;
            if (nearBuild(lv, x, y, z, tree ? 6 : 2)) continue;      // never decorate against a build: trees need more room
            if (tree) trees++;
            spots.add(new Spot(at, f, tree ? SAPLING.get(f) : FLOWERS.get(rnd.nextInt(FLOWERS.size()))));
        }
        if (spots.isEmpty()) { say(p, "I found no natural grass to decorate here."); return; }
        startTrip(p, spots);
        say(p, "Let's plant some things! Watch me.");
    }

    /** Visits the spots in a sensible order (always the nearest next); replaces an unfinished trip. */
    void startTrip(ServerPlayer p, List<Spot> spots) {
        companion(p).ifPresent(a -> { if (planting.containsKey(p.getUUID())) endPlanting(p, a, false); });
        List<Spot> route = new ArrayList<>(); BlockPos from = p.blockPosition();
        List<Spot> left = new ArrayList<>(spots);
        while (!left.isEmpty()) {
            final BlockPos f0 = from;
            Spot n = left.stream().min(Comparator.comparingDouble(sp -> sp.pos().distSqr(f0))).get();
            left.remove(n); route.add(n); from = n.pos();
        }
        planting.put(p.getUUID(), new PlantJob(route));
    }

    /** Runs every tick while a planting trip is going on. */
    void plantTick(ServerPlayer p, Allay a) {
        PlantJob j = planting.get(p.getUUID());
        if (j == null) return;
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        if (hiding.containsKey(a.getUUID()) || a.level() != lv) { endPlanting(p, a, false); return; }
        if (j.idx >= j.spots.size()) { endPlanting(p, a, true); return; }
        if (a.isInWall()) {
            AllayCompanions.LOG.warn("Allay Companions: {} was inside a block at {} during a trip (spot {}), popping it out", a.getName().getString(), a.blockPosition().toShortString(), j.idx);
            safeTp(a, a.getX(), a.getY(), a.getZ(), p);
        }
        Spot sp = j.spots.get(j.idx);
        double tx = sp.pos().getX() + 0.5, ty = sp.pos().getY() + (sp.chop() ? 0.3 : 1.2), tz = sp.pos().getZ() + 0.5;
        if (j.tgt == null || j.tgtIdx != j.idx) {      // where it hovers while working: next to the log, above the torch spot, never inside a block
            j.tgt = freeSpot(lv, a, tx, sp.chop() ? sp.pos().getY() : ty, tz, p); j.tgtIdx = j.idx; j.stuck = 0;
        }
        double fx = j.tgt.x, fy = j.tgt.y, fz = j.tgt.z;
        String dim = lv.dimension().identifier().toString();
        switch (j.phase) {
            case 0 -> {   // fly there with the sapling or flower in its hands
                a.setNoAi(true);
                a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(sp.item()));
                double dx = fx - a.getX(), dy = fy - a.getY(), dz = fz - a.getZ(), d = Math.sqrt(dx * dx + dy * dy + dz * dz);
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                if (d < 0.35 || j.timer > 300) { if (d >= 0.35) safeTp(a, fx, fy, fz, p); j.phase = 1; j.timer = 0; return; }
                double step = Math.min(d, 0.22);
                double before = d;
                if (!flyStep(a, fx, fy, fz, step, yaw)) j.stuck += 5;
                double after = Math.sqrt(Math.pow(fx - a.getX(), 2) + Math.pow(fy - a.getY(), 2) + Math.pow(fz - a.getZ(), 2));
                j.stuck = after < before - 0.02 ? Math.max(0, j.stuck - 1) : j.stuck + 1;
                if (j.stuck > 40) {                       // boxed in: a little magic hop to the spot instead of pushing through blocks
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.3 0.3 0.3 0.03 10", dim, a.getX(), a.getY() + 0.3, a.getZ()));
                    safeTp(a, fx, fy, fz, p); j.stuck = 0;
                }
                a.setYHeadRot(yaw); a.setYBodyRot(yaw);
                if (ticks % 3 == 0) run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.1 0.1 0.1 0.01 1", dim, a.getX(), a.getY() + 0.3, a.getZ()));
                j.timer++;
            }
            case 1 -> {   // put it in the ground
                if (j.timer == 0 && sp.chop()) {
                    BlockState bs = lv.getBlockState(sp.pos());
                    if (bs.is(net.minecraft.tags.BlockTags.LOGS)) {
                        ItemStack drop = new ItemStack(bs.getBlock().asItem());
                        lv.destroyBlock(sp.pos(), false, a);
                        ItemStack rest = bag(p).addItem(drop);
                        if (!rest.isEmpty()) net.minecraft.world.Containers.dropItemStack(lv, tx, sp.pos().getY() + 0.5, tz, rest);
                        j.done++;
                    }
                }
                if (sp.chop()) { if (++j.timer >= 5) next(j); return; }
                if (j.timer == 0 && (sp.feature().equals("sort") || sp.feature().equals("collect"))) {
                    List<Labeled> room = chestRoom(lv, p.blockPosition().distSqr(sp.pos()) < 400 ? p.blockPosition() : sp.pos());
                    Labeled here = room.stream().filter(l -> l.pos().equals(sp.pos())).findFirst().orElse(null);
                    if (lv.getBlockEntity(sp.pos()) instanceof net.minecraft.world.Container chest && here != null) {
                        SimpleContainer b = bag(p); int moved = 0;
                        if (sp.feature().equals("sort")) {
                            for (int i = 0; i < b.getContainerSize(); i++) {
                                ItemStack st = b.getItem(i);
                                if (st.isEmpty() || keep(st) || !sp.pos().equals(target(lv, room, st))) continue;
                                int before = st.getCount(); ItemStack rest = insert(chest, st.copy()); b.setItem(i, rest); moved += before - rest.getCount();
                            }
                        } else {
                            for (int i = 0; i < chest.getContainerSize(); i++) {
                                ItemStack st = chest.getItem(i);
                                if (st.isEmpty() || !misplaced(lv, room, here, st)) continue;
                                ItemStack rest = b.addItem(st.copy()); moved += st.getCount() - rest.getCount(); chest.setItem(i, rest);
                            }
                        }
                        chest.setChanged();
                        a.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);   // reaches in, like a player would
                        if (moved > 0) { j.done += sp.feature().equals("sort") ? moved : 0; j.chests++; }
                        run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:block.chest.open neutral @a %.1f %.1f %.1f 0.6 1.2", dim, tx, sp.pos().getY() + 0.5, tz));
                        run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.3 0.3 0.3 0.03 6", dim, tx, sp.pos().getY() + 1.0, tz));
                    }
                }
                if (sp.feature().equals("sort") || sp.feature().equals("collect")) { if (++j.timer >= 10) next(j); return; }
                if (sp.feature().equals("sortnow")) {          // tidy: everything collected, now plan where it all goes
                    List<Labeled> room = chestRoom(lv, p.blockPosition());
                    Set<BlockPos> ts = new LinkedHashSet<>();
                    SimpleContainer b = bag(p);
                    for (int i = 0; i < b.getContainerSize(); i++) { ItemStack st = b.getItem(i); if (!st.isEmpty() && !keep(st)) { BlockPos t = target(lv, room, st); if (t != null) ts.add(t); } }
                    for (BlockPos t : ts) j.spots.add(new Spot(t, "sort", Items.CHEST));
                    next(j); return;
                }
                if (j.timer == 0 && sp.deposit()) {
                    int moved = 0;
                    if (lv.getBlockEntity(sp.pos()) instanceof net.minecraft.world.Container chest) {
                        SimpleContainer b = bag(p);
                        for (int i = 0; i < b.getContainerSize(); i++) {
                            ItemStack st = b.getItem(i);
                            if (st.isEmpty()) continue;
                            int before = st.getCount();
                            ItemStack left = insert(chest, st.copy());
                            b.setItem(i, left);
                            moved += before - left.getCount();
                        }
                        chest.setChanged();
                    }
                    j.done = moved;
                    a.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                    a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:block.chest.close neutral @a %.1f %.1f %.1f 1 1", dim, tx, sp.pos().getY() + 0.5, tz));
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.3 0.3 0.3 0.03 10", dim, tx, sp.pos().getY() + 1.0, tz));
                }
                if (sp.deposit()) { if (++j.timer >= 10) next(j); return; }
                if (j.timer == 0 && sp.torch()) {
                    net.minecraft.core.Direction wf = sp.wall() ? net.minecraft.core.Direction.byName(sp.feature().substring(5)) : null;
                    if (wf != null ? !wallTorchSpot(lv, sp.pos(), wf) : !torchSpot(lv, sp.pos())) { next(j); return; }
                    // one torch at a time: the player's first, then its own bag
                    if (take(p.getInventory(), Items.TORCH, 1) == 1) j.fromPlayer++;
                    else if (take(bag(p), Items.TORCH, 1) == 1) j.fromBag++;
                    else { j.outOfTorches = true; endPlanting(p, a, true); return; }
                    lv.setBlockAndUpdate(sp.pos(), wf != null
                            ? net.minecraft.world.level.block.Blocks.WALL_TORCH.defaultBlockState().setValue(net.minecraft.world.level.block.WallTorchBlock.FACING, wf)
                            : net.minecraft.world.level.block.Blocks.TORCH.defaultBlockState());
                    a.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                    a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                    run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:block.wood.place neutral @a %.1f %.1f %.1f 1 1.2", dim, tx, sp.pos().getY() + 0.5, tz));
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:flame %.2f %.2f %.2f 0.15 0.2 0.15 0.01 8", dim, tx, sp.pos().getY() + 0.7, tz));
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.3 0.3 0.3 0.03 6", dim, tx, sp.pos().getY() + 0.8, tz));
                    j.done++;
                }
                if (sp.torch()) { if (++j.timer >= 8) next(j); return; }
                if (j.timer == 0) {
                    if (!lv.getBlockState(sp.pos()).isAir() || !(lv.getBlockState(sp.pos().below()).is(net.minecraft.world.level.block.Blocks.GRASS_BLOCK)
                            || (sp.replant() && lv.getBlockState(sp.pos().below()).is(net.minecraft.tags.BlockTags.DIRT)))) { next(j); return; }
                    net.minecraft.world.level.block.Block blk = net.minecraft.world.level.block.Block.byItem(sp.item());
                    lv.setBlockAndUpdate(sp.pos(), blk.defaultBlockState());
                    a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.BONE_MEAL));
                    run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:block.grass.place neutral @a %d %d %d 1 1", dim, sp.pos().getX(), sp.pos().getY(), sp.pos().getZ()));
                }
                if (++j.timer >= 10) { j.phase = sp.replant() ? 3 : 2; j.timer = 0; }
            }
            case 2 -> {   // sprinkle bone meal, twice
                if (j.timer == 0 || j.timer == 12) {
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:happy_villager %.2f %.2f %.2f 0.45 0.35 0.45 0 14", dim, tx, sp.pos().getY() + 0.4, tz));
                    run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:item.bone_meal.use neutral @a %.1f %.1f %.1f 1 1", dim, tx, sp.pos().getY() + 0.5, tz));
                }
                if (++j.timer >= 22) { j.phase = 3; j.timer = 0; }
            }
            case 3 -> {   // it grows, with sparkles
                if (j.timer == 0) {
                    if (sp.tree()) {
                        lv.setBlockAndUpdate(sp.pos(), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                        String out = run(String.format(Locale.ROOT, "execute in %s positioned %d %d %d run place feature minecraft:%s", dim, sp.pos().getX(), sp.pos().getY(), sp.pos().getZ(), sp.feature()));
                        if (!out.contains("Placed")) lv.setBlockAndUpdate(sp.pos(), net.minecraft.world.level.block.Block.byItem(sp.item()).defaultBlockState());
                    } else if (!sp.replant()) {
                        run(String.format(Locale.ROOT, "execute in %s positioned %d %d %d run place feature minecraft:%s", dim, sp.pos().getX(), sp.pos().getY(), sp.pos().getZ(), sp.feature()));
                    }
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:wax_on %.2f %.2f %.2f 0.8 0.8 0.8 0.5 25", dim, tx, sp.pos().getY() + (sp.tree() ? 2.5 : 0.6), tz));
                    run(String.format(Locale.ROOT, "execute in %s run particle minecraft:end_rod %.2f %.2f %.2f 0.6 0.6 0.6 0.04 14", dim, tx, sp.pos().getY() + 1.0, tz));
                    run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:block.amethyst_block.chime neutral @a %.1f %.1f %.1f 1 1.3", dim, tx, sp.pos().getY() + 1.0, tz));
                    if (!sp.replant()) j.done++;
                    a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
                }
                if (++j.timer >= 14) next(j);
            }
            default -> next(j);
        }
    }

    static final Map<String, net.minecraft.world.item.Item> LOG_SAPLING = Map.of(
            "oak", Items.OAK_SAPLING, "birch", Items.BIRCH_SAPLING, "spruce", Items.SPRUCE_SAPLING, "jungle", Items.JUNGLE_SAPLING,
            "acacia", Items.ACACIA_SAPLING, "dark_oak", Items.DARK_OAK_SAPLING, "cherry", Items.CHERRY_SAPLING, "mangrove", Items.MANGROVE_PROPAGULE,
            "pale_oak", Items.PALE_OAK_SAPLING);

    /** Chops the tree the player looks at (or the nearest one), top to bottom, logs into the bag, then replants a sapling. */
    void chopTree(ServerPlayer p) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        BlockPos start = null;
        if (p.pick(8, 1f, false) instanceof net.minecraft.world.phys.BlockHitResult bh && lv.getBlockState(bh.getBlockPos()).is(net.minecraft.tags.BlockTags.LOGS)) start = bh.getBlockPos();
        if (start == null) {
            double best = 1e9;
            for (BlockPos q : BlockPos.betweenClosed(p.blockPosition().offset(-8, -2, -8), p.blockPosition().offset(8, 6, 8)))
                if (lv.getBlockState(q).is(net.minecraft.tags.BlockTags.LOGS) && q.distSqr(p.blockPosition()) < best) { best = q.distSqr(p.blockPosition()); start = q.immutable(); }
        }
        if (start == null) { say(p, "I don't see a tree nearby. Look at one and ask again!"); return; }
        // the whole trunk and branches: connected logs (also diagonal), not too far sideways, never into builds
        Set<BlockPos> logs = new LinkedHashSet<>(); Deque<BlockPos> todo = new ArrayDeque<>(); todo.add(start);
        while (!todo.isEmpty() && logs.size() < 160) {
            BlockPos q = todo.poll();
            if (logs.contains(q) || !lv.getBlockState(q).is(net.minecraft.tags.BlockTags.LOGS)) continue;
            if (Math.abs(q.getX() - start.getX()) > 7 || Math.abs(q.getZ() - start.getZ()) > 7) continue;
            logs.add(q);
            for (int dx = -1; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) if (dx != 0 || dy != 0 || dz != 0) todo.add(q.offset(dx, dy, dz));
            if (q.getY() > start.getY() - 1) todo.add(q.below());
        }
        if (logs.stream().anyMatch(q -> nearBuild(lv, q.getX(), q.getY(), q.getZ(), 1) && lv.getBlockState(q.below()).is(BUILT))) {
            say(p, "That looks like part of a build. I'd better not chop it!"); return;
        }
        BlockPos base = logs.stream().min(Comparator.comparingInt(BlockPos::getY)).get();
        String home = nearHome(base);
        if (home != null) { say(p, "That tree is too close to " + home + ". I never chop near home!"); return; }
        String wood = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(lv.getBlockState(start).getBlock()).getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "");
        List<Spot> spots = new ArrayList<>();
        logs.stream().sorted(Comparator.comparingInt((BlockPos q) -> -q.getY())).forEach(q -> spots.add(new Spot(q, "chop", Items.IRON_AXE)));
        net.minecraft.world.item.Item sap = LOG_SAPLING.get(wood);
        if (sap != null) spots.add(new Spot(base, "replant:" + wood, sap));
        planting.put(p.getUUID(), new PlantJob(spots));            // fixed order: top to bottom, then replant
        say(p, "Timber! I'll chop it down for you.");
    }

    /** Last walkable path per player (kept for the self-test and for debugging). */
    final Map<UUID, List<BlockPos>> lastPath = new HashMap<>();
    static final int PATH_MAX = 320, PATH_NODES = 120_000, PATH_TORCH_EVERY = 9;

    /** A walkable route to a saved place (each step at most 1 block up or down), with a torch every few blocks. */
    void torchPath(ServerPlayer p, String want) {
        PlayerData d = pd(p);
        String place = d.places.keySet().stream().filter(k -> near(want, k.toLowerCase(Locale.ROOT)) || k.toLowerCase(Locale.ROOT).startsWith(want + " ")).findFirst().orElse(null);
        if (place == null && HOME_WORD.matcher(want).find())
            place = d.places.keySet().stream().filter(k -> HOME_WORD.matcher(k.toLowerCase(Locale.ROOT)).find()).findFirst().orElse(null);
        if (place == null) {
            say(p, HOME_WORD.matcher(want).find() ? "I don't know where home is yet. Stand at home and say: remember this place as home."
                    : "I don't know a place called " + want + "."); return;
        }
        int[] c = d.places.get(place);
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        if (Math.abs(c[0] - p.getBlockX()) + Math.abs(c[2] - p.getBlockZ()) > PATH_MAX) {
            say(p, place + " is too far for a torch path (more than " + PATH_MAX + " blocks). I can guide you there instead!"); return;
        }
        if (countPlayer(p, Items.TORCH) + count(bag(p), Items.TORCH) == 0) { say(p, "I need torches for that. Give me some or keep them in your inventory!"); return; }
        List<BlockPos> path = walkPath(lv, groundAt(lv, p.blockPosition()), new BlockPos(c[0], c[1], c[2]));
        if (path == null) { say(p, "I can't find a walkable way to " + place + " from here (no big climbs allowed). Try from somewhere else?"); return; }
        lastPath.put(p.getUUID(), path);
        List<Spot> spots = new ArrayList<>();
        int since = PATH_TORCH_EVERY - 3;               // first torch a few blocks ahead, not at your feet
        for (int i = 0; i < path.size(); i++) {
            BlockPos q = path.get(i);
            int light = lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, q);
            if (light >= 12) { since = 0; continue; }   // walking right past a torch (yours or an earlier one of mine): count from there
            if (++since < PATH_TORCH_EVERY) continue;
            if (lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, q) >= 8 || !torchSpot(lv, q)) continue;   // already lit, or no floor: try the next block
            spots.add(new Spot(q, "torch", Items.TORCH)); since = 0;
        }
        companion(p).ifPresent(a -> { if (planting.containsKey(p.getUUID())) endPlanting(p, a, false); });
        if (spots.isEmpty()) { say(p, "The way to " + place + " is already lit. Just walk!"); return; }
        PlantJob j = new PlantJob(spots); j.pathLen = path.size(); j.pathTo = place;
        planting.put(p.getUUID(), j);                    // fixed order: along the path
        say(p, "I found a walkable way to " + place + " (" + path.size() + " blocks). Lighting it with torches!");
    }

    /** Standing position: the first air block above solid ground at this column. */
    static BlockPos groundAt(net.minecraft.server.level.ServerLevel lv, BlockPos q) {
        for (int dy = 0; dy <= 4; dy++) if (standable(lv, q.below(dy))) return q.below(dy);
        for (int dy = 1; dy <= 3; dy++) if (standable(lv, q.above(dy))) return q.above(dy);
        return q;
    }
    static boolean passable(net.minecraft.server.level.ServerLevel lv, BlockPos q) {
        BlockState bs = lv.getBlockState(q);
        if (bs.getBlock() instanceof net.minecraft.world.level.block.DoorBlock || bs.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock) return true;
        return bs.getCollisionShape(lv, q).isEmpty() && !lv.getFluidState(q).is(net.minecraft.tags.FluidTags.LAVA) && !bs.is(net.minecraft.world.level.block.Blocks.FIRE);
    }
    /** Feet here: feet and head free, something solid (not lava, not water) underneath. */
    static boolean standable(net.minecraft.server.level.ServerLevel lv, BlockPos q) {
        if (!lv.isLoaded(q)) return false;
        BlockPos b = q.below(); BlockState bs = lv.getBlockState(b);
        return passable(lv, q) && passable(lv, q.above()) && lv.getFluidState(q).isEmpty()
                && !bs.getCollisionShape(lv, b).isEmpty() && lv.getFluidState(b).isEmpty() && !bs.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                && !bs.is(net.minecraft.world.level.block.Blocks.CACTUS);
    }

    /** A* over walkable blocks: 4 directions, each step at most one block up or down (also walkable back). */
    static List<BlockPos> walkPath(net.minecraft.server.level.ServerLevel lv, BlockPos from, BlockPos to) {
        record N(BlockPos pos, int g, int f) {}
        Map<BlockPos, BlockPos> came = new HashMap<>(); Map<BlockPos, Integer> gs = new HashMap<>();
        PriorityQueue<N> open = new PriorityQueue<>(Comparator.comparingInt(N::f));
        java.util.function.ToIntFunction<BlockPos> h = q -> Math.abs(q.getX() - to.getX()) + Math.abs(q.getZ() - to.getZ()) + Math.abs(q.getY() - to.getY());
        open.add(new N(from, 0, h.applyAsInt(from))); gs.put(from, 0);
        int expanded = 0;
        BlockPos goal = groundAt(lv, to); boolean exact = standable(lv, goal) && goal.distManhattan(to) <= 2;   // walk right up to (and into) home
        int[][] dirs = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!open.isEmpty() && expanded++ < PATH_NODES) {
            N n = open.poll(); BlockPos q = n.pos();
            if (n.g() > gs.getOrDefault(q, Integer.MAX_VALUE)) continue;
            if (exact ? q.equals(goal) : (Math.abs(q.getX() - to.getX()) <= 2 && Math.abs(q.getZ() - to.getZ()) <= 2 && Math.abs(q.getY() - to.getY()) <= 2)) {
                LinkedList<BlockPos> out = new LinkedList<>();
                for (BlockPos k = q; k != null; k = came.get(k)) out.addFirst(k);
                return new ArrayList<>(out);
            }
            for (int[] dd : dirs) for (int dy = -1; dy <= 1; dy++) {
                BlockPos t = q.offset(dd[0], dy, dd[1]);
                if (!standable(lv, t)) continue;
                if (dy == 1 && !passable(lv, q.above(2))) continue;         // room to jump up
                if (dy == -1 && !passable(lv, t.above(2))) continue;        // room to step down (head)
                int g = n.g() + 1 + (dy != 0 ? 1 : 0);                      // prefer flat
                if (g < gs.getOrDefault(t, Integer.MAX_VALUE)) {
                    gs.put(t, g); came.put(t, q); open.add(new N(t, g, g + h.applyAsInt(t)));
                }
            }
        }
        return null;
    }

    // ---------- never inside blocks: every place we move the allay ourselves goes through these
    static boolean fits(net.minecraft.server.level.ServerLevel lv, Allay a, double x, double y, double z) {
        net.minecraft.world.phys.AABB box = a.getType().getDimensions().makeBoundingBox(x, y, z).inflate(0.05);
        return lv.isLoaded(BlockPos.containing(x, y, z)) && lv.noCollision(a, box) && !lv.containsAnyLiquid(box);
    }
    /** The nearest spot around (x,y,z) where the allay fits: same spot, then up/down, then a ring around; else next to the player's head. */
    static net.minecraft.world.phys.Vec3 freeSpot(net.minecraft.server.level.ServerLevel lv, Allay a, double x, double y, double z, ServerPlayer near) {
        if (fits(lv, a, x, y, z)) return new net.minecraft.world.phys.Vec3(x, y, z);
        for (int r = 1; r <= 3; r++)
            for (int dy = 0; dy <= r; dy = dy <= 0 ? -dy + 1 : -dy)       // 0, 1, -1, 2, -2 ...
                for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.max(Math.abs(dz), Math.abs(dy))) != r) continue;
                    double nx = Math.floor(x + dx) + 0.5, ny = Math.floor(y + dy) + 0.1, nz = Math.floor(z + dz) + 0.5;
                    if (fits(lv, a, nx, ny, nz)) return new net.minecraft.world.phys.Vec3(nx, ny, nz);
                }
        if (near != null) return new net.minecraft.world.phys.Vec3(near.getX(), near.getY() + 1.1, near.getZ());   // the player's own space is always free
        return a.position();
    }
    static void safeTp(Allay a, double x, double y, double z, ServerPlayer near) {
        net.minecraft.server.level.ServerLevel lv0 = (net.minecraft.server.level.ServerLevel) a.level();
        // never into a chunk that isn't running yet (a long teleport, slow world generation): the allay would be
        // stored away with that chunk and look lost. Next tick, once the player's chunks are up, it follows.
        if (!lv0.isPositionEntityTicking(net.minecraft.core.BlockPos.containing(x, y, z))) return;
        net.minecraft.world.phys.Vec3 v = freeSpot(lv0, a, x, y, z, near);
        a.teleportTo(v.x, v.y, v.z);
    }
    /** One flying step towards a target that steers over and around blocks instead of through them. Returns false if fully stuck. */
    static boolean flyStep(Allay a, double tx, double ty, double tz, double step, float yaw) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) a.level();
        double dx = tx - a.getX(), dy = ty - a.getY(), dz = tz - a.getZ(), d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (d < 1e-4) return true;
        double sx = dx / d * step, sy = dy / d * step, sz = dz / d * step, h = Math.hypot(sx, sz);
        double[][] tries = {{sx, sy, sz}, {sx, step, sz}, {0, step, 0}, {-sz, sy, sx}, {sz, sy, -sx}, {sx, -step, sz}, {0, -step, 0}};
        for (double[] t : tries) {
            if (h < 1e-4 && t == tries[1]) continue;
            if (fits(lv, a, a.getX() + t[0], a.getY() + t[1], a.getZ() + t[2])) { a.snapTo(a.getX() + t[0], a.getY() + t[1], a.getZ() + t[2], yaw, 0); return true; }
        }
        return false;
    }
    /** Pops the allay out if it ever ends up inside a block (no more suffocation sounds). */
    static void unstick(Allay a, ServerPlayer p) {
        if (a.isInWall() || !fits((net.minecraft.server.level.ServerLevel) a.level(), a, a.getX(), a.getY(), a.getZ()) && a.level().getBlockState(a.blockPosition()).isSuffocating(a.level(), a.blockPosition()))
            safeTp(a, a.getX(), a.getY(), a.getZ(), p);
    }

    // ---------- strip mining: which way are you digging, and are you in a tunnel?
    static final int STRIP_LIGHT = 4;          // a new torch when the light at your feet drops to 4: about every 10 blocks
    final Map<UUID, ArrayDeque<double[]>> trail = new HashMap<>();
    final Map<UUID, Object[]> lastDir = new HashMap<>();
    void recordTrail(ServerPlayer p) {
        ArrayDeque<double[]> t = trail.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
        t.addLast(new double[]{p.getX(), p.getY(), p.getZ()});
        while (t.size() > 6) t.removeFirst();
        if (t.size() >= 2) {
            double[] a = t.peekFirst(), b = t.peekLast();
            double dx = b[0] - a[0], dz = b[2] - a[2];
            if (Math.max(Math.abs(dx), Math.abs(dz)) >= 2 && (Math.abs(dx) >= 2 * Math.abs(dz) || Math.abs(dz) >= 2 * Math.abs(dx)))
                lastDir.put(p.getUUID(), new Object[]{Math.abs(dx) > Math.abs(dz) ? (dx > 0 ? net.minecraft.core.Direction.EAST : net.minecraft.core.Direction.WEST)
                        : (dz > 0 ? net.minecraft.core.Direction.SOUTH : net.minecraft.core.Direction.NORTH), System.currentTimeMillis()});
        }
    }
    /** The direction you are digging/walking along a tunnel (from the last few seconds), or null. */
    net.minecraft.core.Direction digDir(ServerPlayer p) {
        Object[] o = lastDir.get(p.getUUID());
        return o == null || System.currentTimeMillis() - (long) o[1] > 30_000 ? null : (net.minecraft.core.Direction) o[0];
    }
    /** Underground in a narrow tunnel: no sky, and rock on the right (and usually the left) at head height. */
    static boolean inTunnel(net.minecraft.server.level.ServerLevel lv, BlockPos at, net.minecraft.core.Direction dir) {
        if (lv.canSeeSky(at.above())) return false;
        BlockPos head = at.above();
        if (!lv.getBlockState(head.above()).isCollisionShapeFullBlock(lv, head.above())) return false;   // a ceiling right above your head
        int solid = 0;
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.Plane.HORIZONTAL)
            if (lv.getBlockState(head.relative(side)).isCollisionShapeFullBlock(lv, head.relative(side))) solid++;
        return solid >= 2;
    }
    static boolean wallTorchSpot(net.minecraft.server.level.ServerLevel lv, BlockPos at, net.minecraft.core.Direction face) {
        BlockPos wall = at.relative(face.getOpposite());
        return lv.getBlockState(at).isAir() && lv.getFluidState(at).isEmpty()
                && lv.getBlockState(wall).isFaceSturdy(lv, wall, face);
    }

    // ---------- ores: straight answers (26.3 world generation), instead of the small model guessing
    final Map<UUID, Object[]> lastOre = new HashMap<>();
    static final LinkedHashMap<String, String[]> ORES = new LinkedHashMap<>();
    static {
        // key words -> {name, best y, what to say}
        ORES.put("diamond|diamonds|diamant|diamanten", new String[]{"diamonds", "-58", "Diamonds are deep: anywhere below y 16, but by far the most at y -58 to -59 (just above the bedrock). Strip mine at y -58, and watch out for lava there."});
        ORES.put("iron|ijzer", new String[]{"iron", "15", "Iron is most common at y 15 underground, and there's tons of it in mountain tops around y 232. Below y 0 you can also find big iron veins mixed with tuff."});
        ORES.put("gold|goud", new String[]{"gold", "-16", "Gold is most common at y -16. In badlands (mesa) there's extra gold from y 32 all the way up."});
        ORES.put("redstone", new String[]{"redstone", "-58", "Redstone is at the very bottom: most at y -58 to -64."});
        ORES.put("lapis", new String[]{"lapis", "0", "Lapis is most common around y 0."});
        ORES.put("coal|kolen|steenkool", new String[]{"coal", "96", "Coal is everywhere up high, most at y 96 and in mountains."});
        ORES.put("copper|koper", new String[]{"copper", "48", "Copper is most common at y 48, and extra in dripstone caves."});
        ORES.put("emerald|emeralds|smaragd", new String[]{"emeralds", "232", "Emeralds are only in mountain biomes, most at y 232 near the peaks."});
        ORES.put("netherite|ancient debris", new String[]{"ancient debris", "15", "Ancient debris (for netherite) is in the Nether, most at y 15."});
    }
    static String oreIn(String lb) {
        if (!Pattern.compile("\\b(level|layer|where|find|best|most|depth|deep|y|niveau|laag|waar|vind|vinden|diep|beste|meeste|mine|mijnen)\\b").matcher(lb).find()) return null;
        for (String k : ORES.keySet()) if (Pattern.compile("\\b(" + k + ")\\b").matcher(lb).find()) return k;
        return null;
    }
    static String oreAnswer(String key, int y) {
        String[] o = ORES.get(key);
        int best = Integer.parseInt(o[1]), diff = y - best;
        String where = Math.abs(diff) <= 2 ? " You're at y " + y + ", that's the perfect level!"
                : " You're at y " + y + ", so go " + (diff > 0 ? "down " : "up ") + Math.abs(diff) + " more blocks to y " + best + ".";
        return o[2] + (key.startsWith("netherite") || key.startsWith("emerald") ? "" : where);
    }

    static final Map<String, String> ITEM_WORDS = Map.ofEntries(Map.entry("houweel", "pickaxe"), Map.entry("pikhouweel", "pickaxe"), Map.entry("pick", "pickaxe"),
            Map.entry("zwaard", "sword"), Map.entry("bijl", "axe"), Map.entry("schep", "shovel"), Map.entry("schop", "shovel"), Map.entry("fakkels", "torch"),
            Map.entry("fakkel", "torch"), Map.entry("torches", "torch"), Map.entry("boog", "bow"), Map.entry("pijlen", "arrow"), Map.entry("arrows", "arrow"),
            Map.entry("diamonds", "diamond"), Map.entry("diamanten", "diamond"), Map.entry("stuff", "*"), Map.entry("things", "*"), Map.entry("spullen", "*"), Map.entry("everything", "*"), Map.entry("alles", "*"));
    static void handTo(ServerPlayer p, ItemStack st) {
        p.getInventory().add(st);
        if (!st.isEmpty()) net.minecraft.world.Containers.dropItemStack(p.level(), p.getX(), p.getY() + 0.5, p.getZ(), st);   // inventory full: at your feet
    }
    /** Hands items from its bag (and its hands) back to the player: "give me back my pickaxe". */
    void giveBack(ServerPlayer p, String what) {
        String w = what.toLowerCase(Locale.ROOT).replaceAll("^(my|the|mijn|de|het)\\s+", "").trim();
        String key = ITEM_WORDS.getOrDefault(w, w.endsWith("s") && w.length() > 4 ? w.substring(0, w.length() - 1) : w).replace(' ', '_');
        int n = 0;
        SimpleContainer b = bag(p);
        for (int i = 0; i < b.getContainerSize(); i++) {
            ItemStack st = b.getItem(i);
            if (st.isEmpty()) continue;
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
            if (key.equals("*") || id.contains(key)) {
                n += st.getCount();
                handTo(p, st.copy());
                b.setItem(i, ItemStack.EMPTY);
            }
        }
        final int[] held = {0};
        companion(p).ifPresent(a -> {
            ItemStack h = a.getMainHandItem();
            if (!h.isEmpty() && !isPipBow(h) && (key.equals("*") || net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(h.getItem()).getPath().contains(key))) {
                held[0] = h.getCount(); handTo(p, h.copy());
                a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            }
        });
        n += held[0];
        say(p, n > 0 ? "Here you go! (" + n + " " + (key.equals("*") ? "items" : w) + ")" : "I don't have any " + w + ". Ask me \"what's in your bag\" to check.");
    }


    // ---------- hauling between two places
    static final Pattern HAUL_FROM = Pattern.compile("\\s(?:from|uit|van)\\s+(?:the |my |our |de |het |mijn |onze |ons )?");
    static final Pattern HAUL_TO = Pattern.compile("\\b(?:to|into|in|inside|naar|bij)\\s+(?:the |my |our |de |het |mijn |onze |ons )?");
    static final Pattern HAUL_VERB = Pattern.compile("^.*?\\b(?:gather|collect|get|fetch|bring|take|carry|move|haul|transfer|put|grab|haal|breng|verzamel|verplaats|pak|doe|zet)\\b\\s*");
    static final Pattern HAUL_HERE = Pattern.compile("^(?:this|that|deze|die) (?:chest|barrel|kist|ton)\\b|^(?:here|hier)\\b|(?:chest|kist) (?:below|under|beneath|onder) (?:me|mij)");
    static final Pattern HAUL_LABEL = Pattern.compile("^([a-z][a-z ]{2,30}?) (?:chest|barrel|kist|ton)\\b");

    /** A saved place named at the start of this text ("mob farm", "mobfarm", "church in the village"): {level, pos, name}. */
    Object[] placeAt(ServerPlayer p, String tail) {
        String tn = tail.replaceAll("[^a-z0-9]", "");
        List<PlayerData> all = new ArrayList<>(); all.add(pd(p)); all.addAll(data.values());
        Object[] best = null; int bl = 0;
        for (PlayerData d : all)
            for (var e : d.places.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT), kn = k.replaceAll("[^a-z0-9]", "");
                String first = tail.split("[^a-z0-9]+").length > 0 ? tail.split("[^a-z0-9]+")[0] : "";
                boolean hit = kn.length() >= 3 && tn.startsWith(kn) || !k.contains(" ") && near(first, k);
                if (!hit || kn.length() <= bl) continue;
                var lv = serverRef().getLevel(net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        net.minecraft.resources.Identifier.parse(d.placeDims.getOrDefault(e.getKey(), "minecraft:overworld"))));
                if (lv == null) continue;
                best = new Object[]{lv, new BlockPos(e.getValue()[0], e.getValue()[1], e.getValue()[2]), e.getKey()}; bl = kn.length();
            }
        return best;
    }
    /** The chest or barrel right by the player (the one under them first). */
    static BlockPos chestHere(ServerPlayer p) {
        var lv = (net.minecraft.server.level.ServerLevel) p.level();
        BlockPos found = null; double best = 1e9;
        for (BlockPos q : BlockPos.betweenClosed(p.blockPosition().offset(-4, -2, -4), p.blockPosition().offset(4, 2, 4))) {
            BlockState bs = lv.getBlockState(q);
            if (!(bs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock) && !bs.is(net.minecraft.world.level.block.Blocks.BARREL)) continue;
            double d = q.distSqr(p.blockPosition().below()) - (q.getX() == p.getBlockX() && q.getZ() == p.getBlockZ() ? 4 : 0);
            if (d < best) { best = d; found = q.immutable(); }
        }
        return found;
    }
    /** {what, from{lv,pos,name}, to{lv,pos,name} or null, exact chest or null, chest label or null}; null when this is not a haul between two places. */
    Object[] parseHaul(ServerPlayer p, String lb) {
        Matcher f = HAUL_FROM.matcher(lb);
        if (!f.find()) return null;
        Object[] from = placeAt(p, lb.substring(f.end()));
        if (from == null) return null;
        String pre = lb.substring(0, f.start());
        String what;
        int w = pre.lastIndexOf(" with ");
        if (w < 0) w = pre.lastIndexOf(" met ");
        what = w >= 0 ? pre.substring(pre.indexOf(' ', w + 1) + 1) : HAUL_VERB.matcher(pre).replaceFirst("");
        what = what.replaceAll("^(?:(?:me|us|mij|ons|all|alle|of|the|de|het|some|wat|more|meer|\\d+)\\s+)+", "").replaceAll("[.!?,]", "").trim();
        if (what.isEmpty() || what.matches("(?:it|them|that|this|those|everything|alles|het|ze|dat|dit)")) return null;
        Object[] to = null; BlockPos exact = null; String label = null;
        Matcher t = HAUL_TO.matcher(lb);
        while (t.find()) {
            String tail = lb.substring(t.end());
            if (HAUL_HERE.matcher(tail).find()) { if (exact == null) exact = chestHere(p); continue; }
            Matcher lm = HAUL_LABEL.matcher(tail);
            if (lm.find() && label == null && !lm.group(1).matches("(?:this|that|a|an|een|the)")) label = lm.group(1).trim();
            Object[] pl = placeAt(p, tail);
            if (pl != null && !((BlockPos) pl[1]).equals(from[1])) to = pl;
        }
        if (to == null && exact == null && Pattern.compile("this chest|this barrel|deze kist|(?:chest|kist) (?:below|under|beneath|onder) (?:me|mij)").matcher(lb).find()) exact = chestHere(p);
        if (to == null && exact == null) return null;
        return new Object[]{what, from, to, exact, label};
    }

    // ---------- chest rooms: read the signs, put things where they belong
    static final int ROOM_R = 16;
    /** One chest (half) with what its sign says. */
    record Labeled(BlockPos pos, String label) {}

    static final Map<String, java.util.function.Predicate<ItemStack>> CATS = new LinkedHashMap<>();
    static boolean idHas(ItemStack st, String... w) { String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath(); for (String x : w) if (id.contains(x)) return true; return false; }
    static {
        java.util.function.Predicate<ItemStack> wood = st -> st.is(net.minecraft.tags.ItemTags.LOGS) || st.is(net.minecraft.tags.ItemTags.PLANKS) || idHas(st, "_log", "_wood", "planks", "stick", "_slab") && idHas(st, "oak", "birch", "spruce", "jungle", "acacia", "cherry", "mangrove", "bamboo", "stick", "crimson", "warped");
        java.util.function.Predicate<ItemStack> ores = st -> idHas(st, "raw_", "_ingot", "_nugget", "diamond", "emerald", "lapis", "redstone", "coal", "quartz", "amethyst_shard", "netherite", "_ore", "ancient_debris") && !st.isDamageableItem();
        java.util.function.Predicate<ItemStack> stone = st -> idHas(st, "stone", "cobble", "deepslate", "granite", "diorite", "andesite", "tuff", "basalt", "blackstone", "calcite", "netherrack") && !idHas(st, "redstone", "glowstone", "_ore", "lodestone", "grindstone");
        java.util.function.Predicate<ItemStack> food = st -> st.has(net.minecraft.core.component.DataComponents.FOOD);
        java.util.function.Predicate<ItemStack> tools = ItemStack::isDamageableItem;
        java.util.function.Predicate<ItemStack> farm = st -> st.is(net.minecraft.tags.ItemTags.SAPLINGS) || idHas(st, "seeds", "wheat", "carrot", "potato", "beetroot", "sugar_cane", "pumpkin", "melon", "bone_meal", "flower", "tulip", "dandelion", "poppy", "orchid", "allium", "daisy", "cornflower", "lily", "rose", "sapling", "propagule");
        java.util.function.Predicate<ItemStack> dirt = st -> idHas(st, "dirt", "sand", "gravel", "clay", "mud", "grass_block", "podzol", "mycelium") && !idHas(st, "sandstone");
        java.util.function.Predicate<ItemStack> drops = st -> idHas(st, "bone", "string", "rotten_flesh", "gunpowder", "spider_eye", "ender_pearl", "slime_ball", "feather", "leather", "blaze_rod", "phantom_membrane", "arrow", "ink_sac");
        java.util.function.Predicate<ItemStack> red = st -> idHas(st, "redstone", "repeater", "comparator", "piston", "observer", "hopper", "dropper", "dispenser", "lever", "button", "pressure_plate", "rail", "tripwire", "daylight", "target");
        for (String k : new String[]{"wood", "hout", "logs", "planks", "timber", "lumber"}) CATS.put(k, wood);
        for (String k : new String[]{"ore", "ores", "erts", "ertsen", "gems", "gem", "edelstenen", "mineralen", "minerals", "metal", "metals", "ingots", "valuables", "kostbaar"}) CATS.put(k, ores);
        for (String k : new String[]{"stone", "stones", "steen", "stenen", "rock", "rocks", "cobble", "building", "bouw", "blocks", "blokken"}) CATS.put(k, stone);
        for (String k : new String[]{"food", "eten", "voedsel", "snacks", "kitchen", "keuken"}) CATS.put(k, food);
        for (String k : new String[]{"tools", "tool", "gereedschap", "weapons", "wapens", "armor", "armour", "harnas", "gear"}) CATS.put(k, tools);
        for (String k : new String[]{"farm", "farming", "seeds", "zaden", "plants", "planten", "flowers", "bloemen", "garden", "tuin", "crops", "saplings"}) CATS.put(k, farm);
        for (String k : new String[]{"dirt", "aarde", "sand", "zand", "gravel", "grind"}) CATS.put(k, dirt);
        for (String k : new String[]{"drops", "mob", "mobs", "loot", "monster"}) CATS.put(k, drops);
        for (String k : new String[]{"redstone"}) CATS.put(k, red);
    }
    static final Set<String> MISC = Set.of("misc", "miscellaneous", "other", "others", "rest", "overig", "overige", "diversen", "random", "junk", "stuff", "spullen", "everything", "alles");

    /** All chests within ROOM_R blocks with a sign on them (or right above/under them), with what the sign says. */
    static List<Labeled> chestRoom(net.minecraft.server.level.ServerLevel lv, BlockPos c) {
        Map<BlockPos, String> lab = new LinkedHashMap<>();
        for (BlockPos q : BlockPos.betweenClosed(c.offset(-ROOM_R, -4, -ROOM_R), c.offset(ROOM_R, 5, ROOM_R))) {
            if (!(lv.getBlockEntity(q) instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign)) continue;
            StringBuilder t = new StringBuilder();
            for (net.minecraft.world.level.block.entity.SignTextSlot slot : net.minecraft.world.level.block.entity.SignTextSlot.values())
                for (net.minecraft.network.chat.Component m : sign.getText(slot).getMessages(false)) t.append(' ').append(m.getString());
            String text = t.toString().trim().toLowerCase(Locale.ROOT);
            if (text.isEmpty()) continue;
            BlockState ss = lv.getBlockState(q);
            List<BlockPos> cand = new ArrayList<>();
            if (ss.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING)
                    && !(ss.getBlock() instanceof net.minecraft.world.level.block.CeilingHangingSignBlock)) {
                BlockPos att = q.relative(ss.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING).getOpposite());
                cand.add(att); cand.add(att.below()); cand.add(att.above());
            }
            cand.add(q.below()); cand.add(q.above());
            for (BlockPos k : cand) {
                BlockState cs = lv.getBlockState(k);
                if (!(cs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock) && !cs.is(net.minecraft.world.level.block.Blocks.BARREL)) continue;
                BlockPos ki = k.immutable();
                lab.merge(ki, text, (x, y) -> x + " " + y);
                if (cs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock && cs.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE)
                    lab.merge(ki.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(cs)).immutable(), text, (x, y) -> x + " " + y);   // the other half of a double chest
                break;
            }
        }
        List<Labeled> out = new ArrayList<>();
        lab.forEach((k, v) -> out.add(new Labeled(k, v)));
        return out;
    }
    static boolean inChestRoom(net.minecraft.server.level.ServerLevel lv, BlockPos at) { return chestRoom(lv, at).size() >= 2; }

    // ---------- matching an item to a sign: a score, the best sign wins
    static final Set<String> STOP = Set.of("and", "en", "the", "de", "het", "things", "stuff", "dingen", "spullen", "of", "van", "my", "our");
    static final java.util.function.Predicate<ItemStack> P_TOOLS = st -> st.isDamageableItem() && idHas(st, "pickaxe", "_axe", "shovel", "_hoe", "shears", "flint_and_steel", "fishing_rod", "brush", "carrot_on_a_stick", "warped_fungus_on_a_stick");
    static final java.util.function.Predicate<ItemStack> P_WEAPONS = st -> idHas(st, "sword", "bow", "crossbow", "trident", "mace", "helmet", "chestplate", "leggings", "boots", "shield", "horse_armor", "spear", "wolf_armor") && !idHas(st, "bowl");
    static final java.util.function.Predicate<ItemStack> P_WOODEN = st -> (idHas(st, "_stairs", "_slab", "_fence", "_door", "_trapdoor", "_sign", "_boat", "_raft", "_button", "_pressure_plate", "_shelf", "_hanging_sign", "_fence_gate")
            && idHas(st, "oak", "spruce", "birch", "jungle", "acacia", "cherry", "mangrove", "bamboo", "crimson", "warped")) || idHas(st, "stick", "bowl", "ladder", "chest", "barrel", "crafting_table", "composter", "lectern", "loom", "cartography", "fletching", "smithing", "bookshelf", "jukebox", "note_block", "beehive", "campfire");
    static final java.util.function.Predicate<ItemStack> P_STONE = st -> idHas(st, "_stairs", "_slab", "_wall", "_bricks", "_button", "_pressure_plate", "chiseled", "furnace", "stonecutter", "grindstone", "smoker", "lodestone")
            && idHas(st, "stone", "cobble", "deepslate", "brick", "andesite", "diorite", "granite", "tuff", "basalt", "blackstone", "furnace", "smoker", "grindstone", "stonecutter", "lodestone", "mud", "sandstone", "prismarine", "quartz", "purpur", "end_stone");
    static final java.util.function.Predicate<ItemStack> P_METAL = st -> !st.isDamageableItem() && idHas(st, "iron_bars", "chain", "bucket", "anvil", "cauldron", "hopper", "rail", "iron_door", "iron_trapdoor", "lantern", "minecart", "copper_bulb", "copper_grate", "lightning_rod", "heavy_weighted", "light_weighted", "iron_block", "gold_block", "copper_block", "cut_copper", "bell", "chainmail", "tripwire_hook");
    static final java.util.function.Predicate<ItemStack> P_HOSTILE = st -> idHas(st, "bone", "string", "rotten_flesh", "gunpowder", "spider_eye", "ender_pearl", "slime_ball", "blaze_rod", "phantom_membrane", "arrow", "magma_cream", "ghast_tear", "prismarine_shard", "prismarine_crystals", "breeze_rod", "wind_charge", "glow_ink_sac", "nautilus") && !idHas(st, "bone_meal", "bone_block", "_bow", "spectral");
    static final java.util.function.Predicate<ItemStack> P_FRIENDLY = st -> idHas(st, "leather", "feather", "_wool", "ink_sac", "rabbit_hide", "rabbit_foot", "turtle_scute", "armadillo_scute", "honeycomb", "honey_bottle", "milk_bucket", "goat_horn", "porkchop", "mutton", "beef", "chicken", "cod", "salmon") && !idHas(st, "cooked", "boots", "chestplate", "helmet", "leggings", "horse_armor", "glow_ink");
    static final java.util.function.Predicate<ItemStack> P_RARE = st -> !st.has(net.minecraft.core.component.DataComponents.FOOD) && (st.getRarity() != net.minecraft.world.item.Rarity.COMMON || idHas(st, "music_disc", "disc_fragment", "name_tag", "saddle", "nautilus_shell", "heart_of_the_sea", "totem", "trial_key", "echo_shard", "armor_trim", "pottery_sherd", "nether_star", "dragon", "elytra", "trident", "heavy_core", "ominous"));
    static final java.util.function.Predicate<ItemStack> P_NETHER = st -> idHas(st, "quartz", "glowstone", "soul_sand", "soul_soil", "nether_", "crimson", "warped", "blackstone", "shroomlight", "magma", "blaze_powder", "ghast", "gilded");
    static final java.util.function.Predicate<ItemStack> P_FLOWERS = st -> idHas(st, "tulip", "poppy", "dandelion", "orchid", "allium", "azure_bluet", "oxeye", "cornflower", "lily_of", "wither_rose", "sunflower", "lilac", "rose_bush", "peony", "torchflower", "pitcher", "petals", "wildflowers", "eyeblossom", "spore_blossom");
    static final java.util.function.Predicate<ItemStack> P_PLANTS = st -> idHas(st, "fern", "short_grass", "tall_grass", "vine", "lily_pad", "cactus", "bamboo", "sugar_cane", "moss", "azalea", "dripleaf", "seagrass", "sea_pickle", "mushroom", "leaves", "bush", "glow_berries", "sweet_berries", "hanging_roots", "cocoa", "chorus", "pale_hanging");
    /** Phrases that mean a kind of thing: "Stone things", "Hostile mob drops"... (score, kind) */
    static final Object[][] PHRASES = {
            {"weapons", 85, P_WEAPONS}, {"armour", 85, P_WEAPONS}, {"armor", 85, P_WEAPONS}, {"wapens", 85, P_WEAPONS}, {"harnas", 85, P_WEAPONS},
            {"tools", 85, P_TOOLS}, {"tool", 85, P_TOOLS}, {"gereedschap", 85, P_TOOLS},
            {"wooden things", 65, P_WOODEN}, {"wood things", 65, P_WOODEN}, {"houten", 65, P_WOODEN},
            {"stone things", 65, P_STONE}, {"stenen dingen", 65, P_STONE},
            {"metal things", 65, P_METAL}, {"metal", 60, P_METAL}, {"metaal", 60, P_METAL}, {"iron things", 65, P_METAL},
            {"hostile", 65, P_HOSTILE}, {"monster drops", 65, P_HOSTILE}, {"friendly", 65, P_FRIENDLY}, {"animal drops", 65, P_FRIENDLY},
            {"rare", 65, P_RARE}, {"finds", 50, P_RARE}, {"treasure", 65, P_RARE}, {"zeldzaam", 65, P_RARE},
            {"nether", 40, P_NETHER}, {"flowers", 40, P_FLOWERS}, {"bloemen", 40, P_FLOWERS}, {"plants", 40, P_PLANTS}, {"planten", 40, P_PLANTS},
            {"food", 40, (java.util.function.Predicate<ItemStack>) st -> st.has(net.minecraft.core.component.DataComponents.FOOD)},
            {"eten", 40, (java.util.function.Predicate<ItemStack>) st -> st.has(net.minecraft.core.component.DataComponents.FOOD)},
            {"valuables", 30, null}, {"valuable", 30, null}, {"kostbaar", 30, null}, {"mob drops", 20, (java.util.function.Predicate<ItemStack>) st -> P_HOSTILE.test(st) || P_FRIENDLY.test(st)}};

    static int lev(String a, String b) {
        int[] prev = new int[b.length() + 1], cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            int[] t = prev; prev = cur; cur = t;
        }
        return prev[b.length()];
    }
    static List<String> variants(String t) {
        List<String> v = new ArrayList<>(List.of(t));
        if (t.endsWith("ies") && t.length() > 4) v.add(t.substring(0, t.length() - 3) + "y");
        if (t.endsWith("es") && t.length() > 4) v.add(t.substring(0, t.length() - 2));
        if (t.endsWith("s") && t.length() > 3) v.add(t.substring(0, t.length() - 1));
        return v;
    }
    /** How well does this sign fit the item? 0 = not at all. Names beat kinds; tools/weapons signs beat the metal name (iron pickaxe -> Tools). */
    static double signScore(String label, ItemStack st) {
        String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
        String joined = id.replace("_", "");
        String[] seg = id.split("_");
        String lab = " " + label.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim() + " ";
        double best = 0;
        // kinds named by a phrase ("stone things", "hostile mob drops", "weapons & armour")
        Set<String> phraseWords = new HashSet<>();
        for (Object[] ph : PHRASES) {
            String k = (String) ph[0];
            if (!lab.contains(" " + k + " ")) continue;
            phraseWords.addAll(Arrays.asList(k.split(" ")));
            @SuppressWarnings("unchecked") java.util.function.Predicate<ItemStack> pr = (java.util.function.Predicate<ItemStack>) ph[2];
            boolean hit = pr != null ? pr.test(st) : CATS.get("valuables").test(st);
            if (hit) best = Math.max(best, (Integer) ph[1]);
        }
        String[] toks = lab.trim().split(" ");
        int counted = 0, matched = 0; double nameBest = 0;
        for (String t : toks) {
            if (t.length() < 3 || STOP.contains(t)) continue;
            counted++;
            double sc = 0;
            for (String v : variants(t)) {
                if (v.equals(id) || v.equals(joined)) sc = Math.max(sc, 100);
                for (int i = 0; i < seg.length; i++) if (seg[i].equals(v)) sc = Math.max(sc, i == seg.length - 1 ? 62 : 58);
                if (v.length() >= 5 && joined.contains(v)) sc = Math.max(sc, 45);
                if (v.length() >= 5) {
                    int tol = v.length() >= 8 ? 2 : 1;
                    if (lev(v, joined) <= tol) sc = Math.max(sc, 90);
                    for (String sg : seg) if (sg.length() >= 4 && lev(v, sg) <= tol) sc = Math.max(sc, 52);
                }
            }
            if (sc == 0 && !phraseWords.contains(t) && CATS.containsKey(t) && CATS.get(t).test(st)) sc = 30;
            if (sc > 0) matched++;
            nameBest = Math.max(nameBest, sc);
        }
        if (counted > 0 && nameBest > 0) best = Math.max(best, nameBest * (0.6 + 0.4 * matched / counted));
        return best;
    }
    static boolean isMisc(String label) {
        for (String w : label.split("[^a-z0-9_]+")) if (MISC.contains(w)) return true;
        return false;
    }
    /** Where does this item go? 1. the best fitting sign, 2. a chest that already has it, 3. a misc chest. */
    static BlockPos target(net.minecraft.server.level.ServerLevel lv, List<Labeled> room, ItemStack st) {
        BlockPos sp = specific(lv, room, st);
        if (sp != null) return sp;
        for (Labeled l : room)
            if (lv.getBlockEntity(l.pos()) instanceof net.minecraft.world.Container c && hasRoom(lv, l.pos(), st))
                for (int i = 0; i < c.getContainerSize(); i++) if (ItemStack.isSameItemSameComponents(c.getItem(i), st)) return l.pos();
        for (Labeled l : room) if (isMisc(l.label()) && hasRoom(lv, l.pos(), st)) return l.pos();
        return null;
    }
    static boolean signFits(String label, ItemStack st) { return signScore(label, st) >= 30; }
    static BlockPos specific(net.minecraft.server.level.ServerLevel lv, List<Labeled> room, ItemStack st) {
        BlockPos best = null; double bs = 29.9;
        for (Labeled l : room) {
            double sc = signScore(l.label(), st);
            if (sc > bs && hasRoom(lv, l.pos(), st)) { bs = sc; best = l.pos(); }
        }
        return best;
    }
    /**
     * A chest and everything its hoppers feed: the chest (both halves), the hopper under it, the container that hopper
     * empties into, its hopper, and so on down. That is where a chest's things end up when it overflows or drains.
     */
    static List<BlockPos> chain(net.minecraft.server.level.ServerLevel lv, BlockPos start) {
        List<BlockPos> out = new ArrayList<>(); Deque<BlockPos> todo = new ArrayDeque<>(); todo.add(start.immutable());
        while (!todo.isEmpty() && out.size() < 24) {
            BlockPos q = todo.poll();
            if (out.contains(q) || Math.abs(q.getY() - start.getY()) > 32 || !(lv.getBlockEntity(q) instanceof net.minecraft.world.Container)) continue;
            out.add(q);
            BlockState bs = lv.getBlockState(q);
            if (bs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock && bs.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE)
                todo.add(q.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(bs)).immutable());
            if (bs.getBlock() instanceof net.minecraft.world.level.block.HopperBlock)           // a hopper empties into what it points at
                todo.add(q.relative(bs.getValue(net.minecraft.world.level.block.HopperBlock.FACING)).immutable());
            BlockState below = lv.getBlockState(q.below());
            if (below.getBlock() instanceof net.minecraft.world.level.block.HopperBlock) todo.add(q.below().immutable());   // a hopper under it pulls from it
        }
        return out;
    }

    static boolean hasRoom(net.minecraft.server.level.ServerLevel lv, BlockPos pos, ItemStack st) {
        if (!(lv.getBlockEntity(pos) instanceof net.minecraft.world.Container c)) return false;
        for (int i = 0; i < c.getContainerSize(); i++) {
            ItemStack in = c.getItem(i);
            if (in.isEmpty() || ItemStack.isSameItemSameComponents(in, st) && in.getCount() < in.getMaxStackSize()) return true;
        }
        return false;
    }
    /** Is this item in the wrong chest? Only when another chest's sign fits clearly better. */
    static boolean misplaced(net.minecraft.server.level.ServerLevel lv, List<Labeled> room, Labeled here, ItemStack st) {
        double mine = signScore(here.label(), st);
        BlockPos t = specific(lv, room, st);
        if (t == null || t.equals(here.pos())) return false;
        String tl = room.stream().filter(l -> l.pos().equals(t)).map(Labeled::label).findFirst().orElse("");
        return !tl.equals(here.label()) && signScore(tl, st) > mine + 5;
    }
    static boolean keep(ItemStack st) { return st.is(Items.TORCH) || isPipBow(st); }   // its own torches stay in the bag

    /** Fly from chest to chest and put each thing from the bag where its sign says. */
    void sortBag(ServerPlayer p, boolean auto) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        List<Labeled> room = chestRoom(lv, p.blockPosition());
        if (room.size() < 1) { if (!auto) say(p, "I don't see any chests with signs here. Put a sign on each chest (like Wood, Ores, Food, Misc) and I'll sort for you!"); return; }
        Map<BlockPos, Integer> plan = new LinkedHashMap<>();
        int left = 0;
        SimpleContainer b = bag(p);
        for (int i = 0; i < b.getContainerSize(); i++) {
            ItemStack st = b.getItem(i);
            if (st.isEmpty() || keep(st)) continue;
            BlockPos t = target(lv, room, st);
            if (t == null) left += st.getCount(); else plan.merge(t, st.getCount(), Integer::sum);
        }
        if (plan.isEmpty()) { if (!auto) say(p, left > 0 ? "I can't find a chest with a fitting sign for my things. A chest with a \"Misc\" sign would help!" : "My bag has nothing to sort."); return; }
        List<Spot> spots = new ArrayList<>();
        plan.keySet().forEach(k -> spots.add(new Spot(k, "sort", Items.CHEST)));
        startTrip(p, spots);
        PlantJob j = planting.get(p.getUUID()); j.kind = "sort"; j.auto = auto;
        if (auto) note(p, "Ooh, a chest room! Let me put my things where the signs say.");
        else say(p, "Sorting my bag into the chests by their signs!");
    }

    /** Tidy up: take things out of chests whose sign says they belong elsewhere, then sort them. */
    /** Tidying moves other people's things too, so it asks first: "I'd move 12 things... shall I?" */
    final Map<UUID, Long> tidyAsked = new HashMap<>();
    static final Pattern YES_Q = Pattern.compile("^(yes|yeah|yep|ja|jawel|jazeker|ok|oke|okay|sure|do it|doe maar|go|go ahead|ga je gang|prima|graag)\\b");
    static final Pattern NO_Q = Pattern.compile("^(no|nope|nee|niet|laat maar|never mind|stop)\\b");
    void askTidy(ServerPlayer p) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        List<Labeled> room = chestRoom(lv, p.blockPosition());
        if (room.size() < 2) { say(p, "I need a few chests with signs to tidy up. Put signs on them first!"); return; }
        int n = 0; Map<String, Integer> ex = new LinkedHashMap<>();
        for (Labeled l : room)
            if (lv.getBlockEntity(l.pos()) instanceof net.minecraft.world.Container c)
                for (int i = 0; i < c.getContainerSize(); i++) {
                    ItemStack st = c.getItem(i);
                    if (st.isEmpty() || !misplaced(lv, room, l, st)) continue;
                    n += st.getCount();
                    BlockPos t = specific(lv, room, st);
                    String to = room.stream().filter(x -> x.pos().equals(t)).map(Labeled::label).findFirst().orElse("?");
                    ex.merge(st.getHoverName().getString().toLowerCase(Locale.ROOT) + " from " + Travel.cap(l.label()) + " to " + Travel.cap(to), st.getCount(), Integer::sum);
                }
        if (n == 0) { say(p, "Everything is already in the right chest!"); return; }
        StringBuilder e = new StringBuilder();
        for (var x : ex.entrySet()) { if (e.length() > 120) { e.append(", ..."); break; } e.append(e.length() > 0 ? ", " : "").append(x.getValue()).append(" ").append(x.getKey()); }
        tidyAsked.put(p.getUUID(), System.currentTimeMillis());
        say(p, "I'd move " + n + " thing" + (n != 1 ? "s" : "") + " to the right chests (" + e + "). Shall I? Say yes or no.");
    }
    void tidyRoom(ServerPlayer p) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        List<Labeled> room = chestRoom(lv, p.blockPosition());
        if (room.size() < 2) { say(p, "I need a few chests with signs to tidy up. Put signs on them first!"); return; }
        List<Spot> spots = new ArrayList<>();
        for (Labeled l : room)
            if (lv.getBlockEntity(l.pos()) instanceof net.minecraft.world.Container c) {
                for (int i = 0; i < c.getContainerSize(); i++)
                    if (!c.getItem(i).isEmpty() && misplaced(lv, room, l, c.getItem(i))) { spots.add(new Spot(l.pos(), "collect", Items.CHEST)); break; }
            }
        if (spots.isEmpty()) { say(p, "Everything is already in the right chest!"); sortBag(p, true); return; }
        spots.add(new Spot(p.blockPosition(), "sortnow", Items.CHEST));
        startTrip(p, spots);
        // collecting first, sorting after: keep that order (startTrip orders by distance)
        PlantJob j = planting.get(p.getUUID());
        List<Spot> ordered = new ArrayList<>(j.spots); Spot last = ordered.stream().filter(sp -> sp.feature().equals("sortnow")).findFirst().get();
        ordered.remove(last); ordered.add(last); j.spots.clear(); j.spots.addAll(ordered);
        j.kind = "tidy";
        say(p, "Tidying up! I'll take out what's in the wrong chest and put it where the signs say.");
    }

    /** Auto-sort: in a chest room with things in the bag, it sorts by itself (now and then). */
    final Map<UUID, Long> lastSort = new HashMap<>();
    void autoSortStep(ServerPlayer p) {
        if (!cfg.autoSort || planting.containsKey(p.getUUID())) return;
        if (System.currentTimeMillis() - lastSort.getOrDefault(p.getUUID(), 0L) < 20_000) return;
        SimpleContainer b = bag(p);
        boolean any = false;
        for (int i = 0; i < b.getContainerSize() && !any; i++) any = !b.getItem(i).isEmpty() && !keep(b.getItem(i));
        if (!any) return;
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        if (!inChestRoom(lv, p.blockPosition())) return;
        lastSort.put(p.getUUID(), System.currentTimeMillis());
        sortBag(p, true);
    }

    static final int HOME_SAFE = 40;
    static final Pattern HOME_WORD = Pattern.compile("home|thuis|huis|house|base|basis|mansion|villa|hut|camp|kamp");
    /** Name of any player's saved home-like place within HOME_SAFE blocks, or null. */
    String nearHome(BlockPos q) {
        for (PlayerData pdx : data.values())
            for (Map.Entry<String, int[]> e : pdx.places.entrySet()) {
                int[] v = e.getValue();
                if (HOME_WORD.matcher(e.getKey().toLowerCase(Locale.ROOT)).find()
                        && Math.abs(v[0] - q.getX()) <= HOME_SAFE && Math.abs(v[2] - q.getZ()) <= HOME_SAFE) return "'" + e.getKey() + "'";
            }
        return null;
    }

    /** Flies to the nearest chest or barrel and empties its bag into it. */
    void depositBag(ServerPlayer p) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        if (bag(p).isEmpty()) { say(p, "My bag is empty!"); return; }
        BlockPos found = null; double best = 1e9;
        for (BlockPos q : BlockPos.betweenClosed(p.blockPosition().offset(-6, -3, -6), p.blockPosition().offset(6, 3, 6))) {
            BlockState bs = lv.getBlockState(q);
            if ((bs.is(net.minecraft.world.level.block.Blocks.CHEST) || bs.is(net.minecraft.world.level.block.Blocks.BARREL) || bs.is(net.minecraft.world.level.block.Blocks.TRAPPED_CHEST))
                    && q.distSqr(p.blockPosition()) < best) { best = q.distSqr(p.blockPosition()); found = q.immutable(); }
        }
        if (found == null) { say(p, "I don't see a chest or barrel nearby."); return; }
        startTrip(p, List.of(new Spot(found, "deposit", Items.CHEST)));
        say(p, "I'll put my things in the chest.");
    }

    /** Moves a stack into a container (fill matching stacks first, then empty slots); returns what did not fit. */
    static ItemStack insert(net.minecraft.world.Container c, ItemStack st) {
        for (int pass = 0; pass < 2 && !st.isEmpty(); pass++)
            for (int i = 0; i < c.getContainerSize() && !st.isEmpty(); i++) {
                ItemStack in = c.getItem(i);
                if (pass == 0 && !in.isEmpty() && ItemStack.isSameItemSameComponents(in, st) && in.getCount() < in.getMaxStackSize()) {
                    int n = Math.min(st.getCount(), in.getMaxStackSize() - in.getCount()); in.grow(n); st.shrink(n);
                } else if (pass == 1 && in.isEmpty() && c.canPlaceItem(i, st)) { c.setItem(i, st.copy()); st.setCount(0); }
            }
        return st;
    }

    void setAutoLight(ServerPlayer p, boolean on) {
        pd(p).autoLight = on; saveData();
        say(p, on ? "I'll light your way when it gets dark!" : "Okay, no more automatic torches.");
    }

    /** Auto-light: in the dark (caves, night) a torch near the player every few blocks, from the player's torches first. */
    void autoLightStep(ServerPlayer p) {
        net.minecraft.server.level.ServerLevel lv = (net.minecraft.server.level.ServerLevel) p.level();
        BlockPos at = p.blockPosition();
        net.minecraft.core.Direction dd = digDir(p);
        boolean tunnel = dd != null && inTunnel(lv, at, dd);
        if (dd == null && (inTunnel(lv, at, net.minecraft.core.Direction.NORTH) || inTunnel(lv, at, net.minecraft.core.Direction.EAST))) return;   // in a tunnel but not moving yet: wait, never a torch mid-tunnel
        if (!tunnel && lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, at) > 3) return;               // already some torch light
        if (lv.canSeeSky(at.above()) && lv.getSkyDarken() < 4) return;   // daylight outside (underground or under a roof it still works)
        if (countPlayer(p, Items.TORCH) + count(bag(p), Items.TORCH) == 0) return;
        net.minecraft.core.Direction dir = digDir(p);
        if (dir != null && inTunnel(lv, at, dir)) {
            // strip mining: wall torches on the RIGHT of the dig direction, so on the way back they are on your left
            if (lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, at) > STRIP_LIGHT) return;
            net.minecraft.core.Direction right = dir.getClockWise(), face = right.getOpposite();
            for (int back = 0; back <= 2; back++)
                for (int up : new int[]{1, 0}) {
                    BlockPos q = at.relative(dir.getOpposite(), back).above(up);
                    if (wallTorchSpot(lv, q, face)) {
                        startTrip(p, List.of(new Spot(q, "wall:" + face.getSerializedName(), Items.TORCH)));
                        planting.get(p.getUUID()).auto = true;
                        return;
                    }
                }
            return;                     // no right wall here (side opening): wait a step, never mid-tunnel
        }
        for (int[] o : new int[][]{{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {-1, -1}}) {
            BlockPos q = at.offset(o[0], 0, o[1]);
            if (torchSpot(lv, q)) {
                startTrip(p, List.of(new Spot(q, "torch", Items.TORCH)));
                planting.get(p.getUUID()).auto = true;
                return;
            }
        }
    }

    static void next(PlantJob j) { j.idx++; j.phase = 0; j.timer = 0; }

    void endPlanting(ServerPlayer p, Allay a, boolean finished) {
        PlantJob j = planting.remove(p.getUUID());
        a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        if (!hiding.containsKey(a.getUUID())) a.setNoAi(false);
        if (!finished || j == null) return;
        if ("sort".equals(j.kind) || "tidy".equals(j.kind)) {
            int left = 0; SimpleContainer b = bag(p);
            for (int i = 0; i < b.getContainerSize(); i++) if (!b.getItem(i).isEmpty() && !keep(b.getItem(i))) left += b.getItem(i).getCount();
            java.util.function.Consumer<String> out = j.auto ? t -> note(p, t) : t -> say(p, t);
            out.accept((j.done > 0 ? (j.kind.equals("tidy") ? "All tidy! " : "") + "Put " + j.done + " item" + (j.done != 1 ? "s" : "") + " in the right chests." : j.kind.equals("tidy") ? "All tidy!" : "Nothing needed sorting.")
                    + (left > 0 ? " I kept " + left + " thing" + (left != 1 ? "s" : "") + " I had no chest for. A chest with a \"Misc\" sign would help!" : ""));
            return;
        }
        if (j.pathLen > 0) {
            say(p, j.outOfTorches ? "I ran out of torches after " + j.done + " on the path to " + j.pathTo + ". Bring me more torches and ask again!"
                    : "Torch path to " + j.pathTo + " is done: " + j.done + " torches over " + j.pathLen + " blocks. Just follow the torches!");
            return;
        }
        if (!j.spots.isEmpty() && j.spots.get(0).chop()) {
            boolean replanted = j.spots.stream().anyMatch(Spot::replant);
            say(p, j.done > 0 ? "Chopped " + j.done + " log" + (j.done != 1 ? "s" : "") + " into my bag" + (replanted ? " and planted a new sapling." : ".") : "Hmm, that tree was already gone.");
        } else if (!j.spots.isEmpty() && j.spots.get(0).deposit()) {
            say(p, j.done > 0 ? "Put " + j.done + " items in the chest." : "The chest is full, or my bag is empty.");
        } else if (!j.spots.isEmpty() && j.spots.get(0).torch() && j.spots.size() == 1 && j.auto) {
            // automatic torch: no chatter
        } else if (!j.spots.isEmpty() && j.spots.get(0).torch()) {
            List<String> src = new ArrayList<>();
            if (j.fromPlayer > 0) src.add(j.fromPlayer + " of yours");
            if (j.fromBag > 0) src.add(j.fromBag + " from my bag");
            String msg = j.done > 0 ? "Placed " + j.done + " torch" + (j.done != 1 ? "es" : "") + " (" + String.join(" and ", src) + ")." : "I couldn't place a torch here.";
            if (j.outOfTorches) msg += " Now I'm out of torches.";
            note(p, msg);
        } else note(p, j.done > 0 ? "There, a little more beautiful! (" + j.done + " plants)" : "I found no natural grass to decorate here.");
    }

    // ------------------------------------------------------------------ spirits
    /** Trailer helper: give = hand the held item to the nearest free allay (like a right-click), bag = open the bag, swing = arm swing. */
    public String demo(String what, String name) {
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        if (p == null) return "no player " + name;
        switch (what) {
            case "give" -> {
                Allay a = p.level().getEntitiesOfClass(Allay.class, p.getBoundingBox().inflate(6), this::bondable).stream()
                        .min(Comparator.comparingDouble(x -> x.distanceToSqr(p))).orElse(null);
                if (a == null) return "no free allay near " + name;
                ItemStack hand = p.getMainHandItem();
                if (hand.isEmpty()) return name + " holds nothing";
                p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
                a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, hand.copyWithCount(1));
                hand.shrink(1);
                a.getBrain().setMemory(MemoryModuleType.LIKED_PLAYER, p.getUUID());
                run("execute at " + a.getStringUUID() + " run playsound minecraft:entity.allay.item_given neutral @a ~ ~ ~ 1 1");
                onGive(p, a);
                return "given";
            }
            case "bag" -> { openBag(p); return "bag opened"; }
            case "gear" -> { openGear(p); return "gear opened"; }
            case "swing" -> { p.swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true); return "swung"; }
            default -> { return "unknown demo " + what; }
        }
    }

    // ------------------------------------------------------------------ getting hurt
    /** Companion allays that were "knocked out" and hide high up until the fight is over: uuid -> calm seconds. */
    final Map<UUID, Integer> hiding = new HashMap<>();

    boolean isCompanion(Entity e) { return e instanceof Allay a && a.entityTags().contains(TAG); }

    /** Players (also their owner) and its own arrows never hurt a companion; monsters, explosions, fire etc. do. */
    public boolean allowDamage(net.minecraft.world.entity.LivingEntity e, net.minecraft.world.damagesource.DamageSource src) {
        if (e instanceof net.minecraft.world.entity.player.Player && src.getDirectEntity() != null && src.getDirectEntity().entityTags().contains("ac_arrow")) return false;   // its arrows never hurt players
        if (!isCompanion(e)) return true;
        if (hiding.containsKey(e.getUUID())) return false;
        ServerPlayer holder = server.getPlayerList().getPlayers().stream().filter(p -> isCompanionOf((Allay) e, p)).findFirst().orElse(null);
        if (arms.blocks(holder, (Allay) e, src, 1f)) return false;
        if (src.getEntity() instanceof net.minecraft.world.entity.player.Player) return false;
        if (src.is(net.minecraft.tags.DamageTypeTags.IS_FIRE)) return false;
        if (src.is(net.minecraft.world.damagesource.DamageTypes.IN_WALL) || src.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING)) {
            ServerPlayer owner = server.getPlayerList().getPlayers().stream().filter(p -> isCompanionOf((Allay) e, p)).findFirst().orElse(null);
            safeTp((Allay) e, e.getX(), e.getY(), e.getZ(), owner);
            return false;
        }      // fire and lava never hurt it
        if (src.getDirectEntity() != null && src.getDirectEntity().entityTags().contains("ac_arrow")) return false;
        return true;
    }

    /** Instead of dying, the companion flies up and waits until the battle is over. */
    public boolean allowDeath(net.minecraft.world.entity.LivingEntity e, net.minecraft.world.damagesource.DamageSource src) {
        if (!isCompanion(e)) return true;
        if (src.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) { hiding.remove(e.getUUID()); return true; }   // /kill still works
        Allay a = (Allay) e;
        a.setHealth(a.getMaxHealth()); a.clearFire();
        hiding.put(a.getUUID(), 0);
        releaseTaunts(a);
        a.setNoAi(true); a.setNoGravity(true);
        if (isPipBow(a.getMainHandItem())) a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        run("execute at " + a.getStringUUID() + " run particle minecraft:cloud ~ ~0.4 ~ 0.3 0.3 0.3 0.02 12");
        for (ServerPlayer p : server.getPlayerList().getPlayers())
            if (isCompanionOf(a, p)) note(p, "Ouch! I'm flying up high until the fight is over.");
        return false;
    }

    void hide(ServerPlayer p, Allay a) {
        net.minecraft.server.level.ServerLevel hl = (net.minecraft.server.level.ServerLevel) p.level();
        double hy = p.getY() + 1.1;
        while (hy < Math.min(p.getY() + 10, hl.getMaxY() - 2) && fits(hl, a, p.getX(), hy + 0.5, p.getZ())) hy += 0.5;
        safeTp(a, p.getX(), hy, p.getZ(), p);
        a.clearFire(); a.setHealth(a.getMaxHealth());
        boolean calm = p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(12),
                m -> m.isAlive() && m.distanceToSqr(p) < 12 * 12 && p.hasLineOfSight(m)).isEmpty();   // monsters you can't see don't count
        int n = calm ? hiding.get(a.getUUID()) + 1 : 0;
        if (n < 5) { hiding.put(a.getUUID(), n); return; }
        hiding.remove(a.getUUID());
        a.setNoAi(false); a.setNoGravity(false);
        safeTp(a, p.getX() + 1, p.getY() + 1.5, p.getZ() + 1, p);
        run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~ ~ 0.4 0.4 0.4 0.03 15");
        note(p, "Phew, it's safe again. I'm back!");
    }

    /** Any loaded companion of this player, in any dimension. */
    Allay findAnywhere(ServerPlayer p) {
        Allay main = byId(pd(p));
        if (main != null) return main;
        for (net.minecraft.server.level.ServerLevel lv : server.getAllLevels())
            for (Entity e : lv.getAllEntities())
                if (e instanceof Allay a && a.isAlive() && isCompanionOf(a, p)) return a;
        return null;
    }

    static boolean isPipBow(ItemStack s) {
        if (!s.is(Items.BOW) || !s.has(net.minecraft.core.component.DataComponents.CUSTOM_DATA)) return false;
        return s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().contains("allay_companions_bow");
    }

    /** Shoots an arrow at the nearest monster close to the player (one per second), holding a bow while fighting. */
    /** Mobs it drew to itself (mob -> allay), kept on it while the fight lasts. */
    final Map<UUID, UUID> taunted = new HashMap<>();
    final Map<UUID, Long> lastTauntSay = new HashMap<>(), lastRescueSay = new HashMap<>();

    /**
     * Self-defence only: it shoots monsters that are after IT, never the ones after you.
     * When two or more monsters come for you, it draws one (never a creeper) to itself, so it helps a little,
     * but you still have to fight yourself.
     */
    void defend(ServerPlayer p, Allay a) {
        if (!cfg.allowDefend || "stay".equals(pd(p).mode)) return;
        int r = Math.max(4, cfg.defendRange);
        List<Monster> near = p.level().getEntitiesOfClass(Monster.class, p.getBoundingBox().inflate(r), Monster::isAlive);
        // keep a drawn mob on itself (the mob's own AI likes to switch back to the player)
        for (Monster m : near)
            if (a.getUUID().equals(taunted.get(m.getUUID())) && m.getTarget() != a) m.setTarget(a);
        taunted.keySet().removeIf(id -> near.stream().noneMatch(m -> m.getUUID().equals(id)));
        boolean busy = near.stream().anyMatch(m -> m.getTarget() == a);
        long onPlayer = near.stream().filter(m -> m.getTarget() == p).count();
        // a wither skeleton is too dangerous to leave to you alone: it draws the one it sees, even before it comes for you
        Monster wither = busy ? null : near.stream().filter(m -> m instanceof net.minecraft.world.entity.monster.skeleton.WitherSkeleton
                && (m.getTarget() == p || m.getTarget() == null) && a.hasLineOfSight(m)).min(Comparator.comparingDouble(m -> m.distanceToSqr(p))).orElse(null);
        if (wither != null) {
            wither.setTarget(a);
            taunted.put(wither.getUUID(), a.getUUID());
            if (System.currentTimeMillis() - lastTauntSay.getOrDefault(p.getUUID(), 0L) > 30_000) {
                lastTauntSay.put(p.getUUID(), System.currentTimeMillis());
                note(p, "A wither skeleton! Its blade withers you, so stay out of its reach. I'll keep it looking at me, hit it from behind!");
            }
            busy = true;
        }
        if (!busy && onPlayer >= 2) {
            Monster pick = near.stream().filter(m -> m.getTarget() == p && !(m instanceof net.minecraft.world.entity.monster.Creeper) && a.hasLineOfSight(m))
                    .min(Comparator.comparingDouble(m -> m.distanceToSqr(a))).orElse(null);
            if (pick != null) {
                pick.setTarget(a);
                taunted.put(pick.getUUID(), a.getUUID());
                if (System.currentTimeMillis() - lastTauntSay.getOrDefault(p.getUUID(), 0L) > 30_000) {
                    lastTauntSay.put(p.getUUID(), System.currentTimeMillis());
                    note(p, "Hey " + pick.getName().getString().toLowerCase(Locale.ROOT) + ", over here! I'll keep this one busy, you take the rest!");
                }
            }
        }
        Monster target = near.stream().filter(m -> m.getTarget() == a && a.hasLineOfSight(m))
                .min(Comparator.comparingDouble(m -> m.distanceToSqr(a))).orElse(null);
        // three hearts or less: it fights for you too, the monster closest to you first
        if (p.getHealth() <= 6f) {
            Monster rescue = near.stream().filter(m -> m.getTarget() == p && a.hasLineOfSight(m))
                    .min(Comparator.comparingDouble(m -> m.distanceToSqr(p))).orElse(null);
            if (rescue != null) {
                target = rescue;
                if (System.currentTimeMillis() - lastRescueSay.getOrDefault(p.getUUID(), 0L) > 30_000) {
                    lastRescueSay.put(p.getUUID(), System.currentTimeMillis());
                    note(p, "You're badly hurt! I'm fighting with you now, get some health back!");
                }
            }
        }
        ItemStack hand = a.getMainHandItem();
        if (target == null) {
            if (isPipBow(hand)) a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, ItemStack.EMPTY);
            return;
        }
        if (hand.isEmpty()) {
            ItemStack bow = new ItemStack(Items.BOW);
            net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag(); t.putBoolean("allay_companions_bow", true);
            bow.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(t));
            a.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, bow);
        }
        arrow(p, a, target, 2.5);
    }

    /** An arrow from the allay at a monster: its own, so the monster gets angry at the allay, not at you. */
    void arrow(ServerPlayer p, Allay a, net.minecraft.world.entity.LivingEntity target, double dmg) {
        double sx = a.getX(), sy = a.getY() + 0.5, sz = a.getZ();
        double tx = target.getX(), ty = target.getY() + target.getBbHeight() * 0.6, tz = target.getZ();
        double dx = tx - sx, dy = ty - sy, dz = tz - sz, dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < 0.5) return;
        double speed = 2.0, time = dist / speed;
        dy += 0.5 * 0.05 * time * time;                       // aim a bit high against arrow gravity
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double vx = dx / len * speed, vy = dy / len * speed, vz = dz / len * speed;
        int[] u = UUIDUtil.uuidToIntArray(a.getUUID());      // its own arrows: the mob stays angry at the allay, not at you
        a.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.position());
        run(String.format(Locale.ROOT, "execute in %s run summon minecraft:arrow %.2f %.2f %.2f {Motion:[%.3f,%.3f,%.3f],pickup:0b,damage:%.1fd,Owner:[I;%d,%d,%d,%d],Tags:[\"ac_arrow\"]}",
                p.level().dimension().identifier(), sx + dx / dist * 0.9, sy + dy / dist * 0.9, sz + dz / dist * 0.9, vx, vy, vz, dmg, u[0], u[1], u[2], u[3]));
        run(String.format(Locale.ROOT, "execute in %s run playsound minecraft:entity.skeleton.shoot neutral @a %.1f %.1f %.1f 0.7 1.6",
                p.level().dimension().identifier(), sx, sy, sz));
    }

    /** When it flies up to hide, the mobs it drew go back to whoever they like. */
    void releaseTaunts(Allay a) {
        for (Monster m : a.level().getEntitiesOfClass(Monster.class, a.getBoundingBox().inflate(32), m -> m.getTarget() == a)) m.setTarget(null);
        taunted.entrySet().removeIf(e -> {
            if (!a.getUUID().equals(e.getValue())) return false;
            if (a.level() instanceof net.minecraft.server.level.ServerLevel sl && sl.getEntity(e.getKey()) instanceof Monster m && m.getTarget() == a) m.setTarget(null);
            return true;
        });
    }

    // Spirits are summoned when a player comes near their spot (the chunk is loaded then), and only once:
    // a spot whose spirit was befriended is remembered in spirits_used.json.
    final Set<String> usedSpirits = new HashSet<>();
    static String key(int[] s) { return s[0] + "," + s[1] + "," + s[2]; }

    void loadUsedSpirits() {
        try { Path f = dir.resolve("spirits_used.json"); if (Files.exists(f)) usedSpirits.addAll(Arrays.asList(gson.fromJson(Files.readString(f), String[].class))); }
        catch (Exception e) { AllayCompanions.LOG.warn("Could not read spirits_used.json", e); }
    }
    void saveUsedSpirits() {
        try { Files.writeString(dir.resolve("spirits_used.json"), gson.toJson(usedSpirits)); }
        catch (Exception e) { AllayCompanions.LOG.error("Could not save spirits_used.json", e); }
    }

    void spawnSpirits(ServerPlayer p) {
        if (!p.level().dimension().equals(net.minecraft.world.level.Level.OVERWORLD)) return;
        for (int[] s : cfg.spirits) {
            if (usedSpirits.contains(key(s))) continue;
            double dx = s[0] + .5 - p.getX(), dz = s[2] + .5 - p.getZ();
            if (dx * dx + dz * dz > 48 * 48) continue;
            net.minecraft.world.phys.AABB box = new net.minecraft.world.phys.AABB(s[0] - 4, s[1] - 4, s[2] - 4, s[0] + 5, s[1] + 5, s[2] + 5);
            if (!p.level().getEntitiesOfClass(Allay.class, box, a -> a.entityTags().contains(SPIRIT)).isEmpty()) continue;
            run(String.format(Locale.ROOT, "execute in minecraft:overworld run summon minecraft:allay %.1f %.1f %.1f {Tags:[\"%s\"],NoAI:1b,PersistenceRequired:1b,Invulnerable:1b}",
                    s[0] + .5, s[1] + .5, s[2] + .5, SPIRIT));
        }
    }

    void markSpiritUsed(Allay a) {
        for (int[] s : cfg.spirits)
            if (a.distanceToSqr(s[0] + .5, s[1] + .5, s[2] + .5) < 12 * 12) { usedSpirits.add(key(s)); saveUsedSpirits(); return; }
    }

    /** Removes the current spirits and makes every configured spot available again; they appear when a player comes near. */
    public int placeSpirits() {
        run("kill @e[type=minecraft:allay,tag=" + SPIRIT + "]");
        usedSpirits.clear(); saveUsedSpirits();
        return cfg.spirits.size();
    }

    public void addSpiritHere(ServerPlayer p) {
        int[] s = {p.getBlockX(), p.getBlockY() + 1, p.getBlockZ()};
        cfg.spirits.add(s);
        cfg.save(cfgFile);
        usedSpirits.remove(key(s));
        spawnSpirits(p);
    }
}
