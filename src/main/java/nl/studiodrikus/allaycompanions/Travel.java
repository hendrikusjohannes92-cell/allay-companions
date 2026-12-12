package nl.studiodrikus.allaycompanions;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.nio.file.Files;
import java.util.*;

/**
 * How the companion gets around by itself:
 * - drone flight: hovers a few blocks beside/above the player like a camera drone, flies around blocks (3D A*),
 *   never through them; locked in somewhere (and not told to stay) it hops back to the player;
 * - doors: it opens a door, trapdoor or gate itself only if its player opened that one by hand just before, and closes it again;
 * - portals: when the player goes through a portal it flies to that portal and goes through after them;
 * - routes: overworld or through the Nether, whichever is faster (portals found via the game's portal index, and learned from use);
 * - errands: fetch things from the chest room, or bring things there, by the fastest route, and say when it is done and coming back.
 */
final class Travel {
    final Companions c;
    Travel(Companions c) { this.c = c; loadLinks(); }

    static final double CRUISE = 0.5, MID = 0.32, NEAR = 0.2;    // blocks per tick (10 / 6.4 / 4 blocks a second)
    double speed() { return Math.max(1, c.cfg.errandSpeed); }       // blocks per second while out of sight on an errand
    static final double PORTAL_COST = 10;                           // a portal hop counted as 10 blocks
    static final int DOOR_MEMORY_MS = 60_000;

    // ---------------------------------------------------------------- state
    static final class Drone {
        List<Vec3> path = new ArrayList<>();
        BlockPos planGoal; int replanIn, noPath, stuck, teleports; double best = 1e9; Vec3 hover; int hoverAge, focus;
        Vec3 forced; int forcedAge;                                  // guide: where to hover instead (ahead of the player)
        boolean openedDoor;
    }
    final Map<UUID, Drone> drones = new HashMap<>();
    final Map<UUID, Map<BlockPos, Long>> doorsUsed = new HashMap<>();
    final Map<BlockPos, Object[]> pipDoors = new HashMap<>();       // doors it opened: {ServerLevel, tick opened}
    final Map<UUID, Object[]> lastSeen = new HashMap<>();           // player: {dimension key, position}
    final Map<UUID, Long> lastStuckSay = new HashMap<>();
    int tick;

    record Chase(ServerLevel from, Vec3 portal, ServerLevel to, Vec3 arrive, int started) {}
    final Map<UUID, Chase> chases = new HashMap<>();
    final Set<UUID> reachedPortal = new HashSet<>();                // for the self-test: it really flew into the portal

    // ---------------------------------------------------------------- per tick
    /** Called every tick for every player, before anything else. */
    void tick(ServerPlayer p) {
        tick++;
        Object[] ls = lastSeen.get(p.getUUID());
        if (ls != null && ls[0] != p.level().dimension()) onChangedDimension(p, (ResourceKey<?>) ls[0], (Vec3) ls[1]);
        lastSeen.put(p.getUUID(), new Object[]{p.level().dimension(), p.position()});
        if (chases.containsKey(p.getUUID())) chaseTick(p);
        if (errands.containsKey(p.getUUID())) errandTick(p);
        Object[] pe = pending.get(p.getUUID());
        if (pe != null && !busy(p)) {
            Allay a = c.byId(c.pd(p));
            if (a != null && a.level() == p.level() && a.distanceTo(p) < 16) { pending.remove(p.getUUID()); startErrand(p, (String) pe[0], (String) pe[1], (int) pe[2]); }
            else if (tick - (int) pe[3] > 600) pending.remove(p.getUUID());
        }
        if (tick % 20 == 0) closeDoors();
    }

    boolean busy(ServerPlayer p) { return chases.containsKey(p.getUUID()) || (errands.containsKey(p.getUUID()) && errands.get(p.getUUID()).phase < 3); }

    /** Should the drone flight steer the companion now? */
    boolean droneWanted(ServerPlayer p, Allay a) {
        Companions.PlayerData d = c.pd(p);
        if (!d.bonded || "stay".equals(d.mode) || busy(p)) return false;
        if (c.hiding.containsKey(a.getUUID()) || c.planting.containsKey(p.getUUID())) return false;
        ItemStack h = a.getMainHandItem();
        if (!h.isEmpty() && !Companions.isPipBow(h)) return false;          // fetching nearby items the vanilla way
        return a.level() == p.level();
    }

    // ---------------------------------------------------------------- geometry
    static boolean fitsAt(ServerLevel lv, double x, double y, double z) {
        AABB box = allayBox(x, y, z).inflate(0.05);
        return lv.isLoaded(BlockPos.containing(x, y, z)) && lv.noCollision(box) && !lv.containsAnyLiquid(box);
    }
    static AABB allayBox(double x, double y, double z) { return new AABB(x - 0.175, y, z - 0.175, x + 0.175, y + 0.6, z + 0.175); }   // an allay is 0.35 x 0.6
    static Vec3 cellCenter(BlockPos q) { return new Vec3(q.getX() + 0.5, q.getY() + 0.15, q.getZ() + 0.5); }

    boolean doorAllowed(ServerPlayer p, ServerLevel lv, BlockPos q) {
        BlockState bs = lv.getBlockState(q);
        if (!isOpenable(bs) || bs.getValue(BlockStateProperties.OPEN)) return false;
        Map<BlockPos, Long> m = doorsUsed.get(p.getUUID());
        if (m == null) return false;
        Long t = m.get(doorKey(lv, q));
        return t != null && System.currentTimeMillis() - t < DOOR_MEMORY_MS;
    }
    static boolean isOpenable(BlockState bs) {
        return (bs.getBlock() instanceof DoorBlock || bs.getBlock() instanceof TrapDoorBlock || bs.getBlock() instanceof FenceGateBlock)
                && bs.hasProperty(BlockStateProperties.OPEN) && !bs.is(Blocks.IRON_DOOR) && !bs.is(Blocks.IRON_TRAPDOOR);
    }
    static BlockPos doorKey(ServerLevel lv, BlockPos q) {
        BlockState bs = lv.getBlockState(q);
        if (bs.getBlock() instanceof DoorBlock && bs.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER) return q.below().immutable();
        return q.immutable();
    }
    boolean passable(ServerPlayer p, ServerLevel lv, BlockPos q) {
        if (fitsAt(lv, q.getX() + 0.5, q.getY() + 0.15, q.getZ() + 0.5)) return true;
        return doorAllowed(p, lv, q) && !lv.containsAnyLiquid(new AABB(q));
    }
    /** Straight flight possible from a to b (sampled every 0.35 blocks)? */
    boolean clear(ServerPlayer p, ServerLevel lv, Vec3 a, Vec3 b) {
        double d = a.distanceTo(b); int n = Math.max(1, (int) Math.ceil(d / 0.35));
        for (int i = 1; i <= n; i++) {
            Vec3 v = a.lerp(b, (double) i / n);
            if (!fitsAt(lv, v.x, v.y, v.z) && !(doorAllowed(p, lv, BlockPos.containing(v.x, v.y + 0.3, v.z)))) return false;
        }
        return true;
    }

