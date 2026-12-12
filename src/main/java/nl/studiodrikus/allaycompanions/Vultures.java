package nl.studiodrikus.allaycompanions;

import com.mojang.math.Transformation;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.animal.parrot.Parrot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import nl.studiodrikus.allaycompanions.mixin.DisplayInvoker;
import nl.studiodrikus.allaycompanions.mixin.ItemDisplayInvoker;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Griffon vultures as real animals. Each one is a body the server keeps like any other mob (hitbox, health, drops, it can be
 * hit and killed) with the vulture model riding it, so players without the mod see the same bird as before. The body is a
 * silent, invisible parrot that does nothing by itself: this class is its brain. It rides the thermals over its gorge in wide
 * circles, glides from one thermal to the next, lands on the rim by the nest and takes off again, steers away from rock,
 * flees high when it gets hurt, circles over the fallen baby on its ledge, and a pair fed rotten flesh raises a young one at
 * the nest. Because the brain runs here and not in the world's mob ticking, a bird never stops in mid-air at the edge of the
 * area the server simulates.
 */
final class Vultures {
    static final String MOB = "acv_mob", BODY = "acv_body", YOUNG = "acv_young", SITE = "acv_s";
    static final float SCALE = 2.6f, YOUNG_SCALE = 1.4f, HEALTH = 16f;   // the body's size: the hitbox (the model has its own size)
    static final int MAX_PER_SITE = 8, GROW = 24000, LOVE = 600, RESPAWN = 24000;
    static final double SEE = 200;

    enum Mode { SOAR, GLIDE, PERCH, TAKEOFF, FLARE }

    static final class V {
        Mode mode = Mode.SOAR;
        int t = 100, flap, love, cooldown, flee, age, site = -1;
        float yaw, turn, tturn, vy, spd = 0.3f, roll;
        boolean ccw, perchGoal, young;
        double top;
        Vec3 goal;
        int perch = -1;
        String model = "";
        float sentYaw = 999, sentRoll = 999, sentScale;
        UUID mate;
    }

    final Companions c;
    final Map<UUID, V> birds = new HashMap<>();
    final Map<Integer, Integer> emptySince = new HashMap<>();
    final Random rnd = new Random();
    int tick;

    Vultures(Companions c) { this.c = c; }

    // ------------------------------------------------------------------ places in a gorge

