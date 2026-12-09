package nl.studiodrikus.allaycompanions.minds;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.WalkTarget;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.golem.IronGolem;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Witch;
import net.minecraft.world.entity.monster.illager.AbstractIllager;
import net.minecraft.world.entity.monster.illager.Pillager;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.entity.monster.spider.Spider;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.monster.zombie.ZombifiedPiglin;
import net.minecraft.world.entity.npc.villager.AbstractVillager;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import nl.studiodrikus.allaycompanions.AllayCompanions;
import nl.studiodrikus.allaycompanions.mixin.MobAccessor;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Byxin Minds: smarter mobs, built on ByxIn's layers (in one mod, no AI server, no waiting):
 *
 *  reflexes    every tick, no thinking: away from a hissing creeper or lit TNT, sidestep arrows (like reflex_node)
 *  senses      fair perception: what a mob sees, hears (mining, fighting, sprinting) and smells (blood when you are
 *              hurt). Out of sight it goes to where it last saw or heard you; it never knows where you are behind a wall
 *  world model per mob and per squad: target distance, health, shield, bow, height, facing, squad size, mission
 *  hyphae      the tactics are behaviour trees (.bt.json, the ByxIn Hyphae format) read from data/allay_companions/hyphae
 *  hive        a squad per player: a leader, roles (tank, flanker, marksman, sapper, support), a mission
 *              (surround, press, ambush, regroup) and morale
 *  cerebellum  what worked against each player is remembered (and saved): the squad's next mission leans that way
 *  villages    a hurt or frightened villager raises the alarm: the others flee together, golems come to fight
 *  animals     a herd flees together, away from what hurt one of them; wild wolves hunt as a pack
 *
 * Mobs never break or place blocks.
 */
public final class Minds {
    final MinecraftServer server;
    long tick;
    public boolean enabled = true;
    public int radius = 48;

    public static Minds INSTANCE;
    public Minds(MinecraftServer server) {
        INSTANCE = this;
        this.server = server;
        loadTrees();
        loadCerebellum();
    }
    public long now() { return tick; }
    /** Players the minds look around (the server's, plus test players). */
    public final List<ServerPlayer> extra = new ArrayList<>();
    List<ServerPlayer> players() {
        List<ServerPlayer> l = new ArrayList<>(server.getPlayerList().getPlayers());
        for (ServerPlayer p : extra) if (!l.contains(p)) l.add(p);
        return l;
    }
    ServerPlayer player(UUID id) { for (ServerPlayer p : players()) if (p.getUUID().equals(id)) return p; return null; }

    // ================================================================== state
    public static final class Order {
        public enum Kind { MOVE, HOLD, ENGAGE, VANILLA }
        public final Kind kind; public final Vec3 pos; public final double speed; public final long until; public final LivingEntity lookAt; public final String why;
        Order(Kind k, Vec3 p, double s, long until, LivingEntity look, String why) { kind = k; pos = p; speed = s; this.until = until; lookAt = look; this.why = why; }
        boolean moves() { return kind == Kind.MOVE || kind == Kind.HOLD; }
        boolean expired(long now) { return now > until; }
        @Override public String toString() { return kind + (why.isEmpty() ? "" : " " + why); }
    }
    public static final class Mind {
        final UUID id; String kind;
        public String role = "";
        public Order order;
        long thinkAt, reflexUntil;
        public Vec3 lastKnown; long lastKnownAt; UUID about;              // where it last saw/heard/smelled a player
        int noSight;
        Vec3 sweep; long sweepUntil;
        long alarmAt = -9999, blinkAt = -9999, bossAt = -9999;                                              // a wither skeleton: when it last called the fortress
        Hyphae.Node tree; String treeKind;
        public String lastAct = "";
        Mind(UUID id, String kind) { this.id = id; this.kind = kind; }
    }
    final Map<UUID, Mind> minds = new HashMap<>();
    final Set<UUID> fitted = new HashSet<>();

    public Mind mind(Mob m) { return minds.get(m.getUUID()); }

    public static String kindName(Mob m) { return kindOf(m); }