    /** 3D A* over cells where it fits (and doors its player just used). Up to 'budget' cells. */
    List<Vec3> astar(ServerPlayer p, ServerLevel lv, BlockPos from, BlockPos to, int budget) {
        record N(BlockPos pos, double g, double f) {}
        PriorityQueue<N> open = new PriorityQueue<>(Comparator.comparingDouble(N::f));
        Map<BlockPos, Double> gs = new HashMap<>(); Map<BlockPos, BlockPos> came = new HashMap<>();
        open.add(new N(from, 0, Math.sqrt(from.distSqr(to)))); gs.put(from, 0.0);
        int[][] dirs = {{1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {0, 1, 0}, {0, -1, 0}, {1, 0, 1}, {1, 0, -1}, {-1, 0, 1}, {-1, 0, -1}};
        BlockPos best = from; double bestH = Math.sqrt(from.distSqr(to));
        int n = 0;
        while (!open.isEmpty() && n++ < budget) {
            N cur = open.poll();
            if (cur.g() > gs.getOrDefault(cur.pos(), Double.MAX_VALUE)) continue;
            double h = Math.sqrt(cur.pos().distSqr(to));
            if (h < bestH) { bestH = h; best = cur.pos(); }
            if (cur.pos().equals(to) || h < 1.01) { best = cur.pos(); bestH = 0; break; }
            for (int[] d : dirs) {
                BlockPos t = cur.pos().offset(d[0], d[1], d[2]);
                if (!passable(p, lv, t)) continue;
                if (d[0] != 0 && d[2] != 0 && (!passable(p, lv, cur.pos().offset(d[0], 0, 0)) || !passable(p, lv, cur.pos().offset(0, 0, d[2])))) continue;   // no corner cutting
                double g = cur.g() + (d[0] != 0 && d[2] != 0 ? 1.414 : 1.0) + (d[1] < 0 ? 0.1 : 0);
                if (g < gs.getOrDefault(t, Double.MAX_VALUE)) { gs.put(t, g); came.put(t, cur.pos()); open.add(new N(t, g, g + Math.sqrt(t.distSqr(to)))); }
            }
        }
        if (bestH > 1.01) return null;               // no way there (within the budget)
        LinkedList<Vec3> out = new LinkedList<>();
        for (BlockPos k = best; k != null; k = came.get(k)) out.addFirst(cellCenter(k));
        out.removeFirst();
        return new ArrayList<>(out);
    }

    /** One tick of flying towards 'goal'. Returns true when there. */
    boolean navStep(ServerPlayer p, Allay a, Vec3 goal, Drone st, double speed) {
        ServerLevel lv = (ServerLevel) a.level();
        Vec3 pos = a.position();
        double dist = pos.distanceTo(goal);
        if (dist < 0.12) return true;
        Vec3 aim = goal;
        if (!clear(p, lv, pos, goal)) {
            BlockPos gc = BlockPos.containing(goal.x, goal.y + 0.3, goal.z);
            if (st.path.isEmpty() || --st.replanIn <= 0 || st.planGoal == null || st.planGoal.distManhattan(gc) > 1) {
                List<Vec3> path = astar(p, lv, BlockPos.containing(pos.x, pos.y + 0.3, pos.z), gc, 3000);
                st.replanIn = 15; st.planGoal = gc;
                if (path == null) { st.noPath++; st.path.clear(); return false; }
                st.noPath = 0; st.path = path;
            }
            while (st.path.size() > 1 && clear(p, lv, pos, st.path.get(1))) st.path.remove(0);   // string pulling: skip corners we can see past
            if (st.path.isEmpty()) return false;
            aim = st.path.get(0);
            if (pos.distanceTo(aim) < 0.25) { st.path.remove(0); if (st.path.isEmpty()) return false; aim = st.path.get(0); }
        } else { st.path.clear(); st.noPath = 0; }
        Vec3 dir = aim.subtract(pos);
        double len = dir.length();
        double step = Math.min(speed, len);
        Vec3 next = pos.add(dir.scale(step / Math.max(1e-6, len)));
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        if (!fitsAt(lv, next.x, next.y, next.z)) {
            if (openDoorsAround(p, lv, next)) return false;          // opened a door this tick: go next tick
            if (!Companions.flyStep(a, aim.x, aim.y, aim.z, step, yaw)) st.stuck += 3;
            return false;
        }
        a.snapTo(next.x, next.y, next.z, yaw, 0);
        a.setYHeadRot(yaw); a.setYBodyRot(yaw);
        return dist - step < 0.12;
    }

    // ---------------------------------------------------------------- drone flight
    /** Where a camera drone would hover: a little behind and to the side, above the player, in view. */
    Vec3 hoverPoint(ServerPlayer p, Allay a, Drone st) {
        ServerLevel lv = (ServerLevel) p.level();
        if (st.forced != null && st.forcedAge++ < 20) return st.forced;
        st.forced = null;
        // You look at it: it stops where it is, and the longer you keep looking, the closer it comes, until it hovers in front of you.
        Vec3 eye0 = p.getEyePosition(), toA = a.getEyePosition().subtract(eye0);
        double dA = toA.length();
        boolean looked = dA < 10 && toA.scale(1 / Math.max(1e-6, dA)).dot(p.getLookAngle()) > 0.97;
        st.focus = looked ? st.focus + 1 : Math.max(0, st.focus - 3);
        if (st.focus > 0) {
            if (st.hover == null) st.hover = a.position();
            if (st.focus > 15) {                                       // after a moment it drifts in, a little each tick
                Vec3 look = p.getLookAngle().multiply(1, 0, 1);
                look = look.lengthSqr() < 1e-4 ? new Vec3(0, 0, 1) : look.normalize();
                Vec3 front = new Vec3(p.getX() + look.x * 1.8, p.getEyeY() - 0.45, p.getZ() + look.z * 1.8);
                double k = Math.min(1, (st.focus - 15) / 60.0) * 0.08;
                Vec3 v = st.hover.add(front.subtract(st.hover).scale(k));
                if (fitsAt(lv, v.x, v.y, v.z)) st.hover = v;
            }
            st.hoverAge = 0;
            return st.hover;
        }
        // A spot in the world, not on the player's back: turning around must not swing the allay round with you. It keeps its spot
        // while you stay near it, and only picks a new one when you walk off, the spot gets blocked, or it hangs right in your view.
        if (st.hover != null && st.hover.distanceTo(p.position()) < 4.8 && st.hover.distanceTo(p.position()) > 1.0
                && fitsAt(lv, st.hover.x, st.hover.y, st.hover.z) && !inView(p, st.hover)) return st.hover;
        double yaw = Math.toRadians(p.getYRot());
        double fx = -Math.sin(yaw), fz = Math.cos(yaw), rx = -Math.cos(yaw), rz = -Math.sin(yaw);
        double[][] cand = {{1.6, 1.4, 1.8}, {-1.6, 1.4, 1.8}, {0, 2.2, 1.4}, {0, 0.6, 2.3}, {1.3, 0.3, 0.9}, {-1.3, 0.3, 0.9}, {0, 1.4, 0.7}, {0.9, -0.9, 0.7}, {-0.9, -0.9, 0.7}, {0, -1.2, 0.2}};
        Vec3 eye = p.getEyePosition();
        Vec3 best = null; double bd = 1e9; int bt = 9;                 // the best tier first (the high spots), then the one nearest to the allay
        for (int ci = 0; ci < cand.length; ci++) { double[] k = cand[ci]; int tier = ci < 4 ? 0 : ci < 7 ? 1 : 2;
            Vec3 v = new Vec3(p.getX() + rx * k[0] - fx * k[1], p.getY() + k[2], p.getZ() + rz * k[0] - fz * k[1]);
            if (!fitsAt(lv, v.x, v.y, v.z) || inView(p, v)) continue;
            if (lv.clip(new ClipContext(eye, v.add(0, 0.3, 0), ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p)).getType() != HitResult.Type.MISS) continue;
            double dd = v.distanceToSqr(a.position());
            if (tier < bt || (tier == bt && dd < bd)) { bt = tier; bd = dd; best = v; }
        }
        if (best != null) { st.hover = best; st.hoverAge = 0; return best; }
        st.hover = new Vec3(p.getX(), p.getY() + 1.1, p.getZ()); st.hoverAge = 0;     // tight spot: right by your head
        return st.hover;
    }

    /** Hanging in the middle of what you look at, close by: there it gets in the way of building and fighting. */
    static boolean inView(ServerPlayer p, Vec3 v) {
        Vec3 to = v.subtract(p.getEyePosition());
        double d = to.length();
        return d < 3.5 && to.scale(1 / Math.max(1e-6, d)).dot(p.getLookAngle()) > 0.88;   // within ~28 degrees of the crosshair
    }

    void droneTick(ServerPlayer p, Allay a) {
        Drone st = drones.computeIfAbsent(p.getUUID(), k -> new Drone());
        if (!a.isNoAi()) a.setNoAi(true);
        if (!a.isNoGravity()) a.setNoGravity(true);
        a.setDeltaMovement(Vec3.ZERO);
        Vec3 goal = hoverPoint(p, a, st);
        double dist = a.position().distanceTo(goal);
        if (dist > 64) { teleportNear(p, a, st, false); return; }
        double speed = dist > 12 ? CRUISE : dist > 4 ? MID : Math.max(0.05, Math.min(NEAR, dist * 0.25));
        boolean there = navStep(p, a, goal, st, speed);
        if (there || dist < 0.3) {
            // hovering: gentle bob, looking at the player like a camera
            double bob = Math.sin(tick * 0.08) * 0.08;
            ServerLevel lv = (ServerLevel) a.level();
            if (fitsAt(lv, goal.x, goal.y + bob, goal.z)) {
                Vec3 to = p.getEyePosition().subtract(a.position());
                float yaw = (float) Math.toDegrees(Math.atan2(-to.x, to.z));
                a.snapTo(goal.x, goal.y + bob, goal.z, yaw, 0); a.setYHeadRot(yaw); a.setYBodyRot(yaw);
            }
            st.stuck = 0; st.best = 1e9;
        } else {
            double pd = a.distanceTo(p);
            if (pd < st.best - 0.3) { st.best = pd; st.stuck = Math.max(0, st.stuck - 2); } else st.stuck++;
        }
        // locked in or stuck (and not told to stay): hop over to the player
        if (a.distanceTo(p) > 5 && (st.noPath > 40 || st.stuck > 100)) teleportNear(p, a, st, true);
    }

    void teleportNear(ServerPlayer p, Allay a, Drone st, boolean stuck) {
        ServerLevel lv = (ServerLevel) p.level();
        Vec3 h = hoverPoint(p, a, st);
        Companions.safeTp(a, h.x, h.y, h.z, p);
        st.path.clear(); st.noPath = 0; st.stuck = 0; st.best = 1e9; st.teleports++;
        c.run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~0.3 ~ 0.3 0.3 0.3 0.03 12");
        if (stuck && System.currentTimeMillis() - lastStuckSay.getOrDefault(p.getUUID(), 0L) > 60_000) {
            lastStuckSay.put(p.getUUID(), System.currentTimeMillis());
            c.note(p, "I was stuck, so I hopped over to you!");
        }
    }

    /** Guide: hover ahead of the player towards the destination instead of beside them. */
    void guideHover(ServerPlayer p, Vec3 v) {
        Drone st = drones.computeIfAbsent(p.getUUID(), k -> new Drone());
        st.forced = v; st.forcedAge = 0;
    }

    // ---------------------------------------------------------------- doors
    void onDoorUsed(ServerPlayer p, BlockPos pos) {
        ServerLevel lv = (ServerLevel) p.level();
        if (!isOpenable(lv.getBlockState(pos))) return;
        doorsUsed.computeIfAbsent(p.getUUID(), k -> new HashMap<>()).put(doorKey(lv, pos), System.currentTimeMillis());
    }
    /** Opens doors (that its player just used) in the way of the next step. */
    boolean openDoorsAround(ServerPlayer p, ServerLevel lv, Vec3 next) {
        boolean opened = false;
        AABB box = allayBox(next.x, next.y, next.z);
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (!doorAllowed(p, lv, q)) continue;
            BlockPos k = doorKey(lv, q);
            setOpen(lv, k, true);
            pipDoors.put(k, new Object[]{lv, tick, p.getUUID()});
            drones.computeIfAbsent(p.getUUID(), u -> new Drone()).openedDoor = true;
            opened = true;
        }
        return opened;
    }
    static void setOpen(ServerLevel lv, BlockPos k, boolean open) {
        BlockState bs = lv.getBlockState(k);
        if (!isOpenable(bs) || bs.getValue(BlockStateProperties.OPEN) == open) return;
        if (bs.getBlock() instanceof DoorBlock door) door.setOpen(null, lv, bs, k, open);
        else {
            lv.setBlock(k, bs.setValue(BlockStateProperties.OPEN, open), 10);
            lv.playSound(null, k, open ? net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_OPEN : net.minecraft.sounds.SoundEvents.WOODEN_TRAPDOOR_CLOSE, net.minecraft.sounds.SoundSource.BLOCKS, 1f, 1f);
        }
    }
    /** Closes the doors it opened, once it and its player are through. */
    void closeDoors() {
        pipDoors.entrySet().removeIf(e -> {
            ServerLevel lv = (ServerLevel) e.getValue()[0];
            int opened = (int) e.getValue()[1];
            if (tick - opened < 20) return false;
            ServerPlayer p = c.serverRef().getPlayerList().getPlayer((UUID) e.getValue()[2]);
            Allay a = p == null ? null : c.byId(c.pd(p));
            Vec3 door = Vec3.atCenterOf(e.getKey());
            boolean near = (a != null && a.level() == lv && a.position().distanceTo(door) < 2.2) || (p != null && p.level() == lv && p.position().distanceTo(door) < 1.6);
            if (near && tick - opened < 600) return false;
            setOpen(lv, e.getKey(), false);
            return true;
        });
    }

