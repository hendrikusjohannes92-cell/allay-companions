package nl.studiodrikus.allaycompanions;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.animal.allay.Allay;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Flight tricks while it has nothing to do: a 12 x 12 looping, a big spiral swirl up and around its player, a figure
 * eight, a swirl around them. It really flies them (through open air only: the whole path is checked first, and it
 * stops the moment something is in the way, it's needed, or its player walks off). The coloured body leans along the
 * path: upside down at the top of a looping, banked into every turn.
 */
public class Tricks {
    static final String[] KINDS = {"loop", "spiral", "eight", "swirl"};
    static final int[] TICKS = {90, 150, 100, 110};
    final Companions c;
    final Map<UUID, Run> runs = new HashMap<>();
    final Map<UUID, Long> nextAt = new HashMap<>();
    final Map<UUID, Vec3> stillSince = new HashMap<>();
    final Map<UUID, Long> stillAt = new HashMap<>();
    final RandomSource rnd = RandomSource.create();

    static final class Run {
        int kind, t, n; Vec3 start, owner; double hx, hz; boolean ai, gravity, asked;
        double[] orient;   // current lean for the rig (3x3 row-major)
    }

    Tricks(Companions c) { this.c = c; }

    public boolean active(Allay a) { return runs.containsKey(a.getUUID()); }
    public double[] orient(Allay a) { Run r = runs.get(a.getUUID()); return r == null ? null : r.orient; }

    /** Every tick for a following companion. idle: nothing else wants it (no fight, no errand, no drone flight). */
    void tick(ServerPlayer p, Allay a, boolean idle) {
        Run r = runs.get(a.getUUID());
        if (r != null) { step(p, a, r, idle); return; }
        // its player has to stand about still for 3 seconds, then now and then (every 8-20 s) a trick
        Vec3 here = p.position();
        Vec3 s = stillSince.get(p.getUUID());
        if (s == null || s.distanceTo(here) > 1.0) { stillSince.put(p.getUUID(), here); stillAt.put(p.getUUID(), c.tickCount()); return; }
        if (!idle || !(a.getMainHandItem().isEmpty() || Arms.isView(a.getMainHandItem())) || a.isDancing()) {
            if (c.cfg.devTools && c.tickCount() % 200 == 0) AllayCompanions.LOG.info("Allay Companions: flight trick waits: idle={} hand={} dancing={}", idle, a.getMainHandItem(), a.isDancing());
            return;
        }
        if (c.tickCount() - stillAt.getOrDefault(p.getUUID(), c.tickCount()) < 60) return;
        long next = nextAt.computeIfAbsent(a.getUUID(), k -> c.tickCount() + 160 + rnd.nextInt(240));
        if (c.tickCount() < next) return;
        nextAt.put(a.getUUID(), c.tickCount() + 160 + rnd.nextInt(240));
        if (a.distanceTo(p) > 7) return;
        start(p, a);
    }

    /** asked for by its player: right away, and listening to you or hovering by you doesn't cut it short */
    boolean startAsked(ServerPlayer p, Allay a) {
        start(p, a);
        Run r = runs.get(a.getUUID());
        if (r != null) r.asked = true;
        return r != null;
    }

    void start(ServerPlayer p, Allay a) {
        ServerLevel lv = (ServerLevel) a.level();
        Vec3 look = a.position().subtract(p.position()); look = new Vec3(look.x, 0, look.z);
        if (look.lengthSqr() < 0.01) look = new Vec3(0, 0, 1);
        look = look.normalize();
        int first = rnd.nextInt(KINDS.length);
        for (int i = 0; i < KINDS.length; i++) {            // a random trick that fits here; none fits: no trick
            int k = (first + i) % KINDS.length;
            for (int turn = 0; turn < 4; turn++) {           // try it facing a few ways
                double ang = turn * Math.PI / 2;
                double hx = look.z * Math.sin(ang) + look.x * Math.cos(ang), hz = look.z * Math.cos(ang) - look.x * Math.sin(ang);
                Run r = new Run(); r.kind = k; r.n = TICKS[k]; r.start = a.position(); r.owner = p.position(); r.hx = hx; r.hz = hz;
                if (clear(lv, r)) { begin(a, r); if (c.cfg.devTools) AllayCompanions.LOG.info("Allay Companions: flight trick {} at {}", k, a.blockPosition().toShortString()); return; }
            }
        }
        if (c.cfg.devTools) AllayCompanions.LOG.info("Allay Companions: flight trick: no room at {}", a.blockPosition().toShortString());
    }

    boolean clear(ServerLevel lv, Run r) {
        for (int i = 0; i <= r.n; i += 2) {
            Vec3 q = path(r, i / (double) r.n);
            if (!Travel.fitsAt(lv, q.x, q.y, q.z)) return false;
            if (!lv.isLoaded(net.minecraft.core.BlockPos.containing(q))) return false;
        }
        return true;
    }

    void begin(Allay a, Run r) {
        r.ai = a.isNoAi(); r.gravity = a.isNoGravity();
        a.setNoAi(true); a.setNoGravity(true);
        runs.put(a.getUUID(), r);
    }

    void step(ServerPlayer p, Allay a, Run r, boolean idle) {
        ServerLevel lv = (ServerLevel) a.level();
        boolean called = (!idle && !r.asked) || a.hurtTime > 0 || !(a.getMainHandItem().isEmpty() || Arms.isView(a.getMainHandItem())) || p.position().distanceTo(r.owner) > 4 || a.level() != p.level();
        r.t++;
        if (called || r.t > r.n) { stop(a, r, !called); return; }
        double t = r.t / (double) r.n;
        Vec3 q = path(r, t);
        if (!Travel.fitsAt(lv, q.x, q.y, q.z)) { stop(a, r, false); return; }
        double dt = 1.0 / r.n;
        Vec3 v = path(r, Math.min(1, t + dt)).subtract(path(r, Math.max(0, t - dt)));
        float yaw = v.horizontalDistanceSqr() > 1e-6 ? (float) Math.toDegrees(Math.atan2(-v.x, v.z)) : a.getYRot();
        a.setDeltaMovement(Vec3.ZERO);
        a.snapTo(q.x, q.y, q.z, yaw, 0); a.setYHeadRot(yaw); a.setYBodyRot(yaw);
        r.orient = lean(r, t);
    }

    void stop(Allay a, Run r, boolean done) {
        a.setNoAi(false); a.setNoGravity(r.gravity);   // its AI back; whatever needs it held (listening, staying, a fight) holds it again next tick
        runs.remove(a.getUUID());
    }

    void stopAll() {
        for (var lv : c.serverRef().getAllLevels())
            for (var e : new java.util.ArrayList<>(runs.entrySet()))
                if (lv.getEntity(e.getKey()) instanceof Allay a) stop(a, e.getValue(), false);
        runs.clear();
    }

    static double ease(double t) { t = Math.max(0, Math.min(1, t)); return t * t * (3 - 2 * t); }

    /** where it is at t in [0,1] */
    static Vec3 path(Run r, double t) {
        double hx = r.hx, hz = r.hz, sx = hz, sz = -hx;        // heading and its side
        double e = ease(t), th = 2 * Math.PI * e;
        Vec3 s = r.start;
        switch (KINDS[r.kind]) {
            case "loop" -> {                                   // 12 x 12 vertical looping
                double rr = 6, f = rr * Math.sin(th), up = rr * (1 - Math.cos(th)), side = 1.2 * Math.sin(th / 2);
                return new Vec3(s.x + hx * f + sx * side, s.y + up, s.z + hz * f + sz * side);
            }
            case "spiral" -> {                                 // wide circles up around its player, a tight swirl down
                Vec3 o = r.owner;
                double a0 = Math.atan2(s.z - o.z, s.x - o.x), r0 = Math.hypot(s.x - o.x, s.z - o.z);
                double a = a0 + 6 * Math.PI * e, k = Math.sin(Math.PI * e);
                double rad = r0 + (6.0 - r0) * Math.sin(Math.PI * Math.min(e * 1.6, 1.0)) * (1 - e);
                rad = Math.max(rad - 4.5 * Math.max(e - 0.55, 0) / 0.45 * k, 1.2);
                return new Vec3(o.x + rad * Math.cos(a), s.y + 8 * k, o.z + rad * Math.sin(a));
            }
            case "eight" -> {                                  // figure eight, 12 wide
                double x = 6 * Math.sin(th), z = 6 * Math.sin(th) * Math.cos(th), up = 1.5 * Math.pow(Math.sin(2 * th), 2);
                return new Vec3(s.x + sx * x + hx * z, s.y + up, s.z + sz * x + hz * z);
            }
            default -> {                                       // swirl around its player, rising and dipping, 1.5 rounds
                Vec3 o = r.owner.add(0, 1.8, 0);
                double a0 = Math.atan2(s.z - o.z, s.x - o.x), phi = a0 + 3 * Math.PI * e, k = Math.sin(Math.PI * e);
                double rad = 5.0 - 1.0 * k;
                double y = o.y + (s.y - o.y) * (1 - k) + 2.2 * Math.sin(2 * (phi - a0)) * k;
                return new Vec3(o.x + rad * Math.cos(phi), y, o.z + rad * Math.sin(phi));
            }
        }
    }

    /** body lean along the path: into the turns, upside down at the top of a looping (columns: side, up, forward) */
    static double[] lean(Run r, double t) {
        double dt = 0.004;
        Vec3 p0 = path(r, Math.max(t - dt, 0)), p1 = path(r, t), p2 = path(r, Math.min(t + dt, 1));
        Vec3 v = p2.subtract(p0);
        Vec3 f = v.lengthSqr() < 1e-9 ? new Vec3(r.hx, 0, r.hz) : v.normalize();
        Vec3 acc = p2.subtract(p1.scale(2)).add(p0);
        Vec3 ap = acc.subtract(f.scale(acc.dot(f)));
        Vec3 up = ap.scale(0.004 / (dt * dt)).add(0, 0.35, 0);
        up = up.subtract(f.scale(up.dot(f)));
        if (up.lengthSqr() < 1e-9) up = new Vec3(0, 1, 0).subtract(f.scale(f.y));
        up = up.normalize();
        Vec3 x = up.cross(f);
        return new double[]{x.x, up.x, f.x, x.y, up.y, f.y, x.z, up.z, f.z};
    }
}