    // ================================================================== brain-run mobs (piglins, hoglins, zoglins...)
    static boolean brainRun(Mob m) { return m.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET, net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED); }
    /** Who it is after: goal mobs keep it in a field, brain mobs in their memory. */
    public static LivingEntity target(Mob m) {
        if (brainRun(m)) return m.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null);
        return m.getTarget();
    }
    public static void setTarget(Mob m, LivingEntity t) {
        if (brainRun(m)) {
            if (t == null) m.getBrain().eraseMemory(MemoryModuleType.ATTACK_TARGET);
            else { m.getBrain().setMemory(MemoryModuleType.ATTACK_TARGET, t); m.getBrain().eraseMemory(MemoryModuleType.CANT_REACH_WALK_TARGET_SINCE); }
        }
        m.setTarget(t);
    }
    /** Called by a brain mob's walk behaviour (mixin): while its mind has a movement order, that order is where it walks. */
    public static void steer(Mob m) {
        Minds mi = INSTANCE; if (mi == null) return;
        Mind md = mi.minds.get(m.getUUID());
        if (md == null || md.order == null || !md.order.moves() || md.order.expired(mi.tick)) return;
        Vec3 to = md.order.kind == Order.Kind.HOLD || md.order.pos == null ? m.position() : md.order.pos;
        m.getBrain().setMemory(MemoryModuleType.WALK_TARGET, new WalkTarget(to, (float) md.order.speed, 0));
    }
    static boolean flier(Mob m) {
        return m instanceof net.minecraft.world.entity.monster.Ghast || m instanceof net.minecraft.world.entity.monster.Phantom
            || m instanceof net.minecraft.world.entity.monster.Vex || m instanceof net.minecraft.world.entity.monster.Blaze;
    }
    /** Fellows that answer an alarm: the same kind of mob, and the piglins stand together. */
    static boolean allies(Mob a, Mob b) {
        return a.getType() == b.getType() || (a instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin && b instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin);
    }
    static boolean hasRangedWeapon(Mob m) {
        return m.getMainHandItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem
            || m.getOffhandItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem;
    }

    /** What kind of fighter a mob is (null: the minds leave it alone). */
    static String kindOf(Mob m) {
        if (m instanceof net.minecraft.world.entity.raid.Raider && !(m instanceof Witch)) return "raider";
        if (m instanceof Creeper) return "creeper";
        // archers only while they hold a bow or crossbow: a wither skeleton, or a skeleton that lost its bow, fights up close
        // the End, the bosses, and the rest
        if (m instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon || m instanceof net.minecraft.world.entity.boss.wither.WitherBoss) return "boss";
        if (m instanceof net.minecraft.world.entity.monster.Shulker) return "shulker";
        if (m instanceof net.minecraft.world.entity.monster.Phantom) return "phantom";
        if (m instanceof net.minecraft.world.entity.monster.Enderman) return "ender";
        if (m instanceof net.minecraft.world.entity.monster.Guardian) return "guardian";
        if (m instanceof net.minecraft.world.entity.monster.cubemob.Slime) return "cube";
        if (m instanceof net.minecraft.world.entity.monster.Vex) return "vex";
        if (m instanceof net.minecraft.world.entity.monster.Endermite || m instanceof net.minecraft.world.entity.monster.Silverfish) return "melee";
        if (m instanceof net.minecraft.world.entity.animal.polarbear.PolarBear || m instanceof net.minecraft.world.entity.animal.bee.Bee) return "melee";   // only once angered (the tree waits for a target)
        if (m instanceof net.minecraft.world.entity.animal.equine.Llama) return "ranged";
        // the Nether
        if (m instanceof net.minecraft.world.entity.monster.piglin.PiglinBrute) return "wither";          // a guard with an axe: fearless, like a wither skeleton
        if (m instanceof net.minecraft.world.entity.monster.piglin.Piglin) return hasRangedWeapon(m) ? "ranged" : "melee";
        if (m instanceof net.minecraft.world.entity.monster.hoglin.Hoglin || m instanceof net.minecraft.world.entity.monster.Zoglin) return "beast";
        if (m instanceof net.minecraft.world.entity.monster.Blaze) return "blaze";
        if (m instanceof net.minecraft.world.entity.monster.Ghast) return "ghast";
        if (m instanceof AbstractSkeleton || m instanceof Pillager) return hasRangedWeapon(m) ? "ranged" : m instanceof net.minecraft.world.entity.monster.skeleton.WitherSkeleton ? "wither" : "melee";
        if (m instanceof Witch) return "support";
        if (m instanceof Spider) return "spider";
        if (m instanceof ZombifiedPiglin) return "melee";         // neutral until angered (the tree waits for a target); then a pack
        if (m instanceof net.minecraft.world.entity.monster.zombie.Drowned && m.getMainHandItem().is(Items.TRIDENT)) return null;   // throws its trident: vanilla does that best
        if (m instanceof Zombie || m instanceof AbstractIllager) return "melee";
        if (m instanceof Wolf w) return w.isTame() ? null : "wolf";
        if (m instanceof IronGolem) return "golem";
        if (m instanceof Animal a && !(a instanceof TamableAnimal t && t.isTame()) && isHerd(a)) return "herd";
        return null;
    }
    static boolean isHerd(Animal a) {
        String n = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath();
        return Set.of("cow", "sheep", "pig", "chicken", "horse", "donkey", "mule", "llama", "mooshroom", "rabbit").contains(n);
    }

    // ================================================================== senses
    static final class Sense { final Vec3 pos; final long at; final double radius; Sense(Vec3 p, long t, double r) { pos = p; at = t; radius = r; } }
    final Map<UUID, Deque<Sense>> noises = new HashMap<>(), scents = new HashMap<>();
    final Map<UUID, Float> lastHp = new HashMap<>();

    /** Something a player did made noise (breaking a block, fighting): monsters that hear it come and look. */
    public void noise(ServerPlayer p, Vec3 at, double radius) {
        Deque<Sense> d = noises.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
        d.addLast(new Sense(at, tick, radius));
        while (d.size() > 8) d.removeFirst();
    }

    // ================================================================== the trees (Hyphae)
    final Map<String, String> treeSrc = new HashMap<>();
    void loadTrees() {
        for (String k : new String[]{"melee", "ranged", "creeper", "spider", "support", "wolf", "wither", "beast", "blaze", "ghast", "ender", "guardian", "cube", "vex"}) {
            try (var in = Minds.class.getResourceAsStream("/data/allay_companions/hyphae/" + k + ".bt.json")) {
                if (in == null) { AllayCompanions.LOG.warn("Byxin Minds: no tree for {}", k); continue; }
                String src = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                Hyphae.load(src);                                  // check it now (fails at load, never mid-fight)
                treeSrc.put(k, src);
            } catch (Exception e) { AllayCompanions.LOG.error("Byxin Minds: tree {} is broken", k, e); }
        }
        AllayCompanions.LOG.info("Byxin Minds: {} behaviour trees loaded", treeSrc.size());
    }
    Hyphae.Node treeFor(String kind) { String s = treeSrc.get(kind); return s == null ? null : Hyphae.load(s); }

    // ================================================================== the hive: squads per player
    public static final class Squad {
        public final UUID player;
        public final List<Mob> members = new ArrayList<>();
        public Mob leader;
        public String mission = "surround";
        public long missionSince; public float hpAtStart; public int startCount, peak;
        public boolean sprung;
        public double morale = 1;
        final Map<UUID, Double> slots = new HashMap<>(); long slotsFor = -1;      // fixed places around the target, per mission
        Squad(UUID p) { player = p; }
    }
    public final Map<UUID, Squad> squads = new HashMap<>();

    // ================================================================== cerebellum: what works against whom
    static final String[] MISSIONS = {"surround", "press", "ambush"};
    final Map<String, double[]> memory = new HashMap<>();        // "player|mission" -> {tries, total reward}
    Path memFile() {
        var dir = nl.studiodrikus.allaycompanions.Verdon.WORLD_DIR;
        return dir == null ? null : dir.resolve("allay_companions").resolve("minds_cerebellum.json");
    }
    void loadCerebellum() {
        try {
            Path f = memFile();
            if (f == null || !Files.exists(f)) return;
            JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
            for (var e : o.entrySet()) { var a = e.getValue().getAsJsonArray(); memory.put(e.getKey(), new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble()}); }
        } catch (Exception e) { AllayCompanions.LOG.warn("Byxin Minds: could not read the cerebellum", e); }
    }
    void saveCerebellum() {
        try {
            Path f = memFile();
            if (f == null) return;
            JsonObject o = new JsonObject();
            for (var e : memory.entrySet()) { var a = new com.google.gson.JsonArray(); a.add(e.getValue()[0]); a.add(Math.round(e.getValue()[1] * 100) / 100.0); o.add(e.getKey(), a); }
            Files.createDirectories(f.getParent());
            Files.writeString(f, o.toString());
        } catch (Exception e) { AllayCompanions.LOG.warn("Byxin Minds: could not save the cerebellum", e); }
    }
    /** How a mission went: damage done to the player, minus the squad's losses. */
    public void learn(UUID player, String mission, double reward) {
        double[] m = memory.computeIfAbsent(player + "|" + mission, k -> new double[2]);
        m[0]++; m[1] += reward;
    }
    /** The mission to try against this player: the best so far, with some curiosity for what was tried little (UCB). */
    public String choose(UUID player, List<String> options) {
        double total = 1;
        for (String o : options) total += memory.getOrDefault(player + "|" + o, new double[2])[0];
        String best = options.get(0); double bs = -1e9;
        for (String o : options) {
            double[] m = memory.getOrDefault(player + "|" + o, new double[2]);
            double s = m[0] == 0 ? 3 + Math.random() : m[1] / m[0] + 2.0 * Math.sqrt(Math.log(total) / m[0]);
            if (s > bs) { bs = s; best = o; }
        }
        return best;
    }

    // ================================================================== every tick
    public void tick() {
        tick++;
        if (!enabled) return;
        for (ServerPlayer p : players()) senses(p);
        Set<Mob> seen = new HashSet<>();
        for (ServerPlayer p : players()) {
            if (p.isSpectator()) continue;
            ServerLevel lv = (ServerLevel) p.level();
            for (Mob m : lv.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(radius), x -> x.isAlive() && kindOf(x) != null)) seen.add(m);
        }
        for (Mob m : seen) {
            Mind md = minds.get(m.getUUID());
            if (md == null) { md = new Mind(m.getUUID(), kindOf(m)); md.thinkAt = tick + (m.getId() % 10); minds.put(md.id, md); }
            else { String k = kindOf(m); if (k != null && !k.equals(md.kind)) md.kind = k; }   // picked up or lost a bow
            fit(m);
            reflexes(m, md);
            special(m, md);
            if (m instanceof IronGolem ig) golemTick(ig, md);
            if (tick >= md.thinkAt) { md.thinkAt = tick + 10; try { think(m, md); } catch (Exception e) { AllayCompanions.LOG.warn("Byxin Minds: {} could not think", m.getName().getString(), e); md.order = null; } }
        }
        if (tick % 20 == 0) {
            Set<UUID> ids = new HashSet<>();
            for (Mob m : seen) ids.add(m.getUUID());
            minds.keySet().removeIf(id -> !ids.contains(id));
            fitted.retainAll(ids);
            hive();
            villages();
            raids(seen);
        }
        if (tick % 6000 == 0) saveCerebellum();
    }

    void fit(Mob m) {
        if (!fitted.add(m.getUUID())) return;
        if (!(m instanceof PathfinderMob)) return;
        if (m instanceof Creeper) {                         // 15% slower than vanilla: you can outwalk one that comes for you
            var inst = m.getAttribute(Attributes.MOVEMENT_SPEED);
            if (inst != null && !inst.hasModifier(C_PACE)) inst.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(C_PACE, -0.15, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
        }
        var goals = ((MobAccessor) m).allayCompanions$goals();
        for (var w : goals.getAvailableGoals()) if (w.getGoal() instanceof MindGoal) return;     // it has one already
        goals.addGoal(0, new MindGoal(m, this));
    }

    // ------------------------------------------------------------------ senses
    void senses(ServerPlayer p) {
        if (tick % 20 == 0) {
            if (p.isSprinting()) noise(p, p.position(), 8);
            if (p.getHealth() < p.getMaxHealth() * 0.5f) {                        // blood: a trail they can smell
                Deque<Sense> d = scents.computeIfAbsent(p.getUUID(), k -> new ArrayDeque<>());
                if (tick % 60 == 0 || d.isEmpty()) { d.addLast(new Sense(p.position(), tick, 24)); while (d.size() > 20) d.removeFirst(); }
            }
            Float before = lastHp.put(p.getUUID(), p.getHealth());
            Squad s = squads.get(p.getUUID());
            if (s != null && before != null && before > p.getHealth()) s.hpAtStart += 0;   // tracked per mission below
        }
    }

    boolean sees(Mob m, LivingEntity t) {
        return t != null && t.isAlive() && m.distanceTo(t) < 40 && m.hasLineOfSight(t) && !(t instanceof ServerPlayer sp && (sp.isSpectator() || sp.isCreative()));
    }

    // ------------------------------------------------------------------ reflexes
    void reflexes(Mob m, Mind md) {
        if (tick % 4 != (m.getId() & 3)) return;
        if (tick < md.reflexUntil) return;
        // a creeper about to blow, or lit TNT: get away from it (everyone, not only monsters)
        for (Entity e : m.level().getEntities(m, m.getBoundingBox().inflate(6), e -> (e instanceof Creeper c && c.getSwellDir() > 0) || e instanceof PrimedTnt)) {
            if (e == m) continue;
            Vec3 away = m.position().subtract(e.position()).multiply(1, 0, 1);
            if (away.lengthSqr() < 0.01) away = new Vec3(1, 0, 0);
            Vec3 to = m.position().add(away.normalize().scale(9));
            md.order = new Order(Order.Kind.MOVE, to, 1.35, tick + 30, null, "flee blast");
            md.reflexUntil = tick + 30;
            return;
        }
        // an arrow coming straight at me: one quick step aside
        if (m instanceof Monster) {
            for (AbstractArrow a : m.level().getEntitiesOfClass(AbstractArrow.class, m.getBoundingBox().inflate(8), a -> a.getOwner() instanceof ServerPlayer && a.getDeltaMovement().lengthSqr() > 0.5)) {
                Vec3 v = a.getDeltaMovement(), rel = m.position().add(0, m.getBbHeight() / 2, 0).subtract(a.position());
                double t = rel.dot(v) / v.lengthSqr();
                if (t <= 0 || t > 12) continue;
                if (a.position().add(v.scale(t)).distanceTo(m.position().add(0, m.getBbHeight() / 2, 0)) > 1.2) continue;
                Vec3 side = new Vec3(-v.z, 0, v.x).normalize().scale((m.getId() & 1) == 0 ? 2.2 : -2.2);
                md.order = new Order(Order.Kind.MOVE, m.position().add(side), 1.5, tick + 10, target(m), "dodge");
                md.reflexUntil = tick + 10;
                return;
            }
        }
    }

    // ------------------------------------------------------------------ thinking (every half second)
    void think(Mob m, Mind md) {
        if (tick < md.reflexUntil) return;
        if (raidThink(m, md)) return;
        switch (md.kind) {
            case "herd" -> { herd(m, md); return; }
            case "golem" -> { golem((IronGolem) m, md); return; }
            case "boss" -> { boss(m, md); return; }
            case "shulker", "phantom" -> { return; }                 // every tick, in special()
            default -> {}
        }
        perceive(m, md);
        if (md.tree == null || !md.kind.equals(md.treeKind)) { md.tree = treeFor(md.kind); md.treeKind = md.kind; }
        if (md.tree == null) { md.order = null; return; }
        Map<String, Object> wm = worldModel(m, md);
        Hyphae.Context ctx = new Hyphae.Context() {
            @Override public Object get(String k) { return wm.get(k); }
            @Override public Hyphae.Status act(String topic, JsonObject p) { return Minds.this.act(m, md, topic, p, wm); }
            @Override public long nowMs() { return tick * 50; }
        };
        md.tree.tick(ctx);
    }

    /** Fair perception: sight sets where the player is; out of sight the mob only keeps where it last saw or heard them. */
    void perceive(Mob m, Mind md) {
        LivingEntity t = target(m);
        if (t instanceof ServerPlayer p) {
            if (sees(m, p)) {
                md.lastKnown = p.position(); md.lastKnownAt = tick; md.about = p.getUUID(); md.noSight = 0;
                // tell the others nearby that do not know yet: they come to look (they still have to see you to attack)
                for (Mob o : m.level().getEntitiesOfClass(Mob.class, m.getBoundingBox().inflate(16), o -> o != m && o instanceof Monster && !(o instanceof Creeper) && !(o instanceof net.minecraft.world.entity.NeutralMob) && target(o) == null)) {
                    Mind om = minds.get(o.getUUID());
                    if (om != null && (om.lastKnown == null || tick - om.lastKnownAt > 100)) { om.lastKnown = p.position(); om.lastKnownAt = tick; om.about = p.getUUID(); }
                }
            } else if (++md.noSight >= 6) {                          // 3 seconds out of sight: it does not know where you are
                setTarget(m, null);
                md.noSight = 0;
            }
            return;
        }
        if (!(m instanceof Monster) && !"wolf".equals(md.kind)) return;
        if (t != null) return;
        if (m instanceof net.minecraft.world.entity.NeutralMob || m instanceof net.minecraft.world.entity.monster.piglin.AbstractPiglin) { md.lastKnown = null; return; }   // neutral until angered: no hunting by ear or nose
        if (m instanceof Creeper) return;                    // creepers only go on what they see themselves
        // no target: listen and smell
        for (ServerPlayer p : players()) {
            if (p.level() != m.level() || p.isCreative() || p.isSpectator()) continue;
            Deque<Sense> ns = noises.get(p.getUUID());
            if (ns != null) for (Sense s : ns)
                if (tick - s.at < 60 && s.pos.distanceTo(m.position()) < s.radius && (md.lastKnown == null || s.at > md.lastKnownAt)) { md.lastKnown = s.pos; md.lastKnownAt = s.at; md.about = p.getUUID(); }
            Deque<Sense> sc = scents.get(p.getUUID());
            boolean nose = "melee".equals(md.kind) || "spider".equals(md.kind) || "wolf".equals(md.kind);
            if (nose && sc != null && !sc.isEmpty()) {                              // blood: they follow the freshest trail
                Sense newest = sc.peekLast();
                if (tick - newest.at < 400 && newest.pos.distanceTo(m.position()) < newest.radius && (md.lastKnown == null || newest.at > md.lastKnownAt)) {
                    md.lastKnown = newest.pos; md.lastKnownAt = newest.at; md.about = p.getUUID();
                }
            }
        }
        if (md.lastKnown != null && tick - md.lastKnownAt > 600) md.lastKnown = null;      // forgotten after 30 s
    }

    Map<String, Object> worldModel(Mob m, Mind md) {
        Map<String, Object> w = new HashMap<>();
        w.put("self.kind", md.kind); w.put("self.role", md.role);
        w.put("self.hp_pct", (double) (m.getHealth() / m.getMaxHealth()));
        w.put("time.night", !m.level().isBrightOutside());
        LivingEntity t = target(m);
        boolean visible = t != null && sees(m, t);
        w.put("target.known", t != null || md.lastKnown != null);
        w.put("target.visible", visible);
        if (t != null) {
            double d = m.distanceTo(t);
            w.put("target.dist", d);
            w.put("target.hp_pct", (double) (t.getHealth() / t.getMaxHealth()));
            w.put("target.shield", t.isBlocking() || t.getOffhandItem().is(Items.SHIELD));
            w.put("target.bow", t.getMainHandItem().is(Items.BOW) || t.getMainHandItem().is(Items.CROSSBOW));
            w.put("target.above", t.getY() - m.getY());
            Vec3 look = t.getLookAngle().multiply(1, 0, 1), to = m.position().subtract(t.position()).multiply(1, 0, 1);
            double facing = look.lengthSqr() < 1e-4 || to.lengthSqr() < 1e-4 ? 0 : look.normalize().dot(to.normalize());
            w.put("target.facing_me", facing > 0.65);
            if (m instanceof Creeper) {
                boolean first = m.level().getEntitiesOfClass(Creeper.class, t.getBoundingBox().inflate(32),
                        c -> c != m && c.isAlive() && target(c) == t && c.distanceToSqr(t) < m.distanceToSqr(t)).isEmpty();
                w.put("self.first_creeper", first);
            }
            w.put("target.behind_me", facing < -0.25);
            w.put("target.hurt", t.hurtTime > 0);
            w.put("self.blink_ready", tick - md.blinkAt > 80);
            // its own blow just landed (or a hoglin's head-toss is still playing)
            w.put("self.just_struck", (m instanceof net.minecraft.world.entity.monster.hoglin.HoglinBase hb && hb.getAttackAnimationRemainingTicks() > 0)
                    || (m.getLastHurtMob() == t && m.tickCount - m.getLastHurtMobTimestamp() < 15));
            w.put("self.avoiding", m.getBrain().hasMemoryValue(MemoryModuleType.AVOID_TARGET));
            if ("wither".equals(md.kind)) {
                // a wither skeleton is 2.4 blocks tall: a player in a 2-high tunnel is out of its reach
                BlockPos head = t.blockPosition().above(2);
                w.put("target.low_ceiling", !m.level().getBlockState(head).getCollisionShape(m.level(), head).isEmpty());
                w.put("self.alarm_ready", tick - md.alarmAt > 200);
            }
            w.put("self.has_los", visible);
        } else if (md.lastKnown != null) {
            w.put("target.dist", m.position().distanceTo(md.lastKnown));
        }
        Squad s = md.about == null ? null : squads.get(md.about);
        if (s != null && s.members.contains(m)) {
            w.put("squad.size", (double) s.members.size());
            w.put("squad.mission", s.mission);
            w.put("squad.morale", s.morale);
            w.put("squad.sprung", s.sprung);
            w.put("self.leader", s.leader == m);
        } else {
            w.put("squad.size", 1.0);
            w.put("squad.mission", "");
        }
        return w;
    }

    // ------------------------------------------------------------------ the actions the trees can use
    Hyphae.Status act(Mob m, Mind md, String topic, JsonObject p, Map<String, Object> wm) {
        LivingEntity t = target(m);
        Squad s = md.about == null ? null : squads.get(md.about);
        double spd = p.has("speed") ? p.get("speed").getAsDouble() : 1.1;
        md.lastAct = topic;
        switch (topic) {
            case "vanilla" -> { md.order = new Order(Order.Kind.VANILLA, null, 0, tick + 20, null, ""); return Hyphae.Status.SUCCESS; }
            case "engage" -> {
                if (t == null) return Hyphae.Status.FAILURE;
                md.order = new Order(Order.Kind.ENGAGE, null, 0, tick + 20, t, "engage");
                return Hyphae.Status.SUCCESS;
            }
            case "hold" -> { md.order = new Order(Order.Kind.HOLD, null, 0, tick + 12, t, "hold"); return Hyphae.Status.SUCCESS; }
            case "move.search" -> {
                if (md.lastKnown == null) return Hyphae.Status.FAILURE;
                Vec3 goal = md.lastKnown;
                if (m.position().distanceTo(goal) < 2.5) {                         // there: look around nearby for a while
                    if (md.sweep == null || tick > md.sweepUntil || m.position().distanceTo(md.sweep) < 1.5) {
                        double a = Math.random() * Math.PI * 2, r = 3 + Math.random() * 5;
                        md.sweep = goal.add(Math.cos(a) * r, 0, Math.sin(a) * r); md.sweepUntil = tick + 60;
                    }
                    goal = md.sweep;
                }
                md.order = new Order(Order.Kind.MOVE, goal, 1.0, tick + 14, null, "search");
                return Hyphae.Status.SUCCESS;
            }
            case "move.surround" -> {
                if (t == null || s == null) return Hyphae.Status.FAILURE;
                Vec3 slot = surroundSlot(m, t, s, p.has("radius") ? p.get("radius").getAsDouble() : 3.6);
                if (slot == null || m.position().distanceTo(slot) < 1.8 || tick - s.missionSince > 160) return act(m, md, "engage", p, wm);
                // go around the target, not past it: a waypoint on a wider circle until the angle is right
                double am = Math.atan2(m.getZ() - t.getZ(), m.getX() - t.getX()), as = Math.atan2(slot.z - t.getZ(), slot.x - t.getX());
                double diff = Math.atan2(Math.sin(as - am), Math.cos(as - am));
                Vec3 go = slot;
                if (Math.abs(diff) > Math.toRadians(50)) {
                    double a = am + Math.signum(diff) * Math.toRadians(50);
                    Vec3 wp = standable(m, new Vec3(t.getX() + Math.cos(a) * 6, t.getY(), t.getZ() + Math.sin(a) * 6));
                    if (wp != null) go = wp;
                }
                md.order = new Order(Order.Kind.MOVE, go, 1.2, tick + 14, t, "surround");
                return Hyphae.Status.SUCCESS;
            }
            case "move.flank" -> {
                if (t == null) return Hyphae.Status.FAILURE;
                Vec3 back = t.getLookAngle().multiply(1, 0, 1);
                if (back.lengthSqr() < 1e-4) back = new Vec3(1, 0, 0);
                back = back.normalize().scale(-1);
                double ang = (m.getId() & 1) == 0 ? 0.9 : -0.9;                    // to one side of the back
                Vec3 dir = new Vec3(back.x * Math.cos(ang) - back.z * Math.sin(ang), 0, back.x * Math.sin(ang) + back.z * Math.cos(ang));
                Vec3 to = t.position().add(dir.scale(p.has("dist") ? p.get("dist").getAsDouble() : 3.0));
                if (m.position().distanceTo(to) < 2 || Boolean.TRUE.equals(wm.get("target.behind_me"))) return act(m, md, "engage", p, wm);
                md.order = new Order(Order.Kind.MOVE, to, 1.25, tick + 14, t, "flank");
                return Hyphae.Status.SUCCESS;
            }
            case "move.keep_range" -> {
                LivingEntity tt = t;
                Vec3 tp = tt != null ? tt.position() : md.lastKnown;
                if (tp == null) return Hyphae.Status.FAILURE;
                double min = p.has("min") ? p.get("min").getAsDouble() : 9, max = p.has("max") ? p.get("max").getAsDouble() : 14;
                Vec3 spot = rangeSpot(m, tp, tt, min, max, s);
                if (spot == null) return Hyphae.Status.FAILURE;
                if (m.position().distanceTo(spot) < 1.5) return tt != null && Boolean.TRUE.equals(wm.get("self.has_los")) ? act(m, md, "vanilla", p, wm) : act(m, md, "hold", p, wm);
                md.order = new Order(Order.Kind.MOVE, spot, spd, tick + 16, tt, "keep range");
                return Hyphae.Status.SUCCESS;
            }
            case "move.retreat" -> {
                Vec3 from = t != null ? t.position() : md.lastKnown;
                if (from == null || !(m instanceof PathfinderMob pm)) return Hyphae.Status.FAILURE;
                double dist = p.has("dist") ? p.get("dist").getAsDouble() : 10;
                Vec3 to = null;
                if (s != null && s.members.size() > 1) {                            // behind the others
                    Vec3 c = centre(s, m);
                    Vec3 dir = c.subtract(from).multiply(1, 0, 1);
                    if (dir.lengthSqr() > 1e-3) to = c.add(dir.normalize().scale(3));
                }
                if (to == null) to = DefaultRandomPos.getPosAway(pm, (int) dist, 6, from);
                if (to == null) {                                                    // straight back, along the ground
                    Vec3 d = m.position().subtract(from).multiply(1, 0, 1);
                    if (d.lengthSqr() < 1e-3) d = new Vec3((m.getId() & 1) == 0 ? 1 : -1, 0, 0.3);
                    for (double k = dist; k >= 3 && to == null; k -= 2) to = standable(m, m.position().add(d.normalize().scale(k)));
                }
                if (to == null) return Hyphae.Status.FAILURE;
                md.order = new Order(Order.Kind.MOVE, to, 1.3, tick + 20, t, "retreat");
                return Hyphae.Status.SUCCESS;
            }
            case "move.regroup" -> {
                if (s == null || s.leader == null || s.leader == m) return Hyphae.Status.FAILURE;
                if (m.distanceTo(s.leader) < 4) return act(m, md, "hold", p, wm);
                md.order = new Order(Order.Kind.MOVE, s.leader.position(), 1.2, tick + 14, t, "regroup");
                return Hyphae.Status.SUCCESS;
            }
            case "move.ambush" -> {
                if (t == null) return Hyphae.Status.FAILURE;
                double d = p.has("dist") ? p.get("dist").getAsDouble() : 8;
                if (Boolean.TRUE.equals(wm.get("target.facing_me")) && m.distanceTo(t) > 5) return act(m, md, "hold", p, wm);   // freeze while watched
                Vec3 back = t.getLookAngle().multiply(1, 0, 1);
                if (back.lengthSqr() < 1e-4) back = new Vec3(0, 0, 1);
                back = back.normalize().scale(-1);
                double ang = (m.getId() % 3 - 1) * 0.6;
                Vec3 dir = new Vec3(back.x * Math.cos(ang) - back.z * Math.sin(ang), 0, back.x * Math.sin(ang) + back.z * Math.cos(ang));
                Vec3 to = t.position().add(dir.scale(d));
                md.order = new Order(Order.Kind.MOVE, to, p.has("speed") ? p.get("speed").getAsDouble() : 1.0, tick + 14, t, "stalk");
                return Hyphae.Status.SUCCESS;
            }
            case "alarm" -> {                                                     // the fortress wakes: every wither skeleton near joins in
                if (t == null) return Hyphae.Status.FAILURE;
                md.alarmAt = tick;
                for (Mob o : m.level().getEntitiesOfClass(Mob.class, m.getBoundingBox().inflate(p.has("radius") ? p.get("radius").getAsDouble() : 24),
                        o -> o != m && allies(m, o) && target(o) == null && o.isAlive())) {
                    setTarget(o, t);
                    Mind om = minds.get(o.getUUID()); if (om != null) om.alarmAt = tick;          // no chain of echoes
                }
                return Hyphae.Status.FAILURE;                                      // and carry on with the rest of the tree
            }
            case "move.backstep" -> {                                             // a beast after its blow: a few steps back, then again
                if (t == null) return Hyphae.Status.FAILURE;
                Vec3 away = m.position().subtract(t.position()).multiply(1, 0, 1);
                if (away.lengthSqr() < 1e-3) away = new Vec3(1, 0, 0);
                Vec3 to = standable(m, m.position().add(away.normalize().scale(p.has("dist") ? p.get("dist").getAsDouble() : 3.5)));
                if (to == null) return act(m, md, "engage", p, wm);
                md.order = new Order(Order.Kind.MOVE, to, 1.3, tick + 12, t, "backstep");
                return Hyphae.Status.SUCCESS;
            }
            case "move.hover" -> {                                                // a flier: up and away, a clear line to the target
                if (t == null) return Hyphae.Status.FAILURE;
                double min = p.has("min") ? p.get("min").getAsDouble() : 8, max = p.has("max") ? p.get("max").getAsDouble() : 14;
                double up = p.has("up") ? p.get("up").getAsDouble() : 4;
                double d = m.position().distanceTo(t.position());
                boolean los = Boolean.TRUE.equals(wm.get("self.has_los"));
                if (los && d >= min && d <= max && m.getY() >= t.getY() + up - 2) return act(m, md, "vanilla", p, wm);
                Vec3 best = null; double bs = -1e9;
                double[] lifts = {up, up - 3, 2, 0};                               // high first; under a low ceiling it settles for lower
                for (int k = 0; k < 36 * lifts.length; k++) {
                    int ring = (k / 12) % 3, lv = k / 36;
                    if (lifts[lv] < 0) continue;
                    double a = Math.PI * 2 * (k % 12) / 12, r = (min + max) / 2 + (ring == 1 ? -2 : ring == 2 ? 2 : 0);
                    Vec3 c = new Vec3(t.getX() + Math.cos(a) * r, t.getY() + lifts[lv] + (lv == 0 ? ring * 1.5 : 0), t.getZ() + Math.sin(a) * r);
                    BlockPos cb = BlockPos.containing(c);
                    boolean room = true;
                    if (m.getBbWidth() > 1.5) room = m.level().noCollision(m.getBoundingBox().move(c.subtract(m.position())));   // a ghast: its whole body
                    else for (int i = 0; i <= Math.ceil(m.getBbHeight()); i++) if (!m.level().getBlockState(cb.above(i)).getCollisionShape(m.level(), cb.above(i)).isEmpty()) { room = false; break; }
                    if (!room) continue;
                    boolean clear = m.level().clip(new ClipContext(c.add(0, m.getBbHeight() / 2, 0), t.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m)).getType() == HitResult.Type.MISS;
                    double sc = (clear ? 100 : 0) - lv * 5 - c.distanceTo(m.position());
                    if (sc <= bs) continue;
                    if (!flyable(m, c)) continue;                                   // a spot it cannot fly to in a straight line is no spot (a ghast would push into the ceiling)
                    bs = sc; best = c;
                }
                if (best == null) return act(m, md, "vanilla", p, wm);
                md.order = new Order(Order.Kind.MOVE, best, p.has("speed") ? p.get("speed").getAsDouble() : 1.0, tick + 20, t, "hover");
                return Hyphae.Status.SUCCESS;
            }
            case "blink" -> {                                                     // an enderman: gone, and behind you
                if (t == null || !(m instanceof net.minecraft.world.entity.monster.Enderman e)) return Hyphae.Status.FAILURE;
                Vec3 back = t.getLookAngle().multiply(1, 0, 1);
                back = back.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : back.normalize().scale(-1);
                md.blinkAt = tick;
                for (double r : new double[]{2.2, 3.0, 1.6}) {
                    Vec3 c = standable(m, t.position().add(back.scale(r)));
                    if (c != null && fits(m, c) && e.teleport(c.x, c.y, c.z)) { md.order = new Order(Order.Kind.ENGAGE, null, 0, tick + 10, t, "blink"); return Hyphae.Status.SUCCESS; }
                }
                return Hyphae.Status.FAILURE;
            }
            case "move.swimsight" -> {                                            // a guardian: a spot in the water with a clear line for the beam
                if (t == null) return Hyphae.Status.FAILURE;
                double min = p.has("min") ? p.get("min").getAsDouble() : 6, max = p.has("max") ? p.get("max").getAsDouble() : 12;
                Vec3 best = null; double bs = -1e9;
                for (int k = 0; k < 16; k++) for (int dy = -3; dy <= 3; dy += 3) {
                    double a = Math.PI * 2 * k / 16, r = (min + max) / 2;
                    BlockPos b = BlockPos.containing(t.getX() + Math.cos(a) * r, t.getY() + dy, t.getZ() + Math.sin(a) * r);
                    if (!m.level().getFluidState(b).is(net.minecraft.tags.FluidTags.WATER)) continue;
                    Vec3 c = Vec3.atCenterOf(b);
                    boolean clear = m.level().clip(new ClipContext(c, t.getEyePosition(), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m)).getType() == HitResult.Type.MISS;
                    if (!clear) continue;
                    double sc = -c.distanceTo(m.position());
                    if (sc > bs) { bs = sc; best = c; }
                }
                if (best == null) return act(m, md, "vanilla", p, wm);
                if (m.position().distanceTo(best) < 1.5) return act(m, md, "vanilla", p, wm);
                md.order = new Order(Order.Kind.MOVE, best, 1.0, tick + 20, t, "swim to a clear line");
                return Hyphae.Status.SUCCESS;
            }
            case "move.side" -> {                                                 // slimes: each from its own side, then in
                if (t == null) return Hyphae.Status.FAILURE;
                double a0 = Math.atan2(m.getZ() - t.getZ(), m.getX() - t.getX()) + Math.toRadians(((m.getId() % 3) - 1) * 75);
                double r = p.has("dist") ? p.get("dist").getAsDouble() : 2.4;
                Vec3 to = standable(m, new Vec3(t.getX() + Math.cos(a0) * r, t.getY(), t.getZ() + Math.sin(a0) * r));
                if (to == null || m.position().distanceTo(to) < 1.3 || m.distanceTo(t) < r) return act(m, md, "engage", p, wm);
                md.order = new Order(Order.Kind.MOVE, to, 1.0, tick + 14, t, "side");
                return Hyphae.Status.SUCCESS;
            }
            case "lunge" -> {                                                     // the last few blocks at a run: no time to step back
                if (t == null) return Hyphae.Status.FAILURE;
                md.order = new Order(Order.Kind.MOVE, t.position(), p.has("speed") ? p.get("speed").getAsDouble() : 1.5, tick + 10, t, "lunge");
                return Hyphae.Status.SUCCESS;
            }
            case "move.weave" -> {                                                // at an archer: in, but zigzag, so the arrows miss
                if (t == null) return Hyphae.Status.FAILURE;
                Vec3 to = t.position().subtract(m.position()).multiply(1, 0, 1);
                if (to.lengthSqr() < 1e-3) return act(m, md, "engage", p, wm);
                to = to.normalize();
                Vec3 side = new Vec3(-to.z, 0, to.x).scale((((tick / 16) + m.getId()) & 1) == 0 ? 2.5 : -2.5);
                Vec3 go = standable(m, m.position().add(to.scale(3)).add(side));
                if (go == null) return act(m, md, "lunge", p, wm);
                md.order = new Order(Order.Kind.MOVE, go, 1.35, tick + 10, t, "weave");
                return Hyphae.Status.SUCCESS;
            }
            case "move.lurk" -> {                                                 // the player hides where it cannot fit: wait beside the way out, out of sight
                if (t == null) return Hyphae.Status.FAILURE;
                double r = p.has("dist") ? p.get("dist").getAsDouble() : 4.5;
                Vec3 look = t.getLookAngle().multiply(1, 0, 1);
                look = look.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : look.normalize();
                Vec3 best = null; double bs = -1e9;
                for (int k = 0; k < 16; k++) {
                    double a = Math.PI * 2 * k / 16;
                    Vec3 c = standable(m, new Vec3(t.getX() + Math.cos(a) * r, t.getY(), t.getZ() + Math.sin(a) * r));
                    if (c == null || !fits(m, c)) continue;
                    Vec3 dir = c.subtract(t.position()).multiply(1, 0, 1).normalize();
                    double sc = -c.distanceTo(m.position()) - look.dot(dir) * 6;    // near it, and not where they look
                    if (sc > bs) { bs = sc; best = c; }
                }
                if (best == null) return Hyphae.Status.FAILURE;
                if (m.position().distanceTo(best) < 1.2) return act(m, md, "hold", p, wm);
                md.order = new Order(Order.Kind.MOVE, best, 1.1, tick + 14, t, "lurk");
                return Hyphae.Status.SUCCESS;
            }
            case "call" -> {                                                       // reinforcements: the pack joins in
                if (t == null) return Hyphae.Status.FAILURE;
                for (Mob o : m.level().getEntitiesOfClass(Mob.class, m.getBoundingBox().inflate(16), o -> o != m && o.getType() == m.getType() && target(o) == null && o.isAlive()))
                    if (o.hasLineOfSight(t) || "wolf".equals(md.kind)) setTarget(o, t);
                return Hyphae.Status.SUCCESS;
            }
            default -> { return Hyphae.Status.FAILURE; }
        }
    }

    // ------------------------------------------------------------------ every tick: shulkers, phantoms
    void special(Mob m, Mind md) {
        LivingEntity t = target(m);
        if (m instanceof net.minecraft.world.entity.monster.Shulker sh) {
            // a bow drawn at it: it shuts its shell until you lower it
            if (t != null && t.isUsingItem() && t.getUseItem().getItem() instanceof net.minecraft.world.item.ProjectileWeaponItem && sh.hasLineOfSight(t) && sh.distanceTo(t) < 24) {
                ((nl.studiodrikus.allaycompanions.mixin.ShulkerInvoker) sh).allayCompanions$setPeek(0);
                md.lastAct = "shulker:shuts";
            } else if ("shulker:shuts".equals(md.lastAct)) md.lastAct = "shulker:opens";
            return;
        }
        if (m instanceof net.minecraft.world.entity.monster.Phantom ph) md.lastAct = watched(ph) ? "phantom:circles, waiting" : "phantom:may dive";
    }
    /** A phantom only dives while you look away from it (the dive is called off the moment you turn to it). */
    public static boolean watched(net.minecraft.world.entity.monster.Phantom ph) {
        if (!(target(ph) instanceof net.minecraft.world.entity.player.Player p) || !p.isAlive()) return false;
        Vec3 to = ph.position().subtract(p.getEyePosition());
        return to.lengthSqr() > 1e-3 && p.getLookAngle().dot(to.normalize()) > 0.6 && ph.distanceTo(p) < 28;
    }

    // ------------------------------------------------------------------ bosses
    public int dragonCharges;
    void boss(Mob m, Mind md) {
        if (tick - md.bossAt < 40) return;
        md.bossAt = tick;
        List<ServerPlayer> near = new ArrayList<>();
        for (ServerPlayer p : players()) if (p.level() == m.level() && p.isAlive() && !p.isCreative() && !p.isSpectator() && p.distanceTo(m) < 150) near.add(p);
        md.lastAct = "boss: " + near.size() + " near";
        if (near.isEmpty()) return;
        if (m instanceof net.minecraft.world.entity.boss.wither.WitherBoss w) {
            // the side heads go for whoever is weakest and in sight
            ServerPlayer weak = near.stream().filter(p -> p.distanceTo(w) < 40).min(Comparator.comparingDouble(LivingEntity::getHealth)).orElse(null);
            if (weak != null) { w.setAlternativeTarget(1, weak.getId()); w.setAlternativeTarget(2, weak.getId()); md.lastAct = "wither:the weakest, " + weak.getName().getString(); }
            return;
        }
        if (m instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon d && tick - md.blinkAt > 300) {
            // someone towering up to the crystals: the dragon comes for them
            BlockPos o = d.getFightOrigin();
            boolean end = d.level().dimension() == net.minecraft.world.level.Level.END;
            for (ServerPlayer p : near) {
                // towering: a long drop on most sides of where they stand (a pillar, the top of a crystal tower)
                if (towering(d.level(), p) && (!end || o == null || Math.hypot(p.getX() - o.getX(), p.getZ() - o.getZ()) < 80)) {
                    var pm = d.getPhaseManager();
                    pm.setPhase(net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.CHARGING_PLAYER);
                    pm.getPhase(net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase.CHARGING_PLAYER).setTarget(p.position());
                    md.blinkAt = tick; md.lastAct = "dragon:charges the climber"; dragonCharges++;
                    return;
                }
            }
        }
    }

    static boolean towering(net.minecraft.world.level.Level l, LivingEntity p) {
        int drops = 0;
        for (int k = 0; k < 8; k++) {
            double a = Math.PI * k / 4;
            BlockPos b = BlockPos.containing(p.getX() + Math.cos(a) * 4, p.getY() - 1, p.getZ() + Math.sin(a) * 4);
            int air = 0;
            while (air < 10 && l.getBlockState(b.below(air)).getCollisionShape(l, b.below(air)).isEmpty()) air++;
            if (air >= 8) drops++;
        }
        return drops >= 5;
    }

    static Vec3 centre(Squad s, Mob except) {
        double x = 0, y = 0, z = 0; int n = 0;
        for (Mob o : s.members) if (o != except && o.isAlive()) { x += o.getX(); y += o.getY(); z += o.getZ(); n++; }
        return n == 0 ? except.position() : new Vec3(x / n, y / n, z / n);
    }

    /** A place on a ring around the target. The places are handed out once per mission, in the order the squad
     *  already stands (so nobody has to cross the others), and stay fixed while they walk there. */
    Vec3 surroundSlot(Mob m, LivingEntity t, Squad s, double r) {
        if (s.slotsFor != s.missionSince || !s.slots.containsKey(m.getUUID())) {
            List<Mob> ring = new ArrayList<>();
            for (Mob o : s.members) { Mind om = minds.get(o.getUUID()); if (om != null && ("melee".equals(om.kind) || "spider".equals(om.kind) || "wither".equals(om.kind) || "beast".equals(om.kind) || "cube".equals(om.kind)) && o.isAlive()) ring.add(o); }
            if (ring.size() < 2) return null;
            double cx = 0, cz = 0;
            for (Mob o : ring) { cx += o.getX(); cz += o.getZ(); }
            cx /= ring.size(); cz /= ring.size();
            double a0 = Math.atan2(cz - t.getZ(), cx - t.getX());                // the side the squad comes from
            ring.sort(Comparator.comparingDouble(o -> { double a = Math.atan2(o.getZ() - t.getZ(), o.getX() - t.getX()) - a0; return Math.atan2(Math.sin(a), Math.cos(a)); }));
            s.slots.clear();
            int n = ring.size();
            for (int k = 0; k < n; k++) s.slots.put(ring.get(k).getUUID(), a0 + (k - (n - 1) / 2.0) * (Math.PI * 2 / n));
            s.slotsFor = s.missionSince;
        }
        Double a = s.slots.get(m.getUUID());
        if (a == null) return null;
        return standable(m, new Vec3(t.getX() + Math.cos(a) * r, t.getY(), t.getZ() + Math.sin(a) * r));
    }

    /** A spot at the right distance with a clear shot, close to where the mob is, a bit higher if possible. */
    Vec3 rangeSpot(Mob m, Vec3 tp, LivingEntity t, double min, double max, Squad s) {
        Vec3 best = null; double bs = -1e9;
        Vec3 eye = t != null ? t.getEyePosition() : tp.add(0, 1.6, 0);
        for (int k = 0; k < 16; k++) {
            double a = Math.PI * 2 * k / 16, r = (min + max) / 2 + ((k & 1) == 0 ? -1.5 : 1.5);
            Vec3 c = standable(m, new Vec3(tp.x + Math.cos(a) * r, m.getY(), tp.z + Math.sin(a) * r));
            if (c == null) continue;
            Vec3 from = c.add(0, m.getEyeHeight(), 0);
            boolean clear = m.level().clip(new ClipContext(from, eye, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, m)).getType() == HitResult.Type.MISS;
            double score = (clear ? 100 : 0) - c.distanceTo(m.position()) * 2 + Math.min(4, c.y - tp.y) * 3;
            if (s != null) for (Mob o : s.members) if (o != m && o.position().distanceTo(c) < 3) score -= 15;   // not on top of each other
            if (score > bs) { bs = score; best = c; }
        }
        return best;
    }

    /** The nearest place near p where the mob can stand (two blocks of air above solid ground), searching up and down. */
    /** Room to stand for this mob's height (a wither skeleton needs three blocks). */
    /** a flier's straight flight to v: its whole body swept along the line hits nothing (what a ghast's own move control checks) */
    static boolean flyable(Mob m, Vec3 v) {
        Vec3 d = v.subtract(m.position());
        int steps = Math.max(1, (int) Math.ceil(d.length() / Math.max(0.5, m.getBbWidth() / 2)));
        net.minecraft.world.phys.AABB box = m.getBoundingBox();
        Vec3 step = d.scale(1.0 / steps);
        for (int i = 0; i < steps; i++) { box = box.move(step); if (!m.level().noCollision(m, box)) return false; }
        return true;
    }

    static boolean fits(Mob m, Vec3 v) {
        BlockPos b = BlockPos.containing(v);
        for (int i = 0; i < Math.ceil(m.getBbHeight()); i++) {
            BlockPos q = b.above(i);
            if (!m.level().getBlockState(q).getCollisionShape(m.level(), q).isEmpty()) return false;
        }
        return true;
    }

    static Vec3 standable(Mob m, Vec3 p) {
        var lv = m.level();
        BlockPos b = BlockPos.containing(p);
        for (int dy = 0; dy <= 5; dy++) for (int sgn : new int[]{1, -1}) {
            BlockPos q = b.above(dy * sgn);
            if (lv.getBlockState(q.below()).isSolid() && lv.getBlockState(q).getCollisionShape(lv, q).isEmpty() && lv.getBlockState(q.above()).getCollisionShape(lv, q.above()).isEmpty()
                    && lv.getFluidState(q).isEmpty())
                return new Vec3(q.getX() + 0.5, q.getY(), q.getZ() + 0.5);
            if (dy == 0) break;
        }
        return null;
    }

    // ------------------------------------------------------------------ squads (every second)
    void hive() {
        Map<UUID, List<Mob>> by = new HashMap<>();
        for (ServerPlayer p : players()) {
            ServerLevel lv = (ServerLevel) p.level();
            for (Mob m : lv.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(40), x -> x.isAlive() && x instanceof Monster)) {
                Mind md = minds.get(m.getUUID());
                if (md == null) continue;
                boolean onIt = target(m) == p || (md.about != null && md.about.equals(p.getUUID()) && md.lastKnown != null);
                if (onIt) by.computeIfAbsent(p.getUUID(), k -> new ArrayList<>()).add(m);
            }
        }
        squads.keySet().removeIf(k -> !by.containsKey(k));
        for (var e : by.entrySet()) {
            ServerPlayer p = player(e.getKey());
            if (p == null) continue;
            Squad s = squads.computeIfAbsent(e.getKey(), k -> { Squad q = new Squad(k); q.missionSince = tick; q.hpAtStart = p.getHealth(); return q; });
            int before = s.members.size();
            s.members.clear(); s.members.addAll(e.getValue());
            s.peak = Math.max(s.peak, s.members.size());
            if (s.startCount == 0) s.startCount = s.members.size();
            s.leader = s.members.stream().max(Comparator.comparingDouble(Mob::getMaxHealth)).orElse(null);
            // roles
            List<Mob> fighters = new ArrayList<>();
            for (Mob m : s.members) {
                Mind md = minds.get(m.getUUID());
                switch (md.kind) {
                    case "ranged" -> md.role = "marksman";
                    case "creeper" -> md.role = "sapper";
                    case "support" -> md.role = "support";
                    case "spider" -> md.role = "flanker";
                    default -> fighters.add(m);
                }
            }
            fighters.sort(Comparator.comparingDouble(m -> m.distanceTo(p)));
            int tanks = Math.max(1, fighters.size() / 3);
            for (int i = 0; i < fighters.size(); i++) minds.get(fighters.get(i).getUUID()).role = i < tanks ? "tank" : "flanker";
            // morale: how many are left, how hurt they are
            double hp = 0; for (Mob m : s.members) hp += m.getHealth() / m.getMaxHealth();
            s.morale = (s.members.size() / (double) Math.max(1, s.peak)) * (hp / Math.max(1, s.members.size()));
            // the mission
            String want = s.mission;
            int melee = (int) s.members.stream().filter(m -> { String k = minds.get(m.getUUID()).kind; return "melee".equals(k) || "spider".equals(k) || "wither".equals(k); }).count();
            if (s.morale < 0.35 && s.members.size() >= 2) want = "regroup";
            else if (p.getHealth() < p.getMaxHealth() * 0.35f) want = "press";
            else if ("regroup".equals(s.mission) && tick - s.missionSince < 100) want = "regroup";
            else if (tick - s.missionSince > 400 || "regroup".equals(s.mission) || before == 0) {
                List<String> opts = new ArrayList<>(List.of("press"));
                if (melee >= 3) opts.add("surround");
                if (!m_isDay(p) && melee >= 2) opts.add("ambush");
                want = choose(p.getUUID(), opts);
            }
            if ("ambush".equals(s.mission) && !s.sprung) for (Mob m : s.members) if (m.distanceTo(p) < 6 || m.hurtTime > 0) s.sprung = true;
            if (!want.equals(s.mission)) {
                // what the last mission did: damage to the player, minus losses
                double reward = (s.hpAtStart - p.getHealth()) - 2.0 * Math.max(0, s.peak - s.members.size());
                if (!"regroup".equals(s.mission) && tick - s.missionSince > 60) learn(p.getUUID(), s.mission, reward);
                s.mission = want; s.missionSince = tick; s.hpAtStart = p.getHealth(); s.sprung = false;
            }
        }
    }
    static boolean m_isDay(ServerPlayer p) { return p.level().isBrightOutside(); }

    // ------------------------------------------------------------------ animals: the herd flees together
    void herd(Mob m, Mind md) {
        LivingEntity by = m.getLastHurtByMob();
        if (by == null || m.tickCount - m.getLastHurtByMobTimestamp() > 40 || !(m instanceof PathfinderMob)) {
            if (md.order != null && md.order.expired(tick)) md.order = null;
            return;
        }
        List<Mob> herd = m.level().getEntitiesOfClass(Mob.class, m.getBoundingBox().inflate(16), o -> o.getType() == m.getType() && o.isAlive());
        double cx = 0, cz = 0;
        for (Mob o : herd) { cx += o.getX(); cz += o.getZ(); }
        cx /= herd.size(); cz /= herd.size();
        Vec3 dir = new Vec3(cx - by.getX(), 0, cz - by.getZ());
        if (dir.lengthSqr() < 0.01) dir = new Vec3(m.getX() - by.getX(), 0, m.getZ() - by.getZ());
        if (dir.lengthSqr() < 0.01) dir = new Vec3(1, 0, 0);
        dir = dir.normalize();
        for (Mob o : herd) {
            Mind om = minds.get(o.getUUID());
            if (om == null) { om = new Mind(o.getUUID(), "herd"); minds.put(om.id, om); fit(o); }
            Vec3 to = standable(o, o.position().add(dir.scale(14)).add((o.getId() % 5 - 2), 0, (o.getId() % 3 - 1) * 2));
            if (to == null) to = o.position().add(dir.scale(14));
            om.order = new Order(Order.Kind.MOVE, to, o == m ? 2.0 : 1.7, tick + 80, null, "herd flees");
        }
    }

    // ------------------------------------------------------------------ villages: alarm, flight, golems
    final Map<UUID, Long> alarmed = new HashMap<>();
    public boolean isFleeing(UUID id) { return fleeing.containsKey(id); }
    final Map<UUID, Object[]> fleeing = new HashMap<>();                     // villager -> {target, until}
    void villages() {
        // those already fleeing keep going (their brain would otherwise pick something else to do)
        for (ServerPlayer p : players()) {
            ServerLevel lv = (ServerLevel) p.level();
            for (AbstractVillager v : lv.getEntitiesOfClass(AbstractVillager.class, p.getBoundingBox().inflate(radius), LivingEntity::isAlive)) {
                Object[] f = fleeing.get(v.getUUID());
                if (f == null) continue;
                if (tick > (long) f[1]) { fleeing.remove(v.getUUID()); continue; }
                v.getBrain().setMemoryWithExpiry(MemoryModuleType.WALK_TARGET, new WalkTarget((Vec3) f[0], v.isBaby() ? 0.9f : 0.75f, 1), 40);
                if (v.getNavigation().isDone()) v.getNavigation().moveTo(((Vec3) f[0]).x, ((Vec3) f[0]).y, ((Vec3) f[0]).z, v.isBaby() ? 0.9 : 0.75);
            }
        }
        fleeing.values().removeIf(f -> tick > (long) f[1] + 200);
        shelterAtNight();
        for (ServerPlayer p : players()) {
            ServerLevel lv = (ServerLevel) p.level();
            for (AbstractVillager v : lv.getEntitiesOfClass(AbstractVillager.class, p.getBoundingBox().inflate(radius), LivingEntity::isAlive)) {
                LivingEntity threat = null;
                LivingEntity hurt = v.getLastHurtByMob();
                if (hurt != null && v.tickCount - v.getLastHurtByMobTimestamp() < 100) threat = hurt;
                if (threat == null) threat = lv.getEntitiesOfClass(Monster.class, v.getBoundingBox().inflate(10), mo -> mo.isAlive() && !(mo instanceof ZombifiedPiglin) && v.hasLineOfSight(mo))
                        .stream().min(Comparator.comparingDouble(v::distanceTo)).orElse(null);
                if (threat != null) alarm(lv, v, threat);
            }
        }
        alarmed.values().removeIf(t -> tick - t > 200);
    }
    void alarm(ServerLevel lv, AbstractVillager from, LivingEntity threat) {
        if (alarmed.containsKey(from.getUUID()) && tick - alarmed.get(from.getUUID()) < 40) return;
        alarmed.put(from.getUUID(), tick);
        // the others run with it, away from the danger (to where the village is, not into the wild)
        boolean night = night(lv);
        for (AbstractVillager o : lv.getEntitiesOfClass(AbstractVillager.class, from.getBoundingBox().inflate(24), LivingEntity::isAlive)) {
            if (night && !lv.canSeeSky(o.blockPosition())) { alarmed.put(o.getUUID(), tick); continue; }   // at night, inside is the safe place: stay there
            Vec3 away = night ? shelter(lv, o) : null;
            if (away != null && away.distanceToSqr(threat.position()) < 9) away = null;
            if (away == null) away = DefaultRandomPos.getPosAway(o, 14, 6, threat.position());
            if (away == null) {                                                    // no random spot found: straight away from it
                Vec3 d = o.position().subtract(threat.position()).multiply(1, 0, 1);
                if (d.lengthSqr() < 1e-3) d = new Vec3(1, 0, 0);
                away = standable(o, o.position().add(d.normalize().scale(12)));
                if (away == null) continue;
            }
            o.getBrain().setMemoryWithExpiry(MemoryModuleType.WALK_TARGET, new WalkTarget(away, o.isBaby() ? 0.9f : 0.75f, 1), 40);
            fleeing.put(o.getUUID(), new Object[]{away, tick + 120});
            alarmed.put(o.getUUID(), tick);
        }
        // golems come and fight (monsters, or whoever hurt a villager)
        boolean hostile = threat instanceof Monster || threat == from.getLastHurtByMob();
        if (!hostile) return;
        if (threat instanceof net.minecraft.world.entity.player.Player pl) grudge.put(pl.getUUID(), tick + 300);
        for (IronGolem g : lv.getEntitiesOfClass(IronGolem.class, from.getBoundingBox().inflate(48), LivingEntity::isAlive))
            if (g.getTarget() == null || !g.getTarget().isAlive()) g.setTarget(threat);
    }


    // ------------------------------------------------------------------ villagers go inside at dusk (and stay in when a monster comes)
    /** From dusk to dawn, or in a thunderstorm. */
    static boolean night(ServerLevel lv) { long t = lv.getOverworldClockTime() % 24000; return t >= 11800 && t <= 23300 || lv.isThundering(); }
    final Map<UUID, Object[]> shelters = new HashMap<>();                    // villager -> {spot, until}
    /** Where it is safe for this villager: its own bed, else the nearest spot under a roof. */
    Vec3 shelter(ServerLevel lv, AbstractVillager v) {
        if (v instanceof net.minecraft.world.entity.npc.villager.Villager vv) {
            var home = vv.getBrain().getMemory(MemoryModuleType.HOME);
            if (home.isPresent() && home.get().dimension() == lv.dimension() && home.get().pos().distSqr(v.blockPosition()) < 64 * 64) {
                Vec3 b = standable(v, Vec3.atBottomCenterOf(home.get().pos()));
                return b != null ? b : Vec3.atBottomCenterOf(home.get().pos());
            }
        }
        Object[] c = shelters.get(v.getUUID());
        if (c != null && tick < (long) c[1]) return (Vec3) c[0];
        BlockPos at = v.blockPosition(); Vec3 best = null; double bd = 1e9;
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-16, -3, -16), at.offset(16, 3, 16))) {
            double d = q.distSqr(at);
            if (d >= bd || lv.canSeeSky(q)) continue;
            if (!lv.getBlockState(q.below()).isSolid() || !lv.getBlockState(q).getCollisionShape(lv, q).isEmpty() || !lv.getBlockState(q.above()).getCollisionShape(lv, q.above()).isEmpty()
                    || !lv.getFluidState(q).isEmpty() || lv.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, q) < 8) continue;   // a lit room, not a cave
            bd = d; best = new Vec3(q.getX() + 0.5, q.getY(), q.getZ() + 0.5);
        }
        shelters.put(v.getUUID(), new Object[]{best, tick + 1200});
        return best;
    }
    public final Map<UUID, Vec3> goingInside = new HashMap<>();
    void shelterAtNight() {
        goingInside.clear();
        for (ServerPlayer p : players()) {
            ServerLevel lv = (ServerLevel) p.level();
            if (!night(lv)) continue;
            for (AbstractVillager v : lv.getEntitiesOfClass(AbstractVillager.class, p.getBoundingBox().inflate(radius), LivingEntity::isAlive)) {
                if (fleeing.containsKey(v.getUUID()) || v.isSleeping() || !lv.canSeeSky(v.blockPosition())) continue;
                if (v instanceof net.minecraft.world.entity.npc.villager.Villager vv && vv.isTrading()) continue;
                Vec3 in = shelter(lv, v);
                if (in == null) continue;
                goingInside.put(v.getUUID(), in);
                v.getBrain().setMemoryWithExpiry(MemoryModuleType.WALK_TARGET, new WalkTarget(in, v.isBaby() ? 0.8f : 0.6f, 0), 40);
            }
        }
        if (tick % 2400 == 0) shelters.values().removeIf(c -> tick > (long) c[1]);
    }

    // ================================================================== for the self-test and /allaycompanions minds
    public int fleeingVillagers() { return fleeing.size(); }
    public String status() {
        StringBuilder b = new StringBuilder("Byxin Minds: " + minds.size() + " mobs thinking, " + squads.size() + " squad(s)");
        for (Squad s : squads.values()) b.append("; squad of ").append(s.members.size()).append(" on ").append(s.mission).append(String.format(Locale.ROOT, " (morale %.2f)", s.morale));
        return b.toString();
    }

    // ================================================================== raids: illagers fight as one army
    /** Per raider: {role, focus, centre, group size}. Worked out every second for each band of raiders. */
    final Map<UUID, Object[]> raidPlan = new HashMap<>();
    static boolean isRaider(Mob m) { return m instanceof net.minecraft.world.entity.raid.Raider; }
    static String raidRole(Mob m) {
        if (m instanceof net.minecraft.world.entity.monster.illager.Vindicator || m instanceof net.minecraft.world.entity.monster.Ravager) return "tank";
        if (m instanceof Pillager && hasRangedWeapon(m)) return "marksman";
        if (m instanceof Witch) return "medic";
        return "caster";                                                   // evokers, illusioners
    }

    /**
     * A raid is an army, not a crowd. Raiders near each other are one band. The band picks one target together:
     * a player who comes near first, else the iron golem (the village's defender: everyone on it at once), else
     * the villagers. Spread out bands gather before they attack. Tanks (vindicators, ravagers) go in front;
     * pillagers hold shooting range on the side the band comes from, with a clear line of fire; evokers stay behind
     * the tanks; witches follow whoever is hurt. A badly hurt tank falls back behind the shooters. No blocks broken.
     */
    void raids(Set<Mob> seen) {
        raidPlan.clear();
        List<Mob> rs = new ArrayList<>();
        for (Mob m : seen) if (isRaider(m) && m.isAlive()) rs.add(m);
        Set<Mob> done = new HashSet<>();
        for (Mob first : rs) {
            if (done.contains(first)) continue;
            List<Mob> band = new ArrayList<>(); Deque<Mob> todo = new ArrayDeque<>(); todo.add(first); done.add(first);
            while (!todo.isEmpty()) {
                Mob a = todo.poll(); band.add(a);
                for (Mob b : rs) if (!done.contains(b) && b.level() == a.level() && b.distanceTo(a) < 20) { done.add(b); todo.add(b); }
            }
            double cx = 0, cy = 0, cz = 0;
            for (Mob m : band) { cx += m.getX(); cy += m.getY(); cz += m.getZ(); }
            Vec3 c = new Vec3(cx / band.size(), cy / band.size(), cz / band.size());
            var lv = first.level();
            AABB near = new AABB(c, c).inflate(36);
            LivingEntity focus = null; double fd = 1e9;
            for (ServerPlayer p : players()) {
                if (p.level() != lv || p.isSpectator() || p.isCreative() || !p.isAlive()) continue;
                double d = p.position().distanceTo(c);
                if (d < 24 && d < fd) { fd = d; focus = p; }
            }
            if (focus == null) for (IronGolem g : lv.getEntitiesOfClass(IronGolem.class, near, g -> g.isAlive())) {
                double d = g.position().distanceTo(c); if (d < 28 && d < fd) { fd = d; focus = g; }
            }
            if (focus == null) for (AbstractVillager v : lv.getEntitiesOfClass(AbstractVillager.class, near.inflate(8), v -> v.isAlive())) {
                double d = v.position().distanceTo(c); if (d < fd) { fd = d; focus = v; }
            }
            double spread = 0;
            for (Mob m : band) spread = Math.max(spread, m.position().distanceTo(c));
            for (Mob m : band) raidPlan.put(m.getUUID(), new Object[]{raidRole(m), focus, c, band.size(), spread});
        }
    }

    boolean raidThink(Mob m, Mind md) {
        Object[] p = raidPlan.get(m.getUUID());
        if (p == null) return false;
        String role = (String) p[0]; LivingEntity f = (LivingEntity) p[1]; Vec3 c = (Vec3) p[2]; int n = (int) p[3]; double spread = (double) p[4];
        md.role = role;
        if (f == null || !f.isAlive()) { md.order = null; md.lastAct = "raid:marches"; return true; }
        double d = m.distanceTo(f);
        Vec3 back = c.subtract(f.position()).multiply(1, 0, 1);                // from the target towards the band
        back = back.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : back.normalize();
        Vec3 side = new Vec3(-back.z, 0, back.x);
        // gather first: no raider runs in alone
        if (spread > 14 && d > 10 && m.position().distanceTo(c) > 7) {
            Vec3 to = standable(m, c); if (to == null) to = c;
            md.order = new Order(Order.Kind.MOVE, to, 1.1, tick + 14, f, "raid gather"); md.lastAct = "raid:gathers the band"; return true;
        }
        switch (role) {
            case "tank" -> {
                if (m.getHealth() < m.getMaxHealth() * 0.3f && d < 8) {                 // badly hurt: back behind the shooters
                    Vec3 to = standable(m, f.position().add(back.scale(16))); if (to == null) to = c;
                    md.order = new Order(Order.Kind.MOVE, to, 1.3, tick + 30, null, "raid fall back"); md.lastAct = "raid:hurt, falls back"; return true;
                }
                setTarget(m, f);
                md.order = new Order(Order.Kind.ENGAGE, null, 0, tick + 20, f, "raid charge");
                md.lastAct = f instanceof IronGolem ? "raid:charges the golem" : f instanceof ServerPlayer ? "raid:charges you" : "raid:charges";
            }
            case "marksman" -> {
                setTarget(m, f);
                int k = Math.floorMod(m.getUUID().hashCode(), 5) - 2;                   // its own place in the line
                Vec3 spot = f.position().add(back.scale(12)).add(side.scale(k * 3.5));
                boolean los = m.hasLineOfSight(f);
                if (d < 7.5) {
                    Vec3 to = standable(m, m.position().add(m.position().subtract(f.position()).multiply(1, 0, 1).normalize().scale(6)));
                    if (to != null) { md.order = new Order(Order.Kind.MOVE, to, 1.35, tick + 12, f, "raid back off"); md.lastAct = "raid:too close, backs off"; return true; }
                }
                if (d > 16 || !los || m.position().distanceTo(spot) > 6) {
                    Vec3 to = standable(m, spot);
                    if (to != null) { md.order = new Order(Order.Kind.MOVE, to, 1.15, tick + 14, f, "raid line"); md.lastAct = los ? "raid:takes its place in the line" : "raid:finds a clear shot"; return true; }
                }
                md.order = new Order(Order.Kind.VANILLA, null, 0, tick + 20, f, "raid shoot"); md.lastAct = "raid:shoots";
            }
            case "caster" -> {
                setTarget(m, f);
                if (d < 9 || d > 17) {
                    Vec3 to = standable(m, f.position().add(back.scale(13)).add(side.scale(4)));
                    if (to != null) { md.order = new Order(Order.Kind.MOVE, to, 1.2, tick + 14, f, "raid caster"); md.lastAct = "raid:stays behind the tanks"; return true; }
                }
                md.order = new Order(Order.Kind.VANILLA, null, 0, tick + 20, f, "raid cast"); md.lastAct = "raid:casts";
            }
            default -> {                                                               // medic: to whoever is hurt
                Mob hurt = null; float lo = 0.75f;
                for (Mob o : m.level().getEntitiesOfClass(Mob.class, m.getBoundingBox().inflate(16), o -> o != m && isRaider(o) && o.isAlive()))
                    if (o.getHealth() / o.getMaxHealth() < lo) { lo = o.getHealth() / o.getMaxHealth(); hurt = o; }
                if (hurt != null && m.distanceTo(hurt) > 4) {
                    Vec3 to = standable(m, hurt.position()); if (to != null) { md.order = new Order(Order.Kind.MOVE, to, 1.25, tick + 14, hurt, "raid heal"); md.lastAct = "raid:runs to heal"; return true; }
                }
                md.order = new Order(Order.Kind.VANILLA, null, 0, tick + 20, null, "raid medic"); md.lastAct = hurt != null ? "raid:heals" : "raid:keeps close";
            }
        }
        return true;
    }

    // ================================================================== iron golems: the village's guardians
    static final net.minecraft.resources.Identifier C_PACE = net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "creeper_pace");
    static final net.minecraft.resources.Identifier G_HP = net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "golem_health");
    static final net.minecraft.resources.Identifier G_ARMOR = net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "golem_armor");
    static final net.minecraft.resources.Identifier G_DMG = net.minecraft.resources.Identifier.fromNamespaceAndPath("allay_companions", "golem_damage");
    final Map<UUID, Vec3> golemHome = new HashMap<>();
    public boolean golemDuels = false;                       // config: crowded golems fight it out
    final Map<UUID, UUID> duel = new HashMap<>();          // golem -> the rival it fights (too many golems in one place)
    final Map<UUID, Long> duelUntil = new HashMap<>(), golemCheck = new HashMap<>();
    final Map<UUID, Long> golemSlam = new HashMap<>();
    static void buff(LivingEntity e, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> a, net.minecraft.resources.Identifier id, double v) {
        var inst = e.getAttribute(a);
        if (inst != null && !inst.hasModifier(id)) inst.addPermanentModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(id, v, net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
    }

    /**
     * Stronger: 160 health, armour, a heavier punch. Smarter: it takes the threat that matters most (whoever is hurting a
     * villager, then the archers and casters behind the line), golems share out the enemies instead of all chasing one,
     * it will not be lured far from the village, and when badly hurt with no villager in danger it falls back home and
     * mends. Never breaks or places blocks; a golem a player built stays friendly to players as in vanilla.
     */
    final Map<UUID, Long> grudge = new HashMap<>();      // players who hurt a villager, until when a golem may go for them
    /** every tick: lava melts it fast; players are only fair game while they hurt villagers or the golem itself */
    void golemTick(IronGolem g, Mind md) {
        if (!(g.level() instanceof ServerLevel ls)) return;
        // iron in lava melts: ~5 s instead of vanilla's slow burn (drops as usual: a lava-blade iron farm keeps working)
        if (g.isInLava() && tick % 5 == 0) {
            md.lastAct = "golem:melts in the lava";
            if (g.getHealth() > 8f) g.setHealth(g.getHealth() - 8f);
            else g.hurtServer(ls, ls.damageSources().lava(), 1000f);
        }
        // whoever hits the golem itself gets hit back (no free iron from village golems; a lava farm never hits it)
        if (g.getLastHurtByMob() instanceof net.minecraft.world.entity.player.Player hp && g.tickCount - g.getLastHurtByMobTimestamp() < 100
                && !hp.isCreative() && !hp.isSpectator()) {
            grudge.put(hp.getUUID(), tick + 300);
            if (g.getTarget() == null && hp.distanceTo(g) < 40) g.setTarget(hp);  // also an archer further away
        }
        // who hurt a villager near this golem lately
        if (tick % 5 == 0) for (AbstractVillager v : ls.getEntitiesOfClass(AbstractVillager.class, g.getBoundingBox().inflate(48), LivingEntity::isAlive))
            if (v.getLastHurtByMob() instanceof net.minecraft.world.entity.player.Player p && v.tickCount - v.getLastHurtByMobTimestamp() < 100
                    && !p.isCreative() && !p.isSpectator()) {
                grudge.put(p.getUUID(), tick + 300);
                if (g.getTarget() == null && p.distanceTo(g) < 24 && !g.isPlayerCreated()) g.setTarget(p);   // the golem comes
            }
        // a player it may not fight (never hurt a villager or the golem): let go
        if (g.getTarget() instanceof net.minecraft.world.entity.player.Player p && grudge.getOrDefault(p.getUUID(), 0L) < tick) {
            g.setTarget(null);
            g.stopBeingAngry();
            if (md.order != null && md.order.lookAt == p) md.order = null;
        }
        if (tick % 200 == 0) { grudge.values().removeIf(t -> t < tick); reachMemo.values().removeIf(v -> v[1] < tick); }
        // a target it cannot get to (a zombie in the cave under the village, a skeleton behind a wall): let it go, or the
        // golem stands on the spot turning after it and never patrols. Vanilla's own targeting picks those up too.
        if (tick % 20 == (g.getId() & 15) && g.getTarget() instanceof Mob t && !(t instanceof IronGolem) && !reaches(g, t)) {
            g.setTarget(null);
            if (md.order != null && md.order.lookAt == t) md.order = null;
            md.lastAct = "golem:can't get there, back to patrol";
        }
    }

    /** why reaches() says what it says, for the self-test report */
    public String reachInfo(IronGolem g, Mob t) {
        var nav = g.getNavigation(); var cur = nav.getPath();
        var p = nav.createPath(t, 1);
        return String.format(java.util.Locale.ROOT, "dist %.1f, dy %.1f, onGround %s, path %s%s", g.distanceTo(t), t.getY() - g.getY(), g.onGround(),
                p == null ? "null" : (p.canReach() ? "reaches" : "stops at " + p.getEndNode().asBlockPos().toShortString() + " of " + p.getNodeCount()), p != null && p == cur ? " (the one it walks)" : "");
    }

    /** a player is forgiven at once (the self-test, an admin): no golem holds a grudge any more */
    public void forgive(ServerPlayer p) { grudge.remove(p.getUUID()); }

    /** remembered per golem and target: {1 reachable / 0 not, until when} */
    final Map<String, long[]> reachMemo = new HashMap<>();
    /** can the golem walk to it? sight is not enough (a cave below, a fence) and no sight is not a no (round a corner) */
    public boolean reaches(IronGolem g, Mob t) {
        if (g.distanceTo(t) < 2.5) return true;
        if (Math.abs(t.getY() - g.getY()) > 8) return false;                 // a cave far below or a cliff above
        if (g.distanceTo(t) > 14) return true;                               // too far for the pathfinder to tell yet: go, and ask again closer by
        if (!g.onGround()) return true;                                      // mid-jump or knocked back: the pathfinder can't plan now, that is no "no"
        String k = g.getUUID() + "|" + t.getUUID();
        long[] m = reachMemo.get(k);
        if (m != null && m[1] >= tick) return m[0] == 1;
        net.minecraft.world.level.pathfinder.Path path = g.getNavigation().createPath(t, 1);
        if (path == null) return true;                                       // no plan at all (busy, not loaded): ask again later
        // the navigation hands back the path it is already walking when the target block is the same; that one was planned
        // from further away and may stop short only because of its range. That is no "no": ask again in a while.
        if (path == g.getNavigation().getPath() && !path.canReach()) return true;
        boolean ok = path.canReach();
        if (!ok && path.getEndNode() != null && Math.abs(t.getY() - g.getY()) < 3) {
            // the search stopped before it got there (its node budget), not at a wall: on about the same level, keep going
            var end = path.getEndNode();
            if (Math.hypot(end.x + .5 - t.getX(), end.z + .5 - t.getZ()) > 3) ok = true;
        }
        reachMemo.put(k, new long[]{ok ? 1 : 0, tick + (ok ? 40 : 200)});   // a dead end is asked again only after 10 s
        return ok;
    }

    void golem(IronGolem g, Mind md) {
        md.role = "guardian";
        boolean fresh = g.getAttribute(Attributes.MAX_HEALTH) != null && !g.getAttribute(Attributes.MAX_HEALTH).hasModifier(G_HP);
        buff(g, Attributes.MAX_HEALTH, G_HP, 60);
        buff(g, Attributes.ARMOR, G_ARMOR, 8);
        buff(g, Attributes.ATTACK_DAMAGE, G_DMG, 4);
        if (fresh) g.setHealth(g.getMaxHealth());
        Vec3 home = golemHome.computeIfAbsent(g.getUUID(), k -> g.position());
        var lv = g.level();
        boolean burning = g.isOnFire() || g.isInLava();
        List<AbstractVillager> folk = lv.getEntitiesOfClass(AbstractVillager.class, new AABB(home, home).inflate(40), LivingEntity::isAlive);
        // too many golems: villagers that know four are around call no more (vanilla only forgets because ours roam),
        // and with more than four and nothing to fight, two of them settle it (the loser drops its iron as usual)
        if (!g.isPlayerCreated()) {
            List<IronGolem> crowd = lv.getEntitiesOfClass(IronGolem.class, g.getBoundingBox().inflate(32), o -> o.isAlive() && !o.isPlayerCreated());
            boolean checkNow = tick >= golemCheck.getOrDefault(g.getUUID(), 0L);       // about every 5 s per golem
            if (checkNow) golemCheck.put(g.getUUID(), tick + 100 + (g.getId() & 63));
            if (checkNow && crowd.size() >= 4)
                for (AbstractVillager v : folk) if (v instanceof net.minecraft.world.entity.npc.villager.Villager vv)
                    vv.getBrain().setMemoryWithExpiry(MemoryModuleType.GOLEM_DETECTED_RECENTLY, true, 600L);
            UUID rid = duel.get(g.getUUID());
            if (rid != null) {
                Entity rv = lv instanceof ServerLevel sl0 ? sl0.getEntity(rid) : null;
                if (!(rv instanceof IronGolem rival) || !rival.isAlive() || tick > duelUntil.getOrDefault(g.getUUID(), 0L)) {
                    duel.remove(g.getUUID()); duelUntil.remove(g.getUUID()); g.setTarget(null);
                } else {
                    g.setTarget(rival);
                    md.order = new Order(Order.Kind.ENGAGE, null, 0, tick + 20, rival, "golem duel");
                    md.lastAct = "golem:fights a rival (too many golems)";
                    return;
                }
            } else if (golemDuels && checkNow && crowd.size() > 4 && g.getTarget() == null && duel.size() < 2) {
                boolean calm = lv.getEntitiesOfClass(Mob.class, g.getBoundingBox().inflate(24), mo -> mo.isAlive() && mo instanceof Enemy).isEmpty();
                IronGolem other = null;
                for (IronGolem o : crowd) if (o != g && !duel.containsKey(o.getUUID()) && target(o) == null && (other == null || o.distanceToSqr(g) < other.distanceToSqr(g))) other = o;
                if (calm && other != null) {
                    duel.put(g.getUUID(), other.getUUID()); duel.put(other.getUUID(), g.getUUID());
                    duelUntil.put(g.getUUID(), tick + 1200); duelUntil.put(other.getUUID(), tick + 1200);
                    g.setTarget(other); other.setTarget(g);                     // both turn on each other at once
                    AllayCompanions.LOG.info("Byxin Minds: {} golems together, two of them fight it out", crowd.size());
                }
            }
        }
        // the threats: monsters near the golem or near a villager of its village
        List<Mob> threats = new ArrayList<>();
        for (Mob mo : lv.getEntitiesOfClass(Mob.class, g.getBoundingBox().inflate(24), mo -> mo.isAlive() && mo instanceof Enemy && !(mo instanceof Creeper) && !(mo instanceof ZombifiedPiglin))) threats.add(mo);
        for (AbstractVillager v : folk) for (Mob mo : lv.getEntitiesOfClass(Mob.class, v.getBoundingBox().inflate(12), mo -> mo.isAlive() && mo instanceof Enemy && !(mo instanceof Creeper) && !(mo instanceof ZombifiedPiglin))) if (!threats.contains(mo)) threats.add(mo);
        threats.removeIf(mo -> !reaches(g, mo));        // only what it can walk to: cave mobs under the village are no threat
        boolean danger = false;
        int onMe = 0, close = 0;
        for (Mob t : threats) {
            if (target(t) instanceof AbstractVillager) danger = true;
            if (target(t) == g && t.distanceTo(g) < 8) onMe++;
            if (t.distanceTo(g) < 3.5 && g.hasLineOfSight(t)) close++;          // behind glass (a farm's zombie) does not count
        }
        // surrounded: a ground slam throws them all back (damage + knockback, no blocks touched)
        if (close >= 2 && tick >= golemSlam.getOrDefault(g.getUUID(), 0L) && lv instanceof ServerLevel sl) {
            golemSlam.put(g.getUUID(), tick + 60);
            for (Mob t : threats) if (t.distanceTo(g) < 4.5 && g.hasLineOfSight(t)) {
                t.hurtServer(sl, sl.damageSources().mobAttack(g), 8f);
                Vec3 d = t.position().subtract(g.position()).multiply(1, 0, 1);
                if (d.lengthSqr() < 1e-3) d = new Vec3(1, 0, 0);
                d = d.normalize().scale(1.3);
                t.push(d.x, 0.45, d.z); t.needsSync = true;
            }
            sl.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION, g.getX(), g.getY() + 0.2, g.getZ(), 6, 1.5, 0.1, 1.5, 0);
            sl.playSound(null, g.blockPosition(), net.minecraft.sounds.SoundEvents.IRON_GOLEM_ATTACK, net.minecraft.sounds.SoundSource.HOSTILE, 1.5f, 0.6f);
            md.lastAct = "golem:slams the ground";
        }
        // badly hurt, nobody in danger and nobody on it: back home to mend (running from a pack only gets it killed)
        if (g.getHealth() < g.getMaxHealth() * 0.3f && !danger && onMe == 0) {
            g.setTarget(null);
            if (g.position().distanceTo(home) > 4) { md.order = new Order(Order.Kind.MOVE, home, 1.0, tick + 20, null, "golem mend"); md.lastAct = "golem:hurt, falls back to mend"; }
            else { md.order = null; md.lastAct = "golem:mends"; }
            if ((tick & 1) == 0 && !burning) g.heal(1f);
            return;
        }
        if (threats.isEmpty()) {
            md.order = null;
            md.lastAct = g.getTarget() instanceof net.minecraft.world.entity.player.Player ? "golem:goes for whoever hit it" : "golem:keeps watch";
            if (g.getHealth() < g.getMaxHealth() && (tick % 4) == 0 && !burning) g.heal(1f);          // mends between fights
            return;
        }
        // the one that matters most
        Mob best = null; double bs = -1e9;
        for (Mob t : threats) {
            double sc = -t.distanceTo(g);
            if (target(t) instanceof AbstractVillager) sc += 40;                    // hurting a villager: first
            if (t instanceof net.minecraft.world.entity.monster.illager.Evoker || t instanceof Witch) sc += 18;   // casters behind the line
            if (t instanceof Pillager || t instanceof AbstractSkeleton) sc += 10;       // archers
            if (t.position().distanceTo(home) > 30) sc -= 30;                           // out there: let it come
            boolean taken = false;
            for (IronGolem o : lv.getEntitiesOfClass(IronGolem.class, g.getBoundingBox().inflate(24), o -> o != g && o.isAlive())) if (target(o) == t) taken = true;
            if (taken && threats.size() > 1) sc -= 25;                                  // share them out
            if (sc > bs) { bs = sc; best = t; }
        }
        if (best == null) return;
        // not lured away: past its leash it goes back towards the village and lets them come
        if (g.position().distanceTo(home) > 30 && best.position().distanceTo(home) > g.position().distanceTo(home)) {
            g.setTarget(null);
            md.order = new Order(Order.Kind.MOVE, home, 1.0, tick + 30, null, "golem leash"); md.lastAct = "golem:won't be lured away";
            return;
        }
        g.setTarget(best);
        md.order = new Order(Order.Kind.ENGAGE, null, 0, tick + 20, best, "golem guard");
        if (md.lastAct.equals("golem:slams the ground") && tick < golemSlam.getOrDefault(g.getUUID(), 0L) - 50) return;
        md.lastAct = best.getTarget() instanceof AbstractVillager ? "golem:saves a villager" : best instanceof net.minecraft.world.entity.monster.illager.Evoker || best instanceof Witch ? "golem:goes for the caster"
                : best instanceof Pillager || best instanceof AbstractSkeleton ? "golem:goes for the archers" : "golem:fights";
    }
}