    // ---------------------------------------------------------------- portals
    static ServerLevel other(ServerLevel lv) {
        if (lv.dimension() == Level.OVERWORLD) return lv.getServer().getLevel(Level.NETHER);
        if (lv.dimension() == Level.NETHER) return lv.getServer().getLevel(Level.OVERWORLD);
        return null;
    }
    static boolean portalNear(ServerLevel lv, Vec3 v) {
        for (BlockPos q : BlockPos.betweenClosed(BlockPos.containing(v).offset(-1, -1, -1), BlockPos.containing(v).offset(1, 2, 1)))
            if (lv.getBlockState(q).is(Blocks.NETHER_PORTAL)) return true;
        return false;
    }

    void onChangedDimension(ServerPlayer p, ResourceKey<?> oldDim, Vec3 oldPos) {
        ServerLevel from = null;
        for (ServerLevel l : c.serverRef().getAllLevels()) if (l.dimension() == oldDim) from = l;
        ServerLevel to = (ServerLevel) p.level();
        if (from == null) return;
        boolean viaPortal = portalNear(from, oldPos) && portalNear(to, p.position());
        if (viaPortal) learn(from, BlockPos.containing(oldPos), to, p.blockPosition());
        // guiding to a place in another dimension: the next leg
        if (c.guideFinal.containsKey(p.getUUID())) c.continueGuide(p);
        Companions.PlayerData d = c.pd(p);
        Allay a = c.byId(d);
        if (a == null || "stay".equals(d.mode) || busy(p) || a.level() != from) return;
        if (viaPortal && a.position().distanceTo(oldPos) < 96) {
            chases.put(p.getUUID(), new Chase(from, oldPos, to, p.position(), tick));
            reachedPortal.remove(p.getUUID());
            c.note(p, "Wait for me, I'm coming through the portal!");
        }
    }

