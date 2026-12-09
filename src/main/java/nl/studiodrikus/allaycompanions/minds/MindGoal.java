package nl.studiodrikus.allaycompanions.minds;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

/**
 * The one goal the minds add to a mob, at the highest priority. It only runs while the mind has a movement order
 * (reposition, flank, keep range, flee, search...). When the order is "engage" or "vanilla" it stays out of the way,
 * so the mob's own attack goals (melee, bow, potions) do the fighting exactly as in the game.
 */
public final class MindGoal extends Goal {
    final Mob mob; final Minds minds;
    int repath;
    Vec3 pathedTo;

    public MindGoal(Mob mob, Minds minds) {
        this.mob = mob; this.minds = minds;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    Minds.Order order() {
        Minds.Mind m = minds.mind(mob);
        return m == null ? null : m.order;
    }

    @Override public boolean canUse() {
        Minds.Order o = order();
        return o != null && o.moves() && !o.expired(minds.now());
    }
    @Override public boolean canContinueToUse() { return canUse(); }
    @Override public boolean requiresUpdateEveryTick() { return true; }
    @Override public void start() { repath = 0; pathedTo = null; }
    @Override public void stop() { mob.getNavigation().stop(); pathedTo = null; }

    @Override public void tick() {
        Minds.Order o = order();
        if (o == null) return;
        LivingEntity look = o.lookAt;
        if (look != null && look.isAlive()) mob.getLookControl().setLookAt(look, 30f, 30f);
        if (o.kind == Minds.Order.Kind.HOLD) { mob.getNavigation().stop(); return; }
        if (o.pos == null) return;
        if (mob instanceof net.minecraft.world.entity.monster.cubemob.Slime && mob.getMoveControl() instanceof nl.studiodrikus.allaycompanions.mixin.CubeMoveInvoker cube) {   // slimes hop: point them the right way
            cube.allayCompanions$setDirection((float) Math.toDegrees(Math.atan2(-(o.pos.x - mob.getX()), o.pos.z - mob.getZ())), true);
            cube.allayCompanions$setWantedMovement(1.0);
            return;
        }
        if (Minds.flier(mob)) {                                    // fliers steer straight through the air
            mob.getMoveControl().setWantedPosition(o.pos.x, o.pos.y, o.pos.z, o.speed);
            if (mob instanceof net.minecraft.world.entity.monster.Blaze && o.pos.y > mob.getY() + 0.5) {     // a blaze rises on its own heat
                var dm = mob.getDeltaMovement();
                mob.setDeltaMovement(dm.x, Math.max(dm.y, 0.15), dm.z);
            }
            return;
        }
        // a new path when the goal moved, the path ran out, or every second (the target walks around)
        if (--repath <= 0 || pathedTo == null || pathedTo.distanceToSqr(o.pos) > 2.25 || mob.getNavigation().isDone()) {
            repath = 20;
            pathedTo = o.pos;
            if (mob.position().distanceToSqr(o.pos) > 1.0) mob.getNavigation().moveTo(o.pos.x, o.pos.y, o.pos.z, o.speed);
            else mob.getNavigation().stop();
        }
    }
}