    static int top(ServerLevel lv, Quest.Site s) {
        return Math.max(s.nest.getY(), lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, s.center.getX(), s.center.getZ())) + 22;
    }
    /** the thermals: five columns of rising air over the gorge, and one over the baby while it waits on its ledge */
    List<Vec3> thermals(ServerLevel lv, Quest.Site s) {
        int top = top(lv, s);
        List<Vec3> l = new ArrayList<>();
        int n = 0;
        for (int[] k : new int[][]{{0, 0}, {40, 10}, {-40, -10}, {15, 45}, {-15, -45}})
            l.add(new Vec3(s.center.getX() + k[0] + .5, top + (n++ % 3) * 4, s.center.getZ() + k[1] + .5));
        if (s.ledge != null && c.quest.babyOnLedge(lv, s)) l.add(new Vec3(s.ledge.getX() + .5, Math.max(s.ledge.getY() + 18, top - 10), s.ledge.getZ() + .5));
        return l;
    }
    /** where they land: the nest and two spots on the rim beside it */
    List<Vec3> perches(ServerLevel lv, Quest.Site s) {
        List<Vec3> l = new ArrayList<>();
        for (int[] k : new int[][]{{0, 0}, {6, 4}, {-5, 6}}) {
            int px = s.nest.getX() + k[0], pz = s.nest.getZ() + k[1];
            int py = k[0] == 0 && k[1] == 0 ? s.nest.getY() + 1 : lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, px, pz);
            l.add(new Vec3(px + .5, py, pz + .5));
        }
        return l;
    }
    Quest.Site site(int i) { return i >= 0 && i < c.quest.sites.size() ? c.quest.sites.get(i) : null; }
    static int siteOf(Entity e) {
        for (String t : e.entityTags()) if (t.startsWith(SITE)) try { return Integer.parseInt(t.substring(SITE.length())); } catch (NumberFormatException ignored) {}
        return -1;
    }
    static boolean isVulture(Entity e) { return e instanceof Parrot && e.entityTags().contains(MOB); }

    // ------------------------------------------------------------------ birth

    /** A new gorge (or one from before vultures were animals): the old flying models and their points go, four vultures come. */
    void spawn(ServerLevel lv, Quest.Site s) {
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(s.center).inflate(300, 400, 300), e -> e.entityTags().contains("acv"))) e.discard();
        int top = top(lv, s);
        for (int b = 0; b < 4; b++) {
            Parrot p = bird(lv, s, new Vec3(s.center.getX() + b * 6 + .5, top + b * 3, s.center.getZ() - b * 4 + .5), b * 90, false);
            if (p != null) { V v = state(p); v.ccw = b % 2 == 1; v.t = 120 + b * 37; enterThermal(lv, p, v); }
        }
        s.vultures = true;
        emptySince.remove(s.index);
        c.quest.save();
    }

    Parrot bird(ServerLevel lv, Quest.Site s, Vec3 at, float yaw, boolean young) {
        Parrot p = EntityTypes.PARROT.create(lv, EntitySpawnReason.COMMAND);
        if (p == null) return null;
        p.snapTo(at.x, at.y, at.z, yaw, 0);
        p.addTag(MOB); p.addTag(SITE + s.index);
        if (young) p.addTag(YOUNG);
        p.setNoAi(true); p.setNoGravity(true); p.setSilent(true); p.setInvisible(true); p.setPersistenceRequired();
        var scale = p.getAttribute(Attributes.SCALE); if (scale != null) scale.setBaseValue(young ? YOUNG_SCALE : SCALE);
        var hp = p.getAttribute(Attributes.MAX_HEALTH); if (hp != null) hp.setBaseValue(young ? HEALTH / 2 : HEALTH);
        p.setHealth(young ? HEALTH / 2 : HEALTH);
        lv.addFreshEntity(p);
        V v = state(p); v.site = s.index; v.yaw = yaw; v.young = young;
        body(lv, p, v);
        return p;
    }

    V state(Parrot p) {
        return birds.computeIfAbsent(p.getUUID(), k -> {
            V v = new V();
            v.yaw = p.getYRot(); v.site = siteOf(p); v.young = p.entityTags().contains(YOUNG); v.ccw = rnd.nextBoolean();
            v.top = p.getY();
            return v;
        });
    }

    /** the vulture model riding its body (made again if it got lost) */
    Display.ItemDisplay body(ServerLevel lv, Parrot p, V v) {
        for (Entity e : p.getPassengers()) if (e instanceof Display.ItemDisplay d && e.entityTags().contains(BODY)) return d;
        Display.ItemDisplay d = EntityTypes.ITEM_DISPLAY.create(lv, EntitySpawnReason.COMMAND);
        if (d == null) return null;
        d.snapTo(p.getX(), p.getY(), p.getZ(), 0, 0);
        d.addTag(BODY);
        ItemStack s = new ItemStack(Items.PAPER);
        s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("allay_companions", "vulture_glide"));
        ((ItemDisplayInvoker) d).acc$item(s);
        ((ItemDisplayInvoker) d).acc$context(ItemDisplayContext.FIXED);
        ((DisplayInvoker) d).acc$viewRange(6f);
        lv.addFreshEntity(d);
        d.startRiding(p, true, false);
        v.model = "vulture_glide"; v.sentYaw = 999;
        return d;
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        tick++;
        if (c.quest == null) return;
        if (tick % 20 == 0) scan();
        if (tick % 100 == 0) population();
        for (var en : new ArrayList<>(birds.entrySet())) {                // a copy: a young one hatching adds to the birds while we go
            Parrot p = null;
            for (ServerLevel lv : c.serverRef().getAllLevels()) if (lv.getEntity(en.getKey()) instanceof Parrot x) { p = x; break; }
            if (p == null || !p.isAlive()) { birds.remove(en.getKey()); continue; }
            ServerLevel lv = (ServerLevel) p.level();
            if (SelfTest.active == null && lv.getNearestPlayer(p, SEE) == null) continue;
            try { step(lv, p, en.getValue()); } catch (Exception e) { if (tick % 200 == 0) AllayCompanions.LOG.error("Allay Companions: vulture", e); }
        }
    }

    /** find the birds near players (after a restart, or whose chunks just loaded); models without a bird go */
    void scan() {
        for (ServerLevel lv : c.serverRef().getAllLevels()) {
            for (ServerPlayer pl : lv.players()) {
                AABB box = pl.getBoundingBox().inflate(SEE, 256, SEE);
                for (Parrot p : lv.getEntitiesOfClass(Parrot.class, box, Vultures::isVulture)) state(p);
                for (Display.ItemDisplay d : lv.getEntitiesOfClass(Display.ItemDisplay.class, box, e -> e.entityTags().contains(BODY) && e.getVehicle() == null)) d.discard();
            }
        }
    }

    /** gorges near players: vultures where there were none yet; a gorge that lost them all gets a new pair after a while */
    void population() {
        for (Quest.Site s : c.quest.sites) {
            if (!s.ready) continue;
            ServerLevel lv = c.quest.level(s);
            if (lv == null || !loaded(lv, s)) continue;
            boolean near = false;
            for (ServerPlayer pl : lv.players()) if (Quest.flat2(pl.blockPosition(), s.center) < Quest.WAKE * Quest.WAKE) { near = true; break; }
            if (!near && SelfTest.active == null) continue;
            try { c.quest.tidy(lv, s); } catch (Exception e) { AllayCompanions.LOG.error("Allay Companions: gorge quest pieces", e); }
            if (!s.vultures) { spawn(lv, s); continue; }
            int n = count(lv, s);
            if (n > 0) { emptySince.remove(s.index); continue; }
            int since = emptySince.computeIfAbsent(s.index, k -> tick);
            if (tick - since < (c.cfg.devTools ? 600 : RESPAWN)) continue;   // testing (devTools): back in half a minute instead of twenty
            int top = top(lv, s);
            for (int b = 0; b < 2; b++) { Parrot p = bird(lv, s, new Vec3(s.center.getX() + b * 8 + .5, top, s.center.getZ() + .5), b * 180, false); if (p != null) enterThermal(lv, p, state(p)); }
            emptySince.remove(s.index);
        }
    }
    /** a count is only true when every chunk the birds of this gorge fly over has its animals loaded */
    static boolean loaded(ServerLevel lv, Quest.Site s) {
        for (BlockPos q : new BlockPos[]{s.center, s.nest})
            for (int dx = -64; dx <= 64; dx += 32) for (int dz = -64; dz <= 64; dz += 32)
                if (!lv.areEntitiesLoaded(ChunkPos.pack((q.getX() + dx) >> 4, (q.getZ() + dz) >> 4))) return false;
        return true;
    }
    int count(ServerLevel lv, Quest.Site s) {
        return lv.getEntitiesOfClass(Parrot.class, new AABB(s.center).inflate(300, 400, 300), e -> isVulture(e) && e.entityTags().contains(SITE + s.index)).size();
    }

    // ------------------------------------------------------------------ the brain

    void step(ServerLevel lv, Parrot p, V v) {
        if (!p.isInvisible()) p.setInvisible(true);          // the game doesn't save "invisible": after a restart the parrot would show
        if (tick % 100 == 0) {                                // birds from before keep the hitbox they had: bring it up to date
            var sc = p.getAttribute(Attributes.SCALE);
            float want = v.young ? YOUNG_SCALE : SCALE;
            if (sc != null && sc.getBaseValue() != want) sc.setBaseValue(want);
        }
        Quest.Site s = site(v.site);
        if (s == null) return;
        if (v.love > 0) { v.love--; if (tick % 10 == 0) lv.sendParticles(ParticleTypes.HEART, p.getX(), p.getY() + 1.2, p.getZ(), 1, 0.4, 0.3, 0.4, 0); }
        if (v.cooldown > 0) v.cooldown--;
        if (v.young) grow(lv, p, v, s);
        if (v.flee > 0) v.flee--;
        v.t--;
        switch (v.mode) {
            case SOAR -> soar(lv, p, v, s);
            case GLIDE -> glide(lv, p, v, s);
            case PERCH -> perched(lv, p, v, s);
            case TAKEOFF -> takeoff(lv, p, v, s);
            case FLARE -> flare(lv, p, v, s);
        }
        if (v.flap > 0) { v.flap--; int k = v.flap % 8; if (k >= 6 || k == 4) model(v, k == 6 ? "vulture_flap_up2" : "vulture_flap_up"); else if (k == 2) model(v, "vulture_flap_down"); else model(v, "vulture_flap_flat"); }
        else if (v.mode == Mode.SOAR || v.mode == Mode.GLIDE || v.mode == Mode.TAKEOFF) model(v, "vulture_glide");
        if (v.mode != Mode.PERCH) v.roll += (Mth.clamp(v.turn * 22f, -32f, 32f) - v.roll) * 0.15f;
        else v.roll *= 0.8f;
        show(lv, p, v);
    }

    void soar(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        if (v.flee > 0) { v.vy = 0.22f; v.spd = 0.5f; }
        else { v.vy = p.getY() < v.top ? 0.05f : 0f; v.spd = 0.30f; }
        // never too far from home: a lost bird glides back
        if (v.flee == 0 && Quest.flat2(p.blockPosition(), s.center) > 160 * 160) { goThermal(lv, p, v, s); return; }
        avoid(lv, p, v);
        ease(v);
        move(lv, p, v);
        if (v.t <= 0) decide(lv, p, v, s);
    }

    void decide(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        int r = rnd.nextInt(100);
        if (v.love > 0 && v.mate != null) { goNest(lv, p, v, s); return; }
        if (v.young) { goNest(lv, p, v, s); return; }
        if (p.getY() < v.top && r < 70) { keepSoaring(v); return; }
        if (r < 40) keepSoaring(v);
        else if (r < 80) goThermal(lv, p, v, s);
        else goPerch(lv, p, v, s);
    }

    void keepSoaring(V v) {
        v.t = 100 + rnd.nextInt(200);
        v.tturn = (0.55f + rnd.nextFloat() * 0.85f) * (v.ccw ? -1 : 1);
        if (rnd.nextInt(10) < 2) v.flap = 16;
    }

    void enterThermal(ServerLevel lv, Parrot p, V v) {
        v.mode = Mode.SOAR;
        Quest.Site s = site(v.site);
        double best = 1e18; v.top = p.getY() + 10;
        if (s != null) for (Vec3 th : thermals(lv, s)) { double d = th.distanceToSqr(p.position()); if (d < best) { best = d; v.top = th.y + rnd.nextInt(8); } }
        v.ccw = rnd.nextBoolean();
        releasePerch(v);
        keepSoaring(v);
    }

    void goThermal(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        List<Vec3> th = thermals(lv, s);
        Vec3 g = th.get(rnd.nextInt(th.size()));
        if (th.size() > 5 && rnd.nextInt(10) < 4) g = th.get(5);           // over the baby, more often than not
        v.goal = g; v.perchGoal = false; v.mode = Mode.GLIDE; v.t = 3000;
        releasePerch(v);
    }

    void goPerch(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        List<Vec3> pl = perches(lv, s);
        List<Integer> free = new ArrayList<>();
        for (int i = 0; i < pl.size(); i++) if (!taken(v, i)) free.add(i);
        if (free.isEmpty()) { keepSoaring(v); return; }
        v.perch = free.get(rnd.nextInt(free.size()));
        v.goal = pl.get(v.perch); v.perchGoal = true; v.mode = Mode.GLIDE; v.t = 3000;
    }
    void goNest(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        v.perch = -1;
        v.goal = perches(lv, s).get(0).add((rnd.nextDouble() - .5) * 3, 0, (rnd.nextDouble() - .5) * 3);
        v.goal = new Vec3(v.goal.x, lv.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(v.goal.x), Mth.floor(v.goal.z)), v.goal.z);
        v.perchGoal = true; v.mode = Mode.GLIDE; v.t = 3000;
    }
    boolean taken(V me, int i) {
        for (V o : birds.values()) if (o != me && o.site == me.site && o.perch == i && (o.mode == Mode.PERCH || o.mode == Mode.FLARE || (o.mode == Mode.GLIDE && o.perchGoal))) return true;
        return false;
    }
    void releasePerch(V v) { v.perch = -1; }

    void glide(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        Vec3 d = v.goal.subtract(p.position());
        double flat = Math.sqrt(d.x * d.x + d.z * d.z);
        float want = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float delta = Mth.wrapDegrees(want - v.yaw);
        v.tturn = Mth.clamp(delta / 15f, -2.5f, 2.5f);
        v.vy = (float) Mth.clamp(d.y * 0.04, -0.12, 0.06);
        if (v.vy > 0 && v.flap == 0) v.flap = 16;
        v.spd = v.vy < -0.08f ? 0.55f : 0.46f;
        if (flat > 12) avoid(lv, p, v);
        ease(v);
        move(lv, p, v);
        double d2 = v.goal.distanceToSqr(p.position());
        if (!v.perchGoal && d2 < 15 * 15) enterThermal(lv, p, v);
        else if (v.perchGoal && flat < 10 && d.y > -8 && d.y < 4) { v.mode = Mode.FLARE; v.t = 80; v.turn = 0; v.tturn = 0; model(v, "vulture_flare"); }
        else if (v.t <= 0) enterThermal(lv, p, v);
    }

    void flare(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        Vec3 d = v.goal.subtract(p.position());
        v.yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        v.turn = 0;
        if (d.length() < 0.4 || v.t <= 0) { land(lv, p, v); return; }
        Vec3 n = p.position().add(d.normalize().scale(Math.min(0.16, d.length())));
        p.snapTo(n.x, n.y, n.z, v.yaw, 0);
        p.setDeltaMovement(Vec3.ZERO);
        model(v, "vulture_flare");
    }

    void land(ServerLevel lv, Parrot p, V v) {
        p.snapTo(v.goal.x, v.goal.y, v.goal.z, v.yaw, 0);
        v.mode = Mode.PERCH; v.t = v.young ? 1200 + rnd.nextInt(2400) : 600 + rnd.nextInt(2400); v.roll = 0;
        model(v, "vulture_perch");
        if (v.love > 0 && v.mate != null) hatch(lv, p, v);
    }

    void perched(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        int r = rnd.nextInt(300);
        if (r == 0) v.yaw += 25; else if (r == 1) v.yaw -= 25;
        else if (r < 4) v.flap = 8;
        if (v.flap == 0) model(v, "vulture_perch");
        p.snapTo(p.getX(), p.getY(), p.getZ(), v.yaw, 0);
        if (v.t <= 0 && !(v.young && rnd.nextInt(3) > 0)) { v.mode = Mode.TAKEOFF; v.t = 60; v.yaw += 180; v.flap = 48; v.turn = 0; v.tturn = (rnd.nextFloat() - .5f) * 1.6f; releasePerch(v); }
        else if (v.t <= 0) v.t = 600;
    }

    void takeoff(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        v.vy = v.t > 44 ? -0.06f : 0.08f;
        if (v.young) v.vy += 0.04f;
        v.spd = 0.34f;
        if (v.t <= 50) avoid(lv, p, v);
        ease(v);
        move(lv, p, v);
        if (v.t <= 0) { if (v.young) goNest(lv, p, v, s); else enterThermal(lv, p, v); }
    }

    void ease(V v) { v.turn += Mth.clamp(v.tturn - v.turn, -0.06f, 0.06f); }

    /** look ahead for rock: climb, and turn away from the side that is closest */
    void avoid(ServerLevel lv, Parrot p, V v) {
        int blk = 0;
        if (solid(lv, p, v, 0, 0, 10) || solid(lv, p, v, 0, -1.5, 7)) blk = 1;
        if (solid(lv, p, v, 2, 0, 6) || solid(lv, p, v, -2, 0, 6) || solid(lv, p, v, 0, 0, 6)) blk = 2;
        if (solid(lv, p, v, 0, 0, 3)) blk = 3;
        boolean rev = v.turn > 0 ? (solid(lv, p, v, -4, 0, 3) || solid(lv, p, v, -7, 0, 2)) : v.turn < 0 && (solid(lv, p, v, 4, 0, 3) || solid(lv, p, v, 7, 0, 2));
        if (rev) { v.turn = -v.turn; v.tturn = -v.tturn; v.ccw = !v.ccw; }
        if (solid(lv, p, v, 0, -2, 2)) v.vy = Math.max(v.vy, 0.10f);
        if (solid(lv, p, v, 0, 0, 0)) { v.vy = 0.8f; return; }
        if (blk == 0) return;
        int side = 0;
        if (solid(lv, p, v, 7, 0, 5)) side++;
        if (solid(lv, p, v, 9, 0, 1)) side++;
        if (solid(lv, p, v, -7, 0, 5)) side--;
        if (solid(lv, p, v, -9, 0, 1)) side--;
        v.tturn = side > 0 ? 3f : side < 0 ? -3f : (v.turn >= 0 ? 3f : -3f);
        if (blk >= 2) v.turn = v.tturn;
        v.vy = Math.max(v.vy, 0.10f);
        if (blk == 3) v.spd = 0.18f;
        if (v.flap == 0 && blk >= 2) v.flap = 16;
    }
    /** a block at local ^left ^up ^forward from the bird (as in a command), solid = not air or plants */
    boolean solid(ServerLevel lv, Parrot p, V v, double left, double up, double fwd) {
        double r = Math.toRadians(v.yaw);
        double fx = -Math.sin(r), fz = Math.cos(r);              // forward
        double lx = fz, lz = -fx;                                 // left
        BlockPos q = BlockPos.containing(p.getX() + fx * fwd + lx * left, p.getY() + up, p.getZ() + fz * fwd + lz * left);
        if (!lv.isLoaded(q)) return false;
        BlockState st = lv.getBlockState(q);
        return !st.isAir() && !st.is(BlockTags.REPLACEABLE);
    }

    void move(ServerLevel lv, Parrot p, V v) {
        v.yaw += v.turn;
        double r = Math.toRadians(v.yaw);
        Vec3 dv = new Vec3(-Math.sin(r) * v.spd, v.vy, Math.cos(r) * v.spd);
        if (!lv.noCollision(p, p.getBoundingBox().move(dv))) dv = new Vec3(0, lv.noCollision(p, p.getBoundingBox().move(0, 0.3, 0)) ? 0.3 : 0, 0);
        p.snapTo(p.getX() + dv.x, p.getY() + dv.y, p.getZ() + dv.z, v.yaw, 0);
        p.setDeltaMovement(Vec3.ZERO);
    }

    void model(V v, String m) { v.model = m; }

    /** the model: its frame, its heading and its bank, sent only when they change */
    void show(ServerLevel lv, Parrot p, V v) {
        Display.ItemDisplay d = body(lv, p, v);
        if (d == null) return;
        ItemStack cur = ((ItemDisplayInvoker) d).acc$getItem();
        Identifier want = Identifier.fromNamespaceAndPath("allay_companions", v.model);
        if (!want.equals(cur.get(DataComponents.ITEM_MODEL))) { ItemStack s = cur.copy(); s.set(DataComponents.ITEM_MODEL, want); ((ItemDisplayInvoker) d).acc$item(s); }
        float sc = v.young ? 0.55f : 1f;
        if (tick % 2 != 0 && v.sentYaw != 999) return;
        if (Math.abs(Mth.wrapDegrees(v.yaw - v.sentYaw)) < 0.3f && Math.abs(v.roll - v.sentRoll) < 0.5f && v.sentScale == sc) return;
        v.sentYaw = v.yaw; v.sentRoll = v.roll; v.sentScale = sc;
        float h = (float) p.getBbHeight();
        Quaternionf q = new Quaternionf().rotationY((float) Math.toRadians(-v.yaw)).rotateZ((float) Math.toRadians(v.roll));
        DisplayInvoker di = (DisplayInvoker) d;
        di.acc$transformation(new Transformation(new Vector3f(0, -h * 0.5f, 0), q, new Vector3f(sc, sc, sc), null));
        di.acc$interpolation(2);
        di.acc$interpolationStart(0);
    }

    // ------------------------------------------------------------------ hurt, death, young

    /** hit: a cry and away, high up */
    void hurt(LivingEntity e, DamageSource src) {
        if (!isVulture(e) || !(e.level() instanceof ServerLevel lv)) return;
        V v = state((Parrot) e);
        lv.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.PARROT_HURT, SoundSource.NEUTRAL, 1.2f, 0.55f);
        Entity from = src.getEntity();
        if (from != null) v.yaw = (float) Math.toDegrees(Math.atan2(-(e.getX() - from.getX()), e.getZ() - from.getZ()));
        v.mode = Mode.SOAR; v.flee = 80; v.t = 120; v.flap = 48; v.turn = 0; v.tturn = (v.ccw ? -1 : 1) * 0.8f; v.top = e.getY() + 30;
        releasePerch(v);
    }

    /** dead: feathers come from the body itself; meat, and the model goes */
    void died(LivingEntity e) {
        if (!isVulture(e) || !(e.level() instanceof ServerLevel lv)) return;
        lv.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.PARROT_DEATH, SoundSource.NEUTRAL, 1.2f, 0.5f);
        for (Entity r : new ArrayList<>(e.getPassengers())) if (r.entityTags().contains(BODY)) r.discard();
        if (!e.entityTags().contains(YOUNG)) {
            ItemStack meat = meat(1 + rnd.nextInt(2));
            lv.addFreshEntity(new ItemEntity(lv, e.getX(), e.getY(), e.getZ(), meat));
        }
        birds.remove(e.getUUID());
    }

    static ItemStack meat(int n) {
        ItemStack s = new ItemStack(Items.CHICKEN, n);
        s.set(DataComponents.ITEM_NAME, Component.literal("Raw Vulture Meat"));
        net.minecraft.nbt.CompoundTag t = new net.minecraft.nbt.CompoundTag(); t.putBoolean("acv_meat", true);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(t));
        return s;
    }

    /** right-clicked: rotten flesh makes it ready for a young one; it can't be tamed, fed cookies or put on a lead */
    InteractionResult interact(Player pl, InteractionHand hand, Entity e) {
        if (!isVulture(e) || !(e.level() instanceof ServerLevel lv)) return InteractionResult.PASS;
        ItemStack held = pl.getItemInHand(hand);
        if (held.is(Items.NAME_TAG)) return InteractionResult.PASS;
        if (!held.is(Items.ROTTEN_FLESH)) return InteractionResult.FAIL;
        V v = state((Parrot) e);
        if (v.young || v.love > 0 || v.cooldown > 0) return InteractionResult.FAIL;
        if (!pl.getAbilities().instabuild) held.shrink(1);
        v.love = LOVE;
        lv.playSound(null, e.getX(), e.getY(), e.getZ(), SoundEvents.PARROT_EAT, SoundSource.NEUTRAL, 1f, 0.6f);
        lv.sendParticles(ParticleTypes.HEART, e.getX(), e.getY() + 1.2, e.getZ(), 5, 0.5, 0.3, 0.5, 0);
        pair(lv, (Parrot) e, v);
        return InteractionResult.SUCCESS;
    }

    /** two of one gorge in love: they fly to the nest together */
    void pair(ServerLevel lv, Parrot p, V v) {
        Quest.Site s = site(v.site);
        if (s == null || count(lv, s) >= MAX_PER_SITE) return;
        for (var en : birds.entrySet()) {
            V o = en.getValue();
            if (o == v || o.site != v.site || o.love <= 0 || o.mate != null || o.young) continue;
            if (!(lv.getEntity(en.getKey()) instanceof Parrot q) || q.distanceToSqr(p) > 128 * 128) continue;     // anywhere in the same gorge
            v.mate = en.getKey(); o.mate = p.getUUID();
            v.love = o.love = LOVE * 6;                    // time enough to glide down to the nest together
            goNest(lv, p, v, s); goNest(lv, q, o, s);
            return;
        }
    }

    /** the first of the pair to land on the nest lays; the young one appears beside it */
    void hatch(ServerLevel lv, Parrot p, V v) {
        Quest.Site s = site(v.site);
        V o = v.mate == null ? null : birds.get(v.mate);
        v.love = 0; v.mate = null; v.cooldown = 6000;
        if (o != null) { o.love = 0; o.mate = null; o.cooldown = 6000; }
        if (s == null || count(lv, s) >= MAX_PER_SITE) return;
        Parrot y = bird(lv, s, Vec3.atBottomCenterOf(s.nest).add(0, 0.2, 0), v.yaw + 40, true);   // the young one is in the nest, wherever the pair came down
        if (y == null) return;
        V yv = state(y); yv.mode = Mode.PERCH; yv.t = 2400; yv.goal = y.position(); model(yv, "vulture_perch");
        lv.sendParticles(ParticleTypes.HAPPY_VILLAGER, y.getX(), y.getY() + 0.5, y.getZ(), 8, 0.4, 0.3, 0.4, 0);
        lv.playSound(null, y.getX(), y.getY(), y.getZ(), SoundEvents.PARROT_AMBIENT, SoundSource.NEUTRAL, 1f, 1.8f);
    }

    /** a young one grows up in twenty minutes; until then it stays at the nest and only makes short flights */
    void grow(ServerLevel lv, Parrot p, V v, Quest.Site s) {
        v.age++;
        if (v.age < GROW) return;
        v.young = false;
        p.removeTag(YOUNG);
        var scale = p.getAttribute(Attributes.SCALE); if (scale != null) scale.setBaseValue(SCALE);
        var hp = p.getAttribute(Attributes.MAX_HEALTH); if (hp != null) hp.setBaseValue(HEALTH);
        p.setHealth(HEALTH);
    }

    /** on shutdown: nothing to do, the birds are saved with the world; their brains start again where they are */
    void clear() { birds.clear(); }
}