    void chaseTick(ServerPlayer p) {
        Chase ch = chases.get(p.getUUID());
        Allay a = c.byId(c.pd(p));
        if (a == null || a.level() == ch.to()) { chases.remove(p.getUUID()); return; }
        Drone st = drones.computeIfAbsent(p.getUUID(), k -> new Drone());
        a.setNoAi(true); a.setNoGravity(true);
        Vec3 target = ch.portal().add(0, 0.6, 0);
        boolean there = a.position().distanceTo(target) < 1.0 || navStep(p, a, target, st, CRUISE);
        if (there) reachedPortal.add(p.getUUID());
        if (there || tick - ch.started() > 300) {
            Vec3 arrive = p.level() == ch.to() ? p.position() : ch.arrive();
            Vec3 v = Companions.freeSpot(ch.to(), a, arrive.x + 0.8, arrive.y + 1.4, arrive.z + 0.8, p.level() == ch.to() ? p : null);
            c.run("execute at " + a.getStringUUID() + " run particle minecraft:portal ~ ~0.3 ~ 0.3 0.3 0.3 0.5 30");
            a.teleportTo(ch.to(), v.x, v.y, v.z, Set.of(), a.getYRot(), a.getXRot(), true);
            chases.remove(p.getUUID());
            drones.remove(p.getUUID());
        }
    }

    // learned portal pairs (from players going through them) + found via the game's portal index
    record Link(String dimA, BlockPos a, String dimB, BlockPos b) {}
    final List<Link> links = new ArrayList<>();
    static String dimName(ServerLevel lv) { return lv.dimension().identifier().toString(); }
    void learn(ServerLevel la, BlockPos a, ServerLevel lb, BlockPos b) {
        links.removeIf(l -> (l.dimA().equals(dimName(la)) && l.a().distManhattan(a) < 4) || (l.dimB().equals(dimName(la)) && l.b().distManhattan(a) < 4));
        links.add(new Link(dimName(la), a.immutable(), dimName(lb), b.immutable()));
        saveLinks();
    }
    void loadLinks() {
        try {
            var f = c.dirRef().resolve("portals.json");
            if (!Files.exists(f)) return;
            var arr = com.google.gson.JsonParser.parseString(Files.readString(f)).getAsJsonArray();
            for (var e : arr) {
                var o = e.getAsJsonObject();
                links.add(new Link(o.get("dimA").getAsString(), new BlockPos(o.get("ax").getAsInt(), o.get("ay").getAsInt(), o.get("az").getAsInt()),
                        o.get("dimB").getAsString(), new BlockPos(o.get("bx").getAsInt(), o.get("by").getAsInt(), o.get("bz").getAsInt())));
            }
        } catch (Exception e) { AllayCompanions.LOG.warn("Could not read portals.json", e); }
    }
    void saveLinks() {
        try {
            var arr = new com.google.gson.JsonArray();
            for (Link l : links) {
                var o = new com.google.gson.JsonObject();
                o.addProperty("dimA", l.dimA()); o.addProperty("ax", l.a().getX()); o.addProperty("ay", l.a().getY()); o.addProperty("az", l.a().getZ());
                o.addProperty("dimB", l.dimB()); o.addProperty("bx", l.b().getX()); o.addProperty("by", l.b().getY()); o.addProperty("bz", l.b().getZ());
                arr.add(o);
            }
            Files.writeString(c.dirRef().resolve("portals.json"), arr.toString());
        } catch (Exception e) { AllayCompanions.LOG.warn("Could not save portals.json", e); }
    }

    /** Portals in a square around a point at any height, nearest first (horizontally, then in height). */
    static List<BlockPos> portalsColumn(ServerLevel lv, BlockPos around, int radius) {
        List<BlockPos> out = new ArrayList<>();
        lv.getPoiManager().getInSquare(h -> h.is(PoiTypes.NETHER_PORTAL), around, radius, PoiManager.Occupancy.ANY)
                .map(r -> r.getPos())
                .sorted(Comparator.comparingDouble((BlockPos q) -> { double dx = q.getX() - around.getX(), dz = q.getZ() - around.getZ(); return dx * dx + dz * dz; })
                        .thenComparingInt(q -> Math.abs(q.getY() - around.getY())))
                .forEach(q -> { if (out.stream().noneMatch(o -> o.distManhattan(q) <= 4)) out.add(q.immutable()); });
        return out.size() > 8 ? out.subList(0, 8) : out;
    }

    /** Portals around a point (one per portal), using the game's own portal index (loads it from disk if needed). */
    static List<BlockPos> portals(ServerLevel lv, BlockPos around, int radius) {
        List<BlockPos> out = new ArrayList<>();
        lv.getPoiManager().getInRange(h -> h.is(PoiTypes.NETHER_PORTAL), around, radius, PoiManager.Occupancy.ANY)
                .map(r -> r.getPos())
                .sorted(Comparator.comparingDouble(q -> q.distSqr(around)))
                .forEach(q -> { if (out.stream().noneMatch(o -> o.distManhattan(q) <= 4)) out.add(q.immutable()); });
        return out.size() > 8 ? out.subList(0, 8) : out;
    }
    /** Where a portal comes out: a learned link if we have one, else the game's rule (nether /8 within 16, overworld x8 within 128). */
    BlockPos partner(ServerLevel lv, BlockPos portal) {
        ServerLevel o = other(lv);
        if (o == null) return null;
        for (Link l : links) {
            if (l.dimA().equals(dimName(lv)) && l.a().distManhattan(portal) <= 4 && l.dimB().equals(dimName(o))) return l.b();
            if (l.dimB().equals(dimName(lv)) && l.b().distManhattan(portal) <= 4 && l.dimA().equals(dimName(o))) return l.a();
        }
        boolean toNether = o.dimension() == Level.NETHER;
        BlockPos t = toNether ? new BlockPos(portal.getX() / 8, portal.getY(), portal.getZ() / 8) : new BlockPos(portal.getX() * 8, portal.getY(), portal.getZ() * 8);
        // like the game: search a square around that spot at every height (a portal high on a mountain still links to one at y 70)
        List<BlockPos> near = portalsColumn(o, t, toNether ? 16 : 128);
        return near.isEmpty() ? null : near.get(0);
    }

    record Leg(ServerLevel lv, Vec3 to, boolean portal) {}
    record Route(double cost, double direct, List<Leg> legs, boolean viaNether) {
        String how() { return viaNether ? "through the Nether" : "over land"; }
    }
    static double d(Vec3 a, Vec3 b) { return a.distanceTo(b); }
    static Vec3 v(BlockPos q) { return Vec3.atBottomCenterOf(q); }

    /** The fastest way from (fl, from) to (tl, to): straight, or through a portal pair in the other dimension. */
    Route plan(ServerLevel fl, Vec3 from, ServerLevel tl, Vec3 to) {
        double direct = fl == tl ? d(from, to) : Double.MAX_VALUE;
        Route best = fl == tl ? new Route(direct, direct, List.of(new Leg(tl, to, false)), false) : null;
        ServerLevel mid = other(fl);
        if (mid == null) return best;
        if (fl == tl) {                                   // e.g. overworld -> overworld, maybe faster through the Nether
            for (BlockPos a : portals(fl, BlockPos.containing(from), 128)) {
                BlockPos na = partner(fl, a); if (na == null) continue;
                for (BlockPos b : portals(tl, BlockPos.containing(to), 128)) {
                    BlockPos nb = partner(tl, b); if (nb == null) continue;
                    double cost = d(from, v(a)) + PORTAL_COST + d(v(na), v(nb)) + PORTAL_COST + d(v(b), to);
                    if (best == null || cost < best.cost())
                        best = new Route(cost, direct, List.of(new Leg(fl, v(a), true), new Leg(mid, v(nb), true), new Leg(tl, to, false)), true);
                }
            }
        } else if (tl == mid) {                           // to the other dimension: through the best portal
            for (BlockPos a : portals(fl, BlockPos.containing(from), 128)) {
                BlockPos na = partner(fl, a); if (na == null) continue;
                double cost = d(from, v(a)) + PORTAL_COST + d(v(na), to);
                if (best == null || cost < best.cost()) best = new Route(cost, direct, List.of(new Leg(fl, v(a), true), new Leg(tl, to, false)), tl.dimension() == Level.NETHER);
            }
        }
        if (best != null) AllayCompanions.LOG.info("Allay Companions: route {} -> {}: {} blocks{} (over land {}), legs {}", BlockPos.containing(from).toShortString(), BlockPos.containing(to).toShortString(),
                (int) best.cost(), best.viaNether() ? " through the Nether" : "", (int) best.direct(), best.legs().stream().map(l -> dimName(l.lv()) + "@" + BlockPos.containing(l.to()).toShortString()).toList());
        return best;
    }
    /** For the logs: which portals it sees around a point and where they come out. */
    String debugPortals(ServerLevel lv, Vec3 at) {
        StringBuilder b = new StringBuilder();
        for (BlockPos q : portals(lv, BlockPos.containing(at), 128)) b.append(q.toShortString()).append("->").append(partner(lv, q) == null ? "none" : partner(lv, q).toShortString()).append("; ");
        return b.toString();
    }

    // ---------------------------------------------------------------- errands (chest room)
    static final class Errand {
        String kind, what; int count;
        ServerLevel roomL; BlockPos room; String roomName;
        Route out; int phase, t0, leave; Vec3 start;
        Map<net.minecraft.world.item.Item, Integer> bring = new LinkedHashMap<>();
        String report = "";
        // hauling between two places
        ServerLevel fromL, toL; BlockPos fromP, toP, exact; String fromName, toName, label;
        net.minecraft.world.item.Item item; int leg, moved, trips; boolean srcEmpty;
    }
    static final int HAUL_TRIPS = 12;
    final Map<UUID, Errand> errands = new HashMap<>();
    final Map<UUID, Object[]> pending = new HashMap<>();

    /** The chest room: a saved place with "chest" (or kist/storage) in its name, the player's own first. */
    Object[] chestRoom(ServerPlayer p) {
        List<Companions.PlayerData> all = new ArrayList<>(); all.add(c.pd(p)); all.addAll(c.data.values());
        for (Companions.PlayerData d : all)
            for (var e : d.places.entrySet()) {
                String k = e.getKey().toLowerCase(Locale.ROOT);
                if (k.contains("chest") || k.contains("kist") || k.contains("storage") || k.contains("opslag")) {
                    String dim = d.placeDims.getOrDefault(e.getKey(), "minecraft:overworld");
                    ServerLevel lv = c.serverRef().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim)));
                    if (lv != null) return new Object[]{lv, new BlockPos(e.getValue()[0], e.getValue()[1], e.getValue()[2]), e.getKey()};
                }
            }
        return null;
    }

    void startErrand(ServerPlayer p, String kind, String what, int count) {
        Allay a = c.byId(c.pd(p));
        if ((a == null || a.level() != p.level()) && (chases.containsKey(p.getUUID()) || a != null)) {
            pending.put(p.getUUID(), new Object[]{kind, what, count, tick});            // still coming through a portal: start as soon as it's here
            c.say(p, "One moment, I'm just catching up with you. Then I'll go!");
            return;
        }
        if (a == null || a.level() != p.level()) {
            AllayCompanions.LOG.info("Allay Companions: errand refused, allay {} level {} player level {}", a == null ? "missing (" + c.pd(p).allay + ")" : a.blockPosition(),
                    a == null ? "-" : a.level().dimension().identifier(), p.level().dimension().identifier());
            c.say(p, "I need to be with you first!"); return;
        }
        if (errands.containsKey(p.getUUID())) { c.say(p, "I'm already on my way for you!"); return; }
        Object[] room = chestRoom(p);
        if (room == null) { c.say(p, "I don't know where the chest room is. Stand in it and say: this is the chest room."); return; }
        Errand e = new Errand();
        e.kind = kind; e.what = what; e.count = count; e.roomL = (ServerLevel) room[0]; e.room = (BlockPos) room[1]; e.roomName = (String) room[2];
        if (kind.equals("bring")) {
            int n = 0; SimpleContainer b = c.bag(p);
            for (int i = 0; i < b.getContainerSize(); i++) if (!b.getItem(i).isEmpty() && !Companions.keep(b.getItem(i))) n += b.getItem(i).getCount();
            if (n == 0) { c.say(p, "My bag is empty! Give me the things first (right-click me with them, or put them in my bag)."); return; }
        }
        e.out = plan((ServerLevel) p.level(), a.position(), e.roomL, Vec3.atCenterOf(e.room));
        if (e.out == null) { c.say(p, "I can't find a way to the " + e.roomName + " from here."); return; }
        if (c.cfg.errandMaxDistance > 0 && e.out.cost() > c.cfg.errandMaxDistance) {
            c.say(p, "That's too far for me: " + (int) e.out.cost() + " blocks, and my limit is " + c.cfg.errandMaxDistance + "."); return;
        }
        e.start = a.position(); e.t0 = tick; e.phase = 0;
        errands.put(p.getUUID(), e);
        int secs = (int) Math.ceil(e.out.cost() / speed());
        String route = e.out.viaNether() ? " through the Nether (" + (int) e.out.cost() + " blocks instead of " + (int) e.out.direct() + " over land)" : "";
        c.say(p, (kind.equals("fetch") ? "On my way to the " + e.roomName + " for " + (count > 0 ? count + " " : "") + what : "Taking my things to the " + e.roomName)
                + route + ". Back in about " + (secs * 2 + 3) + " seconds!");
    }

    void errandTick(ServerPlayer p) {
        Errand e = errands.get(p.getUUID());
        Allay a = c.byId(c.pd(p));
        switch (e.phase) {
            case 0 -> {                                   // fly off visibly towards the first leg, then out of sight
                if (a == null) { e.phase = 1; e.leave = tick; return; }
                Drone st = drones.computeIfAbsent(p.getUUID(), k -> new Drone());
                a.setNoAi(true); a.setNoGravity(true);
                Leg first = e.out.legs().get(0);
                boolean there = a.level() == first.lv() && navStep(p, a, first.to().add(0, first.portal() ? 0.6 : 1.5, 0), st, CRUISE);
                boolean gone = a.distanceTo(p) > 20 || there || tick - e.t0 > 80;
                if (gone) {
                    c.run("execute at " + a.getStringUUID() + " run particle minecraft:" + (first.portal() && there ? "portal" : "end_rod") + " ~ ~0.3 ~ 0.3 0.3 0.3 0.1 20");
                    a.discard();
                    e.phase = 1; e.leave = tick;
                }
            }
            case 1 -> {                                   // travelling there (out of sight, at flying speed along the route)
                if (tick - e.leave < e.out.cost() / speed() * 20) return;
                if (e.kind.equals("haul")) { if (haulStep(p, e)) return; }
                else arrive(p, e);
                Route back = plan(e.roomL, Vec3.atCenterOf(e.room), (ServerLevel) p.level(), p.position());
                if (back == null) back = new Route(e.out.cost(), e.out.cost(), e.out.legs(), e.out.viaNether());
                e.out = back; e.leave = tick; e.phase = 2;
                int secs = (int) Math.ceil(back.cost() / speed());
                c.say(p, e.report + " Coming back now" + (back.viaNether() ? " through the Nether" : "") + ", about " + secs + " seconds!");
            }
            case 2 -> {                                   // travelling back
                if (tick - e.leave < e.out.cost() / speed() * 20) return;
                comeBack(p, e);
                e.phase = 3; e.t0 = tick;
            }
            case 3 -> {                                   // flying in to the player, then handing it over
                if (a == null) { if (tick - e.t0 > 40) { c.spawn(p); } return; }
                if (a.distanceTo(p) < 3.5 || tick - e.t0 > 400) deliver(p, e);
            }
        }
    }

    /** At the chest room: take what was asked for, or sort the bag into the chests by their signs. */
    void arrive(ServerPlayer p, Errand e) {
        ServerLevel lv = e.roomL;
        for (int cx = (e.room.getX() - Companions.ROOM_R) >> 4; cx <= (e.room.getX() + Companions.ROOM_R) >> 4; cx++)
            for (int cz = (e.room.getZ() - Companions.ROOM_R) >> 4; cz <= (e.room.getZ() + Companions.ROOM_R) >> 4; cz++) lv.getChunk(cx, cz);   // load it (it is far away)
        List<Companions.Labeled> room = Companions.chestRoom(lv, e.room);
        SimpleContainer bag = c.bag(p);
        if (e.kind.equals("fetch")) {
            int want = e.count > 0 ? e.count : 64, got = 0;
            Map<String, Integer> from = new LinkedHashMap<>();
            // the signed chests first, each followed by the hoppers and chests under it (where it overflows to), then any other container
            List<BlockPos> chests = new ArrayList<>(); Map<BlockPos, String> labelOf = new HashMap<>();
            for (Companions.Labeled l : room)
                for (BlockPos q : Companions.chain(lv, l.pos())) if (!chests.contains(q)) { chests.add(q); labelOf.putIfAbsent(q, l.label()); }
            for (BlockPos q : BlockPos.betweenClosed(e.room.offset(-Companions.ROOM_R, -4, -Companions.ROOM_R), e.room.offset(Companions.ROOM_R, 5, Companions.ROOM_R)))
                if (lv.getBlockEntity(q) instanceof net.minecraft.world.Container && !chests.contains(q)) chests.add(q.immutable());
            for (BlockPos q : new ArrayList<>(chests)) for (BlockPos k : Companions.chain(lv, q)) if (!chests.contains(k)) { chests.add(k); labelOf.putIfAbsent(k, labelOf.get(q)); }
            // best matching item kind first (exact name beats "contains")
            net.minecraft.world.item.Item pick = null; double ps = 44;
            for (BlockPos q : chests) if (lv.getBlockEntity(q) instanceof net.minecraft.world.Container ch)
                for (int i = 0; i < ch.getContainerSize(); i++) {
                    ItemStack st = ch.getItem(i);
                    if (st.isEmpty()) continue;
                    double s = Companions.signScore(e.what, st);
                    if (s > ps) { ps = s; pick = st.getItem(); }
                }
            if (pick != null)
                for (BlockPos q : chests) if (got < want && lv.getBlockEntity(q) instanceof net.minecraft.world.Container ch) {
                    for (int i = 0; i < ch.getContainerSize() && got < want; i++) {
                        ItemStack st = ch.getItem(i);
                        if (!st.is(pick)) continue;
                        int take = Math.min(want - got, st.getCount());
                        ItemStack moved = st.split(take);
                        ItemStack rest = bag.addItem(moved);
                        if (!rest.isEmpty()) { st.grow(rest.getCount()); take -= rest.getCount(); }
                        got += take;
                        String lab = labelOf.getOrDefault(q, "a chest");
                        if (take > 0) from.merge(lab, take, Integer::sum);
                    }
                    ch.setChanged();
                }
            if (got > 0) {
                e.bring.put(pick, got);
                String name = new ItemStack(pick).getHoverName().getString().toLowerCase(Locale.ROOT);
                StringBuilder f = new StringBuilder();
                from.forEach((k, n) -> f.append(f.length() > 0 ? ", " : "").append("\"").append(cap(k)).append("\""));
                e.report = "Got it: " + got + " " + name + " from the " + f + " chest" + (from.size() > 1 ? "s" : "") + (got < want ? " (that was all there was)" : "") + ".";
            } else e.report = "I looked everywhere in the " + e.roomName + ", but there's no " + e.what + ".";
        } else {
            int moved = 0; Map<String, Integer> where = new LinkedHashMap<>(); int left = 0;
            for (int i = 0; i < bag.getContainerSize(); i++) {
                ItemStack st = bag.getItem(i);
                if (st.isEmpty() || Companions.keep(st)) continue;
                BlockPos t = Companions.target(lv, room, st);
                if (t == null || !(lv.getBlockEntity(t) instanceof net.minecraft.world.Container ch)) { left += st.getCount(); continue; }
                int before = st.getCount();
                ItemStack rest = Companions.insert(ch, st.copy());
                bag.setItem(i, rest); ch.setChanged();
                int n = before - rest.getCount(); moved += n; left += rest.getCount();
                String lab = room.stream().filter(l -> l.pos().equals(t)).map(Companions.Labeled::label).findFirst().orElse("?");
                if (n > 0) where.merge(cap(lab), n, Integer::sum);
            }
            StringBuilder w = new StringBuilder();
            where.forEach((k, n) -> { if (w.length() < 160) w.append(w.length() > 0 ? ", " : "").append(n).append(" in ").append(k); });
            e.report = moved > 0 ? "Done! I put " + moved + " items in the " + e.roomName + " (" + w + ")." + (left > 0 ? " " + left + " had no fitting chest, I kept those." : "")
                    : "I couldn't find a fitting chest for my things in the " + e.roomName + ".";
        }
        c.saveData();
    }
    static String cap(String s) {
        StringBuilder b = new StringBuilder();
        for (String w : s.split(" ")) if (!w.isEmpty()) b.append(b.length() > 0 ? " " : "").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        return b.toString();
    }


    // ---------------------------------------------------------------- hauling: from one place's chests to another's, trip after trip
    static String itemName(net.minecraft.world.item.Item it) { return it == null ? "things" : new ItemStack(it).getHoverName().getString().toLowerCase(Locale.ROOT); }

    void startHaul(ServerPlayer p, String what, Object[] from, Object[] to, BlockPos exact, String label) {
        Allay a = c.byId(c.pd(p));
        if (a == null || a.level() != p.level()) { c.say(p, "I need to be with you first!"); return; }
        if (errands.containsKey(p.getUUID())) { c.say(p, "I'm already on my way for you!"); return; }
        Errand e = new Errand();
        e.kind = "haul"; e.what = what; e.label = label;
        e.fromL = (ServerLevel) from[0]; e.fromP = (BlockPos) from[1]; e.fromName = (String) from[2];
        if (to != null) { e.toL = (ServerLevel) to[0]; e.toP = (BlockPos) to[1]; e.toName = (String) to[2]; }
        else { e.toL = (ServerLevel) p.level(); e.toP = exact; e.toName = "chest here"; }
        e.exact = exact;
        if (e.toP == null) { c.say(p, "Which chest? Stand next to it, or tell me the place."); return; }
        e.out = plan((ServerLevel) p.level(), a.position(), e.fromL, Vec3.atCenterOf(e.fromP));
        if (e.out == null) { c.say(p, "I can't find a way to the " + e.fromName + " from here."); return; }
        Route between = plan(e.fromL, Vec3.atCenterOf(e.fromP), e.toL, Vec3.atCenterOf(e.toP));
        if (between == null) { c.say(p, "I can't find a way from the " + e.fromName + " to the " + e.toName + "."); return; }
        if (c.cfg.errandMaxDistance > 0 && Math.max(e.out.cost(), between.cost()) > c.cfg.errandMaxDistance) {
            c.say(p, "That's too far for me: " + (int) Math.max(e.out.cost(), between.cost()) + " blocks, and my limit is " + c.cfg.errandMaxDistance + "."); return;
        }
        e.roomL = e.fromL; e.room = e.fromP; e.roomName = e.fromName; e.leg = 0;
        e.start = a.position(); e.t0 = tick; e.phase = 0;
        errands.put(p.getUUID(), e);
        c.say(p, "On it! I'll carry " + what + " from the " + e.fromName + " to the " + (to != null ? (label != null ? label + " chest in the " : "") + e.toName : "chest here")
                + ", trip after trip, until it's all there" + (between.viaNether() ? " (through the Nether, " + (int) between.cost() + " blocks a trip)" : " (" + (int) between.cost() + " blocks a trip)") + ".");
    }

    static void load(ServerLevel lv, BlockPos at, int r) {
        for (int cx = (at.getX() - r) >> 4; cx <= (at.getX() + r) >> 4; cx++) for (int cz = (at.getZ() - r) >> 4; cz <= (at.getZ() + r) >> 4; cz++) lv.getChunk(cx, cz);
    }
    static boolean storage(ServerLevel lv, BlockPos q) {
        BlockState bs = lv.getBlockState(q);
        return bs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock || bs.is(Blocks.BARREL);
    }
    /** All containers at the source (chests, barrels and the hoppers of a farm), the nearest first. */
    static List<BlockPos> sources(ServerLevel lv, BlockPos at) {
        List<BlockPos> out = new ArrayList<>();
        for (BlockPos q : BlockPos.betweenClosed(at.offset(-Companions.ROOM_R, -4, -Companions.ROOM_R), at.offset(Companions.ROOM_R, 5, Companions.ROOM_R)))
            if (lv.getBlockEntity(q) instanceof net.minecraft.world.Container && !(lv.getBlockEntity(q) instanceof net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity)
                    && !(lv.getBlockEntity(q) instanceof net.minecraft.world.level.block.entity.BrewingStandBlockEntity)) out.add(q.immutable());
        out.sort(Comparator.comparingDouble(q -> q.distSqr(at)));
        return out;
    }
    /** Where it goes at the destination: the chest the player pointed at, a chest whose sign fits, one that already holds it, the nearest one with room. */
    BlockPos haulTarget(Errand e, ItemStack st) {
        ServerLevel lv = e.toL;
        if (e.exact != null) {
            if (Companions.hasRoom(lv, e.exact, st)) return e.exact;
            BlockState bs = lv.getBlockState(e.exact);
            if (bs.getBlock() instanceof net.minecraft.world.level.block.ChestBlock && bs.getValue(net.minecraft.world.level.block.ChestBlock.TYPE) != net.minecraft.world.level.block.state.properties.ChestType.SINGLE) {
                BlockPos o = e.exact.relative(net.minecraft.world.level.block.ChestBlock.getConnectedDirection(bs));
                if (Companions.hasRoom(lv, o, st)) return o;
            }
            return null;
        }
        List<Companions.Labeled> room = Companions.chestRoom(lv, e.toP);
        BlockPos sp = Companions.specific(lv, room, st);
        if (sp != null && sp.distSqr(e.toP) < 24 * 24) return sp;
        BlockPos best = null; double bd = 1e9;
        for (BlockPos q : BlockPos.betweenClosed(e.toP.offset(-10, -4, -10), e.toP.offset(10, 4, 10))) {
            if (!storage(lv, q) || !(lv.getBlockEntity(q) instanceof net.minecraft.world.Container ch) || !Companions.hasRoom(lv, q, st)) continue;
            boolean has = false;
            for (int i = 0; i < ch.getContainerSize() && !has; i++) has = ch.getItem(i).is(st.getItem());
            if (has && q.distSqr(e.toP) < bd) { bd = q.distSqr(e.toP); best = q.immutable(); }
        }
        if (best != null) return best;
        for (BlockPos q : BlockPos.betweenClosed(e.toP.offset(-6, -3, -6), e.toP.offset(6, 3, 6)))
            if (storage(lv, q) && Companions.hasRoom(lv, q, st) && q.distSqr(e.toP) < bd) { bd = q.distSqr(e.toP); best = q.immutable(); }
        return best;
    }

    /** Arrived at one end of a haul. True: off on the next leg. False: done, coming back to the player (e.report says why). */
    boolean haulStep(ServerPlayer p, Errand e) {
        SimpleContainer bag = c.bag(p);
        if (e.leg == 0) {                                          // at the source: fill the bag with it
            load(e.fromL, e.fromP, Companions.ROOM_R);
            List<BlockPos> src = sources(e.fromL, e.fromP);
            if (e.item == null) {
                double ps = 44;
                for (BlockPos q : src) if (e.fromL.getBlockEntity(q) instanceof net.minecraft.world.Container ch)
                    for (int i = 0; i < ch.getContainerSize(); i++) {
                        ItemStack st = ch.getItem(i);
                        if (st.isEmpty()) continue;
                        double sc = Companions.signScore(e.what, st);
                        if (sc > ps) { ps = sc; e.item = st.getItem(); }
                    }
                if (e.item == null) { e.report = "I looked in every chest at the " + e.fromName + ", but there's no " + e.what + "."; c.saveData(); return false; }
            }
            int took = 0; boolean full = false;
            for (BlockPos q : src) {
                if (full || !(e.fromL.getBlockEntity(q) instanceof net.minecraft.world.Container ch)) continue;
                for (int i = 0; i < ch.getContainerSize() && !full; i++) {
                    ItemStack st = ch.getItem(i);
                    if (!st.is(e.item)) continue;
                    int before = st.getCount();
                    ItemStack rest = bag.addItem(st.copy());
                    ch.setItem(i, rest); took += before - rest.getCount();
                    if (!rest.isEmpty()) full = true;
                }
                ch.setChanged();
            }
            e.srcEmpty = !full;
            if (took == 0) {
                e.report = e.moved > 0 ? "The " + e.fromName + " is empty now: I brought " + e.moved + " " + itemName(e.item) + " to the " + e.toName + " in " + e.trips + " trip" + (e.trips == 1 ? "" : "s") + "."
                        : bagFull(bag) ? "My bag is too full to carry anything. Empty it first (\"put your things in the chest room\")." : "There's no " + itemName(e.item) + " left at the " + e.fromName + ".";
                c.saveData(); return false;
            }
            Route r = plan(e.fromL, Vec3.atCenterOf(e.fromP), e.toL, Vec3.atCenterOf(e.toP));
            if (r == null) { e.report = "I got " + took + " " + itemName(e.item) + " but can't find a way to the " + e.toName + "."; c.saveData(); return false; }
            e.out = r; e.leave = tick; e.leg = 1; e.roomL = e.toL; e.room = e.toP; e.roomName = e.toName;
            c.saveData(); return true;
        }
        // at the destination: put it in
        load(e.toL, e.toP, 12);
        int put = 0; boolean noRoom = false;
        for (int i = 0; i < bag.getContainerSize(); i++) {
            ItemStack st = bag.getItem(i);
            if (!st.is(e.item)) continue;
            while (!st.isEmpty()) {
                BlockPos t = haulTarget(e, st);
                if (t == null || !(e.toL.getBlockEntity(t) instanceof net.minecraft.world.Container ch)) { noRoom = true; break; }
                int before = st.getCount();
                st = Companions.insert(ch, st); ch.setChanged();
                put += before - st.getCount();
                if (before == st.getCount()) { noRoom = true; break; }
            }
            bag.setItem(i, st);
            if (noRoom) break;
        }
        e.moved += put; e.trips++;
        String nm = itemName(e.item);
        if (noRoom) { e.report = "The chest" + (e.exact == null ? "s" : "") + " at the " + e.toName + " are full! I brought " + e.moved + " " + nm + " in " + e.trips + " trip" + (e.trips == 1 ? "" : "s") + "; the rest is in my bag."; c.saveData(); return false; }
        if (e.srcEmpty) { e.report = "Done! I brought all " + e.moved + " " + nm + " from the " + e.fromName + " to the " + e.toName + " in " + e.trips + " trip" + (e.trips == 1 ? "" : "s") + "."; c.saveData(); return false; }
        if (e.trips >= HAUL_TRIPS) { e.report = "That's " + e.trips + " trips and " + e.moved + " " + nm + " in the " + e.toName + ". There's more at the " + e.fromName + ": ask me again for another round!"; c.saveData(); return false; }
        c.note(p, "Trip " + e.trips + ": " + e.moved + " " + nm + " in the " + e.toName + " so far. Going back for more!");
        Route r = plan(e.toL, Vec3.atCenterOf(e.toP), e.fromL, Vec3.atCenterOf(e.fromP));
        if (r == null) { e.report = "I brought " + e.moved + " " + nm + ", but can't find the way back to the " + e.fromName + "."; c.saveData(); return false; }
        e.out = r; e.leave = tick; e.leg = 0; e.roomL = e.fromL; e.room = e.fromP; e.roomName = e.fromName;
        c.saveData(); return true;
    }
    static boolean bagFull(SimpleContainer b) { for (int i = 0; i < b.getContainerSize(); i++) if (b.getItem(i).isEmpty()) return false; return true; }

    /** Back near the player: it appears a bit away along the route and flies in. */
    void comeBack(ServerPlayer p, Errand e) {
        ServerLevel lv = (ServerLevel) p.level();
        Vec3 dir = e.start.subtract(p.position());
        Leg last = e.out.legs().get(Math.max(0, e.out.legs().size() - 2));
        if (e.out.legs().size() > 1 && last.lv() == lv) dir = last.to().subtract(p.position());
        Vec3 flat = new Vec3(dir.x, 0, dir.z);
        flat = flat.length() < 0.1 ? new Vec3(1, 0, 0) : flat.normalize();
        Vec3 at = p.position().add(flat.scale(Math.min(14, Math.max(4, dir.length())))).add(0, 2, 0);
        Vec3 spot = null;
        for (double k = 1.0; k >= 0; k -= 0.25) {
            Vec3 t = p.position().add(0, 1.6, 0).lerp(at, k);
            if (fitsAt(lv, t.x, t.y, t.z)) { spot = t; break; }
        }
        if (spot == null) spot = new Vec3(p.getX(), p.getY() + 1.1, p.getZ());
        c.spawnAt(p, lv, spot);
        Allay a = c.byId(c.pd(p));
        if (a != null) c.run("execute at " + a.getStringUUID() + " run particle minecraft:end_rod ~ ~0.3 ~ 0.4 0.4 0.4 0.03 20");
    }

    void deliver(ServerPlayer p, Errand e) {
        errands.remove(p.getUUID());
        if (e.kind.equals("fetch") && !e.bring.isEmpty()) {
            SimpleContainer bag = c.bag(p); StringBuilder s = new StringBuilder();
            for (var b : e.bring.entrySet()) {
                int need = b.getValue(), gave = 0;
                for (int i = 0; i < bag.getContainerSize() && gave < need; i++) {
                    ItemStack st = bag.getItem(i);
                    if (!st.is(b.getKey())) continue;
                    ItemStack give = st.split(Math.min(need - gave, st.getCount()));
                    gave += give.getCount();
                    Companions.handTo(p, give);
                }
                s.append(gave).append(" ").append(new ItemStack(b.getKey()).getHoverName().getString().toLowerCase(Locale.ROOT));
            }
            c.say(p, "Here you go: " + s + "!");
        } else c.say(p, "I'm back!");
    }
}
