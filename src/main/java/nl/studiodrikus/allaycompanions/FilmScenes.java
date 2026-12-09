package nl.studiodrikus.allaycompanions;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Scenes for the showcase film (test server only; started by the film client with /allaycompanions film ...).
 * A "Hero" (a fake player the mobs hunt, with Resistance so it never dies) and a mannequin that shows where the hero
 * stands, because fake players are invisible to clients. The scenes are the self-test's arena scenes, but in daylight
 * and staged for the camera. Mobs still never break or place blocks; only the arena floor is laid by the command.
 */
final class FilmScenes {
    static final UUID HERO = UUID.fromString("a11a7c0e-0000-4000-8000-0000000000f1");
    static final String TAG = "acfilm";
    final Companions c;
    FakePlayer hero; ServerLevel lv; BlockPos ax;
    float yaw;                                        // where the hero looks (the creeper watches this)
    Quest.Site lairSite;                              // a Wizard fight started for the film, ended before the next scene
    boolean labels = true;                            // a name tag over each mob says what its mind is doing (for the film)
    boolean fight;                                    // the hero fights back like a good player (zombies, skeletons, creeper)
    int heroCool; boolean dodgeOnly;               // creeper scene: the hero looks away on purpose, only the reflex
    boolean hunt;                                     // the monsters in this scene keep the hero as their target

    static final int AUTO = -99999;
    /** The ground under a spot (scenes play in the real landscape, not only on the flat arena). */
    int sy(double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        if (lv.dimensionType().hasCeiling() && ax != null) {          // the Nether: the heightmap is the roof, so look near the scene's own floor
            int y = ax.getY() + 4;
            while (y > ax.getY() - 10 && !(lv.getBlockState(new BlockPos(bx, y - 1, bz)).isSolid() && lv.getBlockState(new BlockPos(bx, y, bz)).isAir())) y--;
            return y;
        }
        int y = lv.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
        while (y > lv.getMinY() + 1 && !lv.getBlockState(new BlockPos(bx, y - 1, bz)).isSolid()) y--;   // through grass and logs' tops
        return y;
    }
    /** A natural place for the scenes: no levelling, no walls; the mobs play in the landscape as it is. */
    String place(ServerLevel level, int x, int z) { return place(level, x, z, null); }
    String place(ServerLevel level, int x, int z, Integer floor) {
        lv = level;
        cmd("forceload add %d %d %d %d", x - 48, z - 48, x + 48, z + 48);
        for (int cx = (x - 48) >> 4; cx <= (x + 48) >> 4; cx++) for (int cz = (z - 48) >> 4; cz <= (z + 48) >> 4; cz++) level.getChunk(cx, cz);
        clear();
        ax = floor != null ? new BlockPos(x, floor, z) : new BlockPos(x, sy(x + .5, z + .5), z);
        hero(x + .5, ax.getY(), z + .5, 180f);
        return "place at " + x + " " + ax.getY() + " " + z;
    }
    FilmScenes(Companions c) { this.c = c; }

    /** Runs in the scene's own dimension (a bare command would land in the overworld: a second hero, mobs in the wrong world). */
    String cmd(String f, Object... a) {
        String line = String.format(Locale.ROOT, f, a);
        if (lv != null && lv.dimension() != net.minecraft.world.level.Level.OVERWORLD) line = "execute in " + lv.dimension().identifier() + " run " + line;
        return c.run(line);
    }

    /** Level a meadow for the arena at x y z (grass on top, invisible barrier walls) and put the hero in the middle. */
    String arena(ServerLevel level, int x, int y, int z) {
        lv = level;
        cmd("forceload add %d %d %d %d", x - 40, z - 40, x + 40, z + 40);
        for (int cx = (x - 40) >> 4; cx <= (x + 40) >> 4; cx++) for (int cz = (z - 40) >> 4; cz <= (z + 40) >> 4; cz++) level.getChunk(cx, cz);
        if (y == AUTO) {                       // the middle height of the ground around it: least cut and fill
            List<Integer> hs = new java.util.ArrayList<>();
            for (int a = -20; a <= 20; a += 5) for (int b = -20; b <= 20; b += 5) hs.add(level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + a, z + b));
            java.util.Collections.sort(hs); y = hs.get(hs.size() / 2);
        }
        ax = new BlockPos(x, y, z);
        clear();
        for (int k = 0; k < 40; k += 10) cmd("fill %d %d %d %d %d %d minecraft:air", x - 26, y + k, z - 26, x + 26, y + k + 9, z + 26);   // open sky over it
        cmd("fill %d %d %d %d %d %d minecraft:dirt", x - 26, y - 5, z - 26, x + 26, y - 2, z + 26);
        cmd("fill %d %d %d %d %d %d minecraft:grass_block", x - 26, y - 1, z - 26, x + 26, y - 1, z + 26);
        // invisible walls only (the floor stays grass): the mobs stay in the shot
        cmd("fill %d %d %d %d %d %d minecraft:barrier", x - 25, y, z - 25, x + 25, y + 4, z - 25);
        cmd("fill %d %d %d %d %d %d minecraft:barrier", x - 25, y, z + 25, x + 25, y + 4, z + 25);
        cmd("fill %d %d %d %d %d %d minecraft:barrier", x - 25, y, z - 25, x - 25, y + 4, z + 25);
        cmd("fill %d %d %d %d %d %d minecraft:barrier", x + 25, y, z - 25, x + 25, y + 4, z + 25);
        hero(x + .5, sy(x + .5, z + .5), z + .5, 180f);
        return "arena at " + x + " " + y + " " + z;
    }

    void hero(double x, double y, double z, float yaw) {
        if (hero == null || hero.level() != lv) hero = FakePlayer.get(lv, new GameProfile(HERO, "Hero"));
        hero.setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
        hero.getAbilities().invulnerable = false;          // monsters give up on invulnerable players; Resistance V takes the damage
        hero.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.RESISTANCE, 20 * 3600, 4, false, false));
        hero.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.REGENERATION, 20 * 3600, 4, false, false));
        hero.setHealth(hero.getMaxHealth());
        hero.teleportTo(x, y, z);
        look(yaw);
        if (!c.minds.extra.contains(hero)) c.minds.extra.add(hero);
        if (!c.quest.extraPlayers.contains(hero)) c.quest.extraPlayers.add(hero);
        if (mannequin() == null) {
            cmd("summon minecraft:mannequin %.2f %.2f %.2f {Tags:[\"%s\",\"%s_hero\"],profile:\"Studio\",hide_description:1b,immovable:1b,Invulnerable:1b}", x, y, z, TAG, TAG);
            if (mannequin() == null) cmd("summon minecraft:mannequin %.2f %.2f %.2f {Tags:[\"%s\",\"%s_hero\"],Invulnerable:1b}", x, y, z, TAG, TAG);
            if (mannequin() == null) cmd("summon minecraft:armor_stand %.2f %.2f %.2f {Tags:[\"%s\",\"%s_hero\"],ShowArms:1b,Invulnerable:1b}", x, y, z, TAG, TAG);
            cmd("item replace entity @e[tag=%s_hero,limit=1] armor.chest with minecraft:iron_chestplate", TAG);
            cmd("item replace entity @e[tag=%s_hero,limit=1] armor.legs with minecraft:iron_leggings", TAG);
            cmd("item replace entity @e[tag=%s_hero,limit=1] weapon.mainhand with minecraft:iron_sword", TAG);
        }
    }
    void look(float y) { yaw = y; if (hero != null) { hero.setYRot(y); hero.setYHeadRot(y); hero.setXRot(0); } }
    Entity mannequin() {
        if (lv == null) return null;
        return lv.getEntitiesOfClass(Entity.class, new AABB(BlockPos.ZERO).inflate(3.0e7), e -> e.isAlive() && e.entityTags().contains(TAG + "_hero")).stream().findFirst().orElse(null);
    }

    List<Mob> mobs() {
        return lv.getEntitiesOfClass(Mob.class, new AABB(ax).inflate(40), e -> e.isAlive() && e.entityTags().contains(TAG));
    }
    void clear() {
        if (pip != null) { pip.discard(); pip = null; }
        if (lv == null || ax == null) return;
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(ax).inflate(40), e -> e.entityTags().contains(TAG) && !e.entityTags().contains(TAG + "_hero"))) e.discard();
        for (Entity e : lv.getEntitiesOfClass(net.minecraft.world.entity.projectile.Projectile.class, new AABB(ax).inflate(40), e -> true)) e.discard();
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(ax).inflate(40), e -> e.entityTags().contains(TAG + "_pip")
                || e instanceof net.minecraft.world.entity.ExperienceOrb || e instanceof net.minecraft.world.entity.item.ItemEntity)) e.discard();   // no Pip, orbs or bones from an earlier take
    }
    static final String BOW = "equipment:{head:{id:\"minecraft:leather_helmet\",count:1},mainhand:{id:\"minecraft:bow\",count:1}}";
    static final String HELMET = "equipment:{head:{id:\"minecraft:leather_helmet\",count:1}}";   // no burning in the daylight shots

    void endLairFight() {
        if (lairSite == null) return;
        Quest.Site s = lairSite; lairSite = null;
        ServerLevel l = c.quest.level(s);
        if (l == null) return;
        for (Entity e : l.getEntitiesOfClass(Entity.class, new AABB(s.lair).inflate(Quest.LAIR_R + 40), e -> e.entityTags().contains(Quest.WIZARD) || e.entityTags().contains(Quest.IMAGE) || e.entityTags().contains(Quest.MINION) || e instanceof net.minecraft.world.entity.monster.Vex)) e.discard();
        if (s.wizard != null) c.quest.endFight(l, s, false);
    }

    float face = 180f;                                // where the hero looks in the withers scene (along a fortress bridge)
    String scene(String name, float face) { this.face = face; return scene(name); }
    String scene(String name) {
        endLairFight();
        if (ax == null) return "no arena yet (/allaycompanions film arena x y z)";
        int x = ax.getX(), y = ax.getY(), z = ax.getZ();
        clear();
        hero(x + .5, sy(x + .5, z + .5), z + .5, 180f);
        pipGuard = false;
        // exactly one hero in the shot: no mannequin or stand from an earlier take next to it
        for (Entity e : lv.getEntitiesOfClass(Entity.class, new AABB(ax).inflate(80), e -> e.entityTags().contains(TAG + "_hero") && e != mannequin())) e.discard();
        hunt = name.equals("zombies") || name.equals("skeletons") || name.equals("creeper") || name.equals("withers");
        fight = hunt; dodgeOnly = name.equals("creeper");
        switch (name) {
            case "zombies" -> {          // a squad: tanks in front, flankers around, then the ring closes
                for (int i = 0; i < 6; i++) cmd("summon minecraft:zombie %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b,CanPickUpLoot:0b,%s}", x + .5 + (i - 2.5) * 1.6, sy(x + .5 + (i - 2.5) * 1.6, z - 15.5 + (i % 2)), z - 15.5 + (i % 2), TAG, HELMET);
                for (Mob m : mobs()) m.setTarget(hero);
                later(30, () -> { var sq = c.minds.squads.get(HERO); if (sq != null) { sq.mission = "surround"; sq.missionSince = c.minds.now(); } });
            }
            case "skeletons" -> {        // they keep their range and spread out for a clear shot
                for (int i = 0; i < 3; i++) cmd("summon minecraft:skeleton %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b,%s}", x + .5 + (i - 1) * 3, sy(x + .5 + (i - 1) * 3, z + 3.5), z + 3.5, TAG, BOW);
                for (Mob m : mobs()) m.setTarget(hero);
            }
            case "withers" -> {          // fortress guards: one sees the hero, the others come, swords first
                look(face);
                double fx = -Math.sin(Math.toRadians(face)), fz = Math.cos(Math.toRadians(face)), sx = -fz, sz = fx;
                for (int i = 0; i < 3; i++) {
                    double d = 8 + i * 2.0, wx = x + .5 + fx * d + sx * (i - 1) * 1.4, wz = z + .5 + fz * d + sz * (i - 1) * 1.4;
                    cmd("summon minecraft:wither_skeleton %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b,equipment:{mainhand:{id:\"minecraft:stone_sword\",count:1}},active_effects:[{id:\"minecraft:resistance\",amplifier:3b,duration:6000,show_particles:0b}],attributes:[{id:\"minecraft:knockback_resistance\",base:1.0d}]}", wx, sy(wx, wz), wz, TAG);   // no flying off the bridge with every hit
                }
                mobs().stream().min(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(hero))).ifPresent(m -> m.setTarget(hero));
                // Pip at the hero's shoulder, bow in hand
                double px = hero.getX() + 1.2, pz = hero.getZ() + .4;
                cmd("summon minecraft:allay %.2f %.2f %.2f {Tags:[\"%s_pip\"],NoAI:1b,NoGravity:1b,Invulnerable:1b,PersistenceRequired:1b,CustomNameVisible:1b,CustomName:{text:\"Pip\",color:\"aqua\",bold:1b},equipment:{mainhand:{id:\"minecraft:bow\",count:1}}}", px, hero.getY() + 1.9, pz, TAG);
                later(2, () -> {                                   // the summon lands a tick later
                    pip = lv.getEntitiesOfClass(net.minecraft.world.entity.animal.allay.Allay.class, hero.getBoundingBox().inflate(8), e -> e.entityTags().contains(TAG + "_pip")).stream().findFirst().orElse(null);
                    pipT = t; pipGuard = true;
                });
            }
            case "creeper" -> {          // patient while you watch it, it goes when you look away
                look(180f);
                cmd("summon minecraft:creeper %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b,ExplosionRadius:0b}", x + .5, sy(x + .5, z - 11.5), z - 11.5, TAG);
                for (Mob m : mobs()) m.setTarget(hero);
                later(150, () -> look(0f));                    // the hero turns away...
            }
            case "village" -> {          // one villager is hit: they all flee together, the golem comes
                hero(x + 18.5, sy(x + 18.5, z + 18.5), z + 18.5, 0f);
                for (int i = 0; i < 4; i++) cmd("summon minecraft:villager %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", x - 4.5 + i * 2, sy(x - 4.5 + i * 2, z + 3.5), z + 3.5, TAG);
                cmd("summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", x + 13.5, sy(x + 13.5, z - 10.5), z - 10.5, TAG);
                cmd("summon minecraft:zombie %.1f %d %.1f {Tags:[\"%s\",\"%s_z\"],PersistenceRequired:1b,%s}", x - 3.5, sy(x - 3.5, z + 9.5), z + 9.5, TAG, TAG, HELMET);
                later(40, () -> {
                    Mob zb = mobs().stream().filter(m -> m.entityTags().contains(TAG + "_z")).findFirst().orElse(null);
                    var v = lv.getEntitiesOfClass(net.minecraft.world.entity.npc.villager.AbstractVillager.class, new AABB(ax).inflate(30), e -> e.entityTags().contains(TAG)).stream().findFirst().orElse(null);
                    if (zb != null && v != null) { v.hurtServer(lv, lv.damageSources().mobAttack(zb), 1f); zb.setTarget(v); }
                });
            }
            case "herd" -> {             // hit one cow, the whole herd runs
                for (int i = 0; i < 6; i++) cmd("summon minecraft:cow %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", x + 2.5 + (i % 3) * 2, sy(x + 2.5 + (i % 3) * 2, z - 3.5 + (i / 3) * 2), z - 3.5 + (i / 3) * 2, TAG);
                hero(x + 1.5, sy(x + 1.5, z - 6.5), z - 6.5, 0f);
                later(50, () -> {
                    var cows = lv.getEntitiesOfClass(net.minecraft.world.entity.animal.cow.Cow.class, new AABB(ax).inflate(30), e -> e.entityTags().contains(TAG));
                    if (!cows.isEmpty()) cows.get(0).hurtServer(lv, lv.damageSources().playerAttack(hero), 1f);
                });
            }
            case "raid" -> {             // a raid on the villagers: the band gathers, focuses the golem, a line of crossbows, casters behind
                hero(x - 26.5, sy(x - 26.5, z + 2.5), z + 2.5, -90f);
                hunt = false;
                for (int i = 0; i < 5; i++) cmd("summon minecraft:villager %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", x - 3.5 + i * 2, sy(x - 3.5 + i * 2, z - 4.5), z - 4.5, TAG);
                cmd("summon minecraft:iron_golem %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", x + .5, sy(x + .5, z - 1.5), z - 1.5, TAG);
                String[][] band = {{"vindicator", "-3", "16"}, {"vindicator", "3", "16"}, {"ravager", "0", "18"}, {"pillager", "-6", "21"}, {"pillager", "0", "22"},
                        {"pillager", "6", "21"}, {"evoker", "-2", "25"}, {"witch", "2", "25"}};
                for (String[] b : band) {
                    double bx = x + .5 + Double.parseDouble(b[1]), bz = z + .5 + Double.parseDouble(b[2]);
                    cmd("summon minecraft:%s %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b}", b[0], bx, sy(bx, bz), bz, TAG);
                }
            }
            case "companion" -> pipStart(x + .5, z + .5);    // the companion itself: Pip greets, gathers, guards and guides
            case "clear" -> { }
            default -> { return "unknown scene " + name; }
        }
        return "scene " + name;
    }

    /** The Wizard's lair of the nearest gorge: sealed, caged allays back, the hero inside, and the fight begins. */
    String lair(ServerLevel level, BlockPos near, boolean fight) {
        lv = level;
        Quest q = c.quest;
        q.tick();                                        // take in gorge sites that were just generated
        Quest.Site best = null; double bd = Double.MAX_VALUE;
        for (Quest.Site s : q.sites) if (q.level(s) == level && s.lair.distSqr(near) < bd) { bd = s.lair.distSqr(near); best = s; }
        if (best == null) {                              // not taken in yet: work it out from the massif itself
            Verdon v = Verdon.of(level.getChunkSource().randomState());
            Verdon.Massif m = v == null ? null : v.massifNear(near.getX(), near.getZ(), 600);
            if (m != null && m.peaks.length > 0) {
                GorgeStructure.NEW_SITES.add(GorgeStructure.piece(v, m, level.getMinY(), level.getMaxY()).siteInfo(level.dimension().identifier().toString()));
                q.tick();
                for (Quest.Site s : q.sites) if (q.level(s) == level && s.lair.distSqr(near) < bd) { bd = s.lair.distSqr(near); best = s; }
            }
        }
        if (best == null) return "no gorge site known here";
        Quest.Site s = best;
        cmd("forceload add %d %d %d %d", s.lair.getX() - 20, s.lair.getZ() - 20, s.lair.getX() + 20, s.lair.getZ() + 20);
        for (Entity e : level.getEntitiesOfClass(Entity.class, new AABB(s.lair).inflate(Quest.LAIR_R + 8), e -> e.entityTags().contains(Quest.WIZARD) || e.entityTags().contains(Quest.IMAGE) || e.entityTags().contains(Quest.MINION))) e.discard();
        if (s.wizard != null) q.endFight(level, s, false);
        // a site prepared while its chunks were not loaded has its nest (and birds) at the bottom of the world: do it again
        if (s.ready && s.nest.getY() < level.getSeaLevel()) {
            for (Entity e : level.getEntitiesOfClass(Entity.class, new AABB(s.center).inflate(300, 400, 300), e -> e.entityTags().contains("acv"))) e.discard();
            s.nest = new BlockPos(s.nest.getX(), -999, s.nest.getZ()); s.ready = false;
        }
        // the gorge as a player finds it: baby on the ledge, spirit at the nest, griffon vultures in the thermals
        if (!s.ready) q.prepare(s);
        else if (level.getEntitiesOfClass(net.minecraft.world.entity.Display.ItemDisplay.class, new AABB(s.center).inflate(300, 400, 300), e -> e.entityTags().contains("acv_bird")).isEmpty()) q.vultures(level, s);
        q.sealEntrance(level, s, true);
        q.rebuildCages(level, s);
        if (!fight) return "lair at " + s.lair.toShortString() + " facing " + s.dx + " " + s.dz;
        lairSite = s;                                   // (the arena anchor stays where it is)
        hero(s.lair.getX() + .5 - s.dx * 5, s.lair.getY(), s.lair.getZ() + .5 - s.dz * 5, (float) Math.toDegrees(Math.atan2(-s.dx, s.dz)));
        q.startFight(level, s);
        return "the fight begins at " + s.lair.toShortString();
    }

    /**
     * The hero plays like a good PvE player: hits at full attack charge (no spam clicking), takes the weakest enemy in
     * reach first, strafes round the one it fights, and when three or more close in it breaks out through the widest
     * gap instead of standing in the ring. It runs at skeletons in a zigzag and sprints away from a creeper that hisses.
     */
    void heroFights() {
        List<Mob> foes = new java.util.ArrayList<>();
        for (Mob m : mobs()) if (m instanceof net.minecraft.world.entity.monster.Monster && m.isAlive()) foes.add(m);
        if (foes.isEmpty()) return;
        Vec3 me = hero.position();
        if (hero.getMainHandItem().isEmpty()) hero.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.IRON_SWORD));
        Vec3 move = Vec3.ZERO; double speed = 0.2; Mob face = null; String why = "";
        // 1. a creeper about to blow: sprint away from it
        for (Mob m : foes) if (m instanceof net.minecraft.world.entity.monster.Creeper cr && cr.getSwellDir() > 0 && cr.distanceTo(hero) < 6) {
            move = me.subtract(cr.position()).multiply(1, 0, 1).normalize(); speed = 0.32; face = cr; why = "creeper";
        }
        if (why.isEmpty() && dodgeOnly) return;
        if (why.isEmpty()) {
            List<Mob> close = foes.stream().filter(m -> m.distanceTo(hero) < 3.2).toList();
            Mob near = foes.stream().min(java.util.Comparator.comparingDouble(m -> m.distanceTo(hero))).orElse(null);
            if (close.size() >= 3) {
                // surrounded: out through the widest gap between them
                double best = -1, bestA = 0;
                for (int k = 0; k < 16; k++) {
                    double a = k * Math.PI / 8, gap = 99;
                    for (Mob m : close) {
                        double ma = Math.atan2(m.getZ() - me.z, m.getX() - me.x), dd = Math.abs(Math.atan2(Math.sin(ma - a), Math.cos(ma - a)));
                        gap = Math.min(gap, dd);
                    }
                    if (gap > best) { best = gap; bestA = a; }
                }
                move = new Vec3(Math.cos(bestA), 0, Math.sin(bestA)); speed = 0.3; why = "break out";
                face = close.stream().min(java.util.Comparator.comparingDouble(Mob::getHealth)).orElse(near);
            } else if (near != null) {
                face = foes.stream().filter(m -> m.distanceTo(hero) < 3.2).min(java.util.Comparator.comparingDouble(Mob::getHealth)).orElse(near);
                double d = face.distanceTo(hero);
                Vec3 to = face.position().subtract(me).multiply(1, 0, 1); to = to.lengthSqr() < 1e-4 ? new Vec3(1, 0, 0) : to.normalize();
                Vec3 side = new Vec3(-to.z, 0, to.x).scale(((t / 30) & 1) == 0 ? 1 : -1);
                boolean ranged = face instanceof net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
                if (d > 2.6) { move = to.add(side.scale(ranged ? 0.7 : 0.25)).normalize(); speed = ranged ? 0.3 : 0.24; why = ranged ? "rush the archer" : "close in"; }
                else { move = side.scale(0.8).add(to.scale(-0.2)); speed = 0.16; why = "strafe"; }
            }
        }
        // move along the ground
        if (move.lengthSqr() > 1e-4) {
            Vec3 n = me.add(move.normalize().scale(speed));
            int gy = sy(n.x, n.z);
            if (Math.abs(gy - me.y) <= 1.2 && Math.abs(n.x - ax.getX()) < 30 && Math.abs(n.z - ax.getZ()) < 30) hero.teleportTo(n.x, gy, n.z);
        }
        if (face != null) {
            Vec3 d = face.position().subtract(hero.position());
            yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
            // hit at full charge only, the weakest one in reach
            if (--heroCool <= 0 && face.distanceTo(hero) < 3.3 && !why.equals("creeper")) {
                heroCool = 12;                                                   // a full sword charge (0.6 s)
                boolean crit = (t & 1) == 0;                                     // every other hit a jump crit
                face.hurtServer(lv, lv.damageSources().playerAttack(hero), crit ? 9f : 6f);
                Vec3 kb = face.position().subtract(hero.position()).multiply(1, 0, 1);
                if (kb.lengthSqr() > 1e-4) { Vec3 kn = kb.normalize(); face.push(kn.x * 0.45, 0.22, kn.z * 0.45); face.needsSync = true; }
                if (crit) cmd("particle minecraft:crit %.2f %.2f %.2f 0.3 0.4 0.3 0.2 12 force", face.getX(), face.getY() + 1.2, face.getZ());
                Entity mq = mannequin();
                // (the swing itself: the sweep and crit particles show the hit)
                cmd("particle minecraft:sweep_attack %.2f %.2f %.2f 0.2 0.1 0.2 0 1 force", face.getX(), face.getY() + 1.0, face.getZ());
            }
        }
    }

    /** What each mob's mind is doing, as a tag over its head: the viewer sees the tactics, not just mobs walking. */
    void label() {
        for (Mob m : mobs()) {
            var md = c.minds.mind(m);
            String act = md == null ? "" : md.lastAct, order = md == null || md.order == null ? "" : md.order.toString();
            String text; net.minecraft.ChatFormatting col = net.minecraft.ChatFormatting.WHITE;
            if (m instanceof net.minecraft.world.entity.npc.villager.AbstractVillager) {
                boolean f = c.minds.isFleeing(m.getUUID());
                text = f ? "ALARM! flees" : "villager"; col = f ? net.minecraft.ChatFormatting.YELLOW : net.minecraft.ChatFormatting.GRAY;
            } else if (m instanceof net.minecraft.world.entity.animal.golem.IronGolem) {
                text = act.startsWith("golem:") ? act.substring(6) : "iron golem"; col = m.getTarget() != null ? net.minecraft.ChatFormatting.AQUA : net.minecraft.ChatFormatting.GRAY;
            } else if (m instanceof net.minecraft.world.entity.animal.Animal) {
                boolean f = order.contains("herd");
                text = f ? "herd flees" : "cow"; col = f ? net.minecraft.ChatFormatting.YELLOW : net.minecraft.ChatFormatting.GRAY;
            } else if (m instanceof net.minecraft.world.entity.monster.Creeper cr) {
                boolean go = cr.getSwellDir() > 0 || act.equals("engage");
                text = go ? "you looked away: GO" : "watched... waits"; col = go ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GREEN;
            } else {
                String role = md == null || md.role.isEmpty() ? "" : md.role + ": ";
                if (act.startsWith("raid:")) {
                    m.setCustomName(net.minecraft.network.chat.Component.literal(role + act.substring(5)).withStyle(act.contains("charge") || act.contains("shoot") || act.contains("cast") ? net.minecraft.ChatFormatting.RED : net.minecraft.ChatFormatting.GOLD));
                    m.setCustomNameVisible(true);
                    continue;
                }
                String what = switch (act) {
                    case "move.surround" -> "circles round"; case "move.flank" -> "flanks"; case "engage" -> "attacks";
                    case "move.keep_range" -> "keeps range"; case "move.retreat" -> "backs off"; case "move.search" -> "searches";
                    case "move.regroup" -> "regroups"; case "move.ambush" -> "waits in ambush"; case "call" -> "calls the others";
                    case "vanilla", "" -> "hunts"; default -> act.replace("move.", "");
                };
                if (m instanceof net.minecraft.world.entity.monster.skeleton.AbstractSkeleton && act.equals("engage")) what = "shoots";
                text = role + what;
                col = act.equals("engage") ? net.minecraft.ChatFormatting.RED : act.startsWith("move.") ? net.minecraft.ChatFormatting.GOLD : net.minecraft.ChatFormatting.WHITE;
            }
            m.setCustomName(net.minecraft.network.chat.Component.literal(text).withStyle(col));
            m.setCustomNameVisible(true);
        }
    }

    /** test: the hero hits the nearest mob of a type (a real player attack, so villagers and golems remember who) */
    String hit(ServerLevel lv, String type, net.minecraft.core.BlockPos at) {
        if (hero == null) hero = FakePlayer.get(lv, new GameProfile(HERO, "Hero"));
        Mob m = lv.getEntitiesOfClass(Mob.class, new net.minecraft.world.phys.AABB(at).inflate(48),
                x -> x.isAlive() && net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getKey(x.getType()).getPath().equals(type))
                .stream().min(java.util.Comparator.comparingDouble(x -> x.distanceToSqr(at.getX(), at.getY(), at.getZ()))).orElse(null);
        if (m == null) return "no " + type;
        m.hurtServer(lv, lv.damageSources().playerAttack(hero), 2f);
        return "hero hits " + type + " hp=" + m.getHealth() + " target=" + (m.getTarget() == null ? "-" : m.getTarget().getName().getString());
    }

    /** test: the hero only watches (creative: no mob or raider goes for him, he does not fight) */
    String watch() {
        fight = false; hunt = false;
        if (hero != null) hero.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
        return "hero watches";
    }

    String status() {
        if (hero == null || ax == null) return "no hero";
        StringBuilder sb = new StringBuilder(String.format(Locale.ROOT, "hero %.1f %.1f %.1f alive=%s hp=%.0f mode=%s level=%s | ", hero.getX(), hero.getY(), hero.getZ(), hero.isAlive(), hero.getHealth(), (hero.isCreative() ? "creative" : hero.isSpectator() ? "spectator" : "survival"), hero.level() == lv));
        for (Mob m : mobs()) {
            var md = c.minds.mind(m);
            sb.append(String.format(Locale.ROOT, "%s@%.0f,%.0f t=%s los=%s order=%s last=%s; ", m.getType().toShortString(), m.getX(), m.getZ(),
                    m.getTarget() == null ? "-" : m.getTarget().getName().getString(), m.hasLineOfSight(hero), md == null ? "-" : md.order, md == null ? "-" : md.lastAct));
        }
        return sb.toString();
    }

    /** A test: does a trial spawner give its reward with the mod on? The nearest real (survival) player fights it;
     *  every second the spawner's mobs near it take a player hit; the spawner's state and the items it throws are logged. */
    BlockPos trialAt; int trialT;
    String trialTest(ServerLevel level, BlockPos near, String config) {
        lv = level;
        trialAt = new BlockPos(near.getX(), sy(near.getX() + .5, near.getZ() - 5.5), near.getZ() - 6);   // on the ground, in the open
        cmd("setblock %d %d %d minecraft:trial_spawner{normal_config:\"%s\",ominous_config:\"%s\"} replace", trialAt.getX(), trialAt.getY(), trialAt.getZ(), config, config.replace("normal", "ominous"));
        trialT = 0;
        return "trial spawner (" + config + ") at " + trialAt.toShortString();
    }
    void trialTick() {
        if (trialAt == null || lv == null) return;
        trialT++;
        if (trialT % 20 != 0) return;
        net.minecraft.server.level.ServerPlayer pl = lv.players().stream().filter(p -> !p.isSpectator() && !p.isCreative() && p.distanceToSqr(Vec3.atCenterOf(trialAt)) < 30 * 30).findFirst().orElse(null);
        for (Mob m : lv.getEntitiesOfClass(Mob.class, new AABB(trialAt).inflate(20), e -> e.isAlive() && e instanceof net.minecraft.world.entity.monster.Monster && !e.entityTags().contains(TAG)))
            if (pl != null && trialT > 100) m.hurtServer(lv, lv.damageSources().playerAttack(pl), 8f);
        var items = lv.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(trialAt).inflate(8), e -> true);
        StringBuilder sb = new StringBuilder();
        for (var it : items) sb.append(it.getItem().getHoverName().getString()).append(" x").append(it.getItem().getCount()).append(", ");
        var be = lv.getBlockEntity(trialAt);
        String st = lv.getBlockState(trialAt).toString();
        AllayCompanions.LOG.info("Allay Companions trial test t={}s player={} state={} mobs={} items=[{}] nbt={}", trialT / 20, pl == null ? "-" : pl.getName().getString(), st,
                lv.getEntitiesOfClass(Mob.class, new AABB(trialAt).inflate(20), e -> e.isAlive() && e instanceof net.minecraft.world.entity.monster.Monster && !e.entityTags().contains(TAG)).size(), sb,
                be == null ? "-" : be.saveWithoutMetadata(lv.registryAccess()).toString().replaceAll("spawn_data:\\{.*?\\}\\}", ""));
        if (trialT > 20 * 120) trialAt = null;
    }

    String done() {
        endLairFight(); clear(); hunt = false; fight = false;
        if (hero != null) { c.minds.extra.remove(hero); c.quest.extraPlayers.remove(hero); hero.teleportTo(0, -200, 0); }
        Entity m = mannequin(); if (m != null) m.discard();
        return "film scenes cleared";
    }

    // ------------------------------------------------------------ every tick: the mannequin stands where the hero is
    final java.util.List<Object[]> todo = new java.util.ArrayList<>();
    int t;
    void later(int ticks, Runnable r) { todo.add(new Object[]{t + ticks, r}); }
    void tick() {
        t++;
        trialTick();
        todo.removeIf(o -> { if (t >= (int) o[0]) { ((Runnable) o[1]).run(); return true; } return false; });
        if (hero == null || lv == null) return;
        Entity m = mannequin();
        if (m != null) { m.teleportTo(hero.getX(), hero.getY(), hero.getZ()); m.setYRot(yaw); m.setYHeadRot(yaw); m.setYBodyRot(yaw); }
        look(yaw);
        if (hunt && ax != null && t % 5 == 0)             // vanilla lets go of a fake player now and then: keep them on it (as the self-test does)
            for (Mob mb : mobs()) if (mb instanceof net.minecraft.world.entity.monster.Monster && mb.getTarget() == null) mb.setTarget(hero);
        if (hero.getHealth() < hero.getMaxHealth() * 0.5f) hero.setHealth(hero.getMaxHealth());
        if (labels && ax != null && t % 4 == 0) label();
        if (fight && ax != null) heroFights();
        pipTick();
    }

    // ------------------------------------------------------------ the companion scene (scripted: the real companion follows a real player)
    net.minecraft.world.entity.animal.allay.Allay pip; int pipT; double hx0, hz0; net.minecraft.world.entity.monster.zombie.Zombie decoy;
    final java.util.List<double[]> loot = new java.util.ArrayList<>();
    void pipStart(double x, double z) {
        hx0 = x; hz0 = z; loot.clear(); decoy = null;
        for (Entity e : lv.getEntitiesOfClass(net.minecraft.world.entity.animal.allay.Allay.class, new AABB(x, sy(x, z), z, x, sy(x, z), z).inflate(64), e -> e.entityTags().contains(TAG + "_pip"))) e.discard();   // no Pip from an earlier take
        cmd("summon minecraft:allay %.2f %.2f %.2f {Tags:[\"%s_pip\"],NoAI:1b,NoGravity:1b,Invulnerable:1b,PersistenceRequired:1b,CustomNameVisible:1b}", x + 1.2, sy(x, z) + 1.9, z + .4, TAG);
        pip = lv.getEntitiesOfClass(net.minecraft.world.entity.animal.allay.Allay.class, new AABB(x, sy(x, z), z, x, sy(x, z), z).inflate(6), e -> e.entityTags().contains(TAG + "_pip")).stream().findFirst().orElse(null);
        if (pip == null) return;
        cmd("team add acfilm_pip"); cmd("team modify acfilm_pip color aqua"); cmd("team join acfilm_pip %s", pip.getStringUUID());
        pip.setGlowingTag(true);
        pipT = t;
        pipSay("Hi! I'm Pip. I'll follow you everywhere.");
        cmd("particle minecraft:heart %.2f %.2f %.2f 0.4 0.3 0.4 0 8 force", pip.getX(), pip.getY() + .5, pip.getZ());
        cmd("particle minecraft:end_rod %.2f %.2f %.2f 0.5 0.5 0.5 0.05 25 force", pip.getX(), pip.getY(), pip.getZ());
        String[] items = {"minecraft:apple", "minecraft:iron_ingot", "minecraft:cobblestone"};
        double[][] off = {{-4, 3}, {3.5, 4}, {-2, -4.5}};
        for (int i = 0; i < 3; i++) {
            double ix = x + off[i][0], iz = z + off[i][1];
            loot.add(new double[]{ix, sy(ix, iz) + .3, iz});
            cmd("summon minecraft:item %.2f %d %.2f {Item:{id:\"%s\",count:%d},PickupDelay:32767,Tags:[\"%s\"]}", ix, sy(ix, iz), iz, items[i], i == 2 ? 12 : 3, TAG);
        }
    }
    void guardTick() {
        int ct = t - pipT;
        Vec3 sh = shoulder();
        Mob foe = mobs().stream().filter(m -> m instanceof net.minecraft.world.entity.monster.Monster && m.distanceTo(hero) < 18 && pip.hasLineOfSight(m))
                .min(java.util.Comparator.comparingDouble(m -> m.distanceToSqr(hero))).orElse(null);
        pipFly(sh.x, sh.y + .3, sh.z, .15);
        if (foe == null) return;
        pip.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, foe.getEyePosition());
        if (ct % 18 != 0) return;
        double sx = pip.getX(), sy = pip.getY() + .5, sz = pip.getZ();
        double dx = foe.getX() - sx, dy = foe.getY() + foe.getBbHeight() * .6 - sy, dz = foe.getZ() - sz, dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist < .5) return;
        dy += 0.5 * 0.05 * (dist / 2.0) * (dist / 2.0);
        double len = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int[] u = net.minecraft.core.UUIDUtil.uuidToIntArray(pip.getUUID());
        cmd("summon minecraft:arrow %.2f %.2f %.2f {Motion:[%.3f,%.3f,%.3f],pickup:0b,damage:1.0d,Owner:[I;%d,%d,%d,%d],Tags:[\"%s\"]}",
                sx + dx / dist * .9, sy + dy / dist * .9, sz + dz / dist * .9, dx / len * 2, dy / len * 2, dz / len * 2, u[0], u[1], u[2], u[3], TAG);
        cmd("playsound minecraft:entity.skeleton.shoot neutral @a %.1f %.1f %.1f 0.7 1.6", sx, sy, sz);
    }
    void pipSay(String text) {
        if (pip == null) return;
        pip.setCustomName(net.minecraft.network.chat.Component.literal("Pip").withStyle(net.minecraft.ChatFormatting.AQUA, net.minecraft.ChatFormatting.BOLD)
                .append(net.minecraft.network.chat.Component.literal("  \u201c" + text + "\u201d").withStyle(net.minecraft.ChatFormatting.WHITE)));
    }
    void pipFly(double x, double y, double z, double k) {
        Vec3 p = pip.position(), d = new Vec3(x, y, z).subtract(p);
        Vec3 n = p.add(d.scale(k));
        pip.setPos(n.x, n.y + Math.sin(t * 0.25) * 0.03, n.z);
        if (d.horizontalDistanceSqr() > 0.01) { float yr = (float) Math.toDegrees(Math.atan2(-d.x, d.z)); pip.setYRot(yr); pip.setYHeadRot(yr); pip.setYBodyRot(yr); }
    }
    Vec3 shoulder() {
        double r = Math.toRadians(yaw);
        double rx = -Math.cos(r), rz = -Math.sin(r);                // to the hero's right
        double bx = Math.sin(r), bz = -Math.cos(r);                 // behind him
        return new Vec3(hero.getX() + rx * 1.1 + bx * .5, hero.getY() + 1.9, hero.getZ() + rz * 1.1 + bz * .5);
    }
    boolean pipGuard;                                 // withers scene: Pip at your shoulder with its bow
    void pipTick() {
        if (pip == null || !pip.isAlive() || hero == null) return;
        if (pipGuard) { guardTick(); return; }
        int ct = t - pipT;
        Vec3 sh = shoulder();
        net.minecraft.world.InteractionHand H = net.minecraft.world.InteractionHand.MAIN_HAND;
        if (ct % 10 == 0) cmd("particle minecraft:dust{color:[0.35,0.85,1.0],scale:0.8} %.2f %.2f %.2f 0.25 0.2 0.25 0 3 force", pip.getX(), pip.getY() + .35, pip.getZ());
        if (ct < 60) { pipFly(sh.x, sh.y, sh.z, .15); return; }
        if (ct < 220) {                                             // gathers the items into your bag
            int i = Math.min(2, (ct - 60) / 54), k = (ct - 60) % 54;
            if (ct == 60) pipSay("I'll pick those up for you.");
            double[] l = loot.get(i);
            if (k < 24) pipFly(l[0], l[1] + .5, l[2], .14);
            else {
                if (k == 24) {
                    for (Entity e : lv.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new AABB(l[0], l[1], l[2], l[0], l[1], l[2]).inflate(1.5), e -> e.entityTags().contains(TAG))) {
                        pip.setItemInHand(H, ((net.minecraft.world.entity.item.ItemEntity) e).getItem().copy()); e.discard();
                    }
                    cmd("playsound minecraft:entity.item.pickup neutral @a %.2f %.2f %.2f 0.8 1.4", l[0], l[1], l[2]);
                }
                pipFly(sh.x, sh.y, sh.z, .16);
                if (k == 50) {
                    pip.setItemInHand(H, net.minecraft.world.item.ItemStack.EMPTY);
                    pipSay("Into your bag!");
                    cmd("particle minecraft:end_rod %.2f %.2f %.2f 0.2 0.2 0.2 0.02 6 force", pip.getX(), pip.getY(), pip.getZ());
                    cmd("playsound minecraft:entity.allay.item_given neutral @a %.2f %.2f %.2f 1 1", pip.getX(), pip.getY(), pip.getZ());
                }
            }
            return;
        }
        if (ct == 220) {                                            // two zombies come
            for (int i = 0; i < 2; i++) {
                double zx = hx0 + 11, zz = hz0 - 5 + i * 4;
                cmd("summon minecraft:zombie %.1f %d %.1f {Tags:[\"%s\"],PersistenceRequired:1b,CanPickUpLoot:0b,%s}", zx, sy(zx, zz), zz, TAG, HELMET);
            }
            hunt = true;
        }
        java.util.List<net.minecraft.world.entity.monster.zombie.Zombie> zs = lv.getEntitiesOfClass(net.minecraft.world.entity.monster.zombie.Zombie.class, new AABB(hero.blockPosition()).inflate(30), e -> e.isAlive() && e.entityTags().contains(TAG));
        if (ct == 232) { pipSay("Careful, 2 monsters around you!"); cmd("playsound minecraft:entity.allay.ambient_without_item neutral @a %.2f %.2f %.2f 1 1.3", pip.getX(), pip.getY(), pip.getZ()); }
        if (ct < 380) {
            if (ct >= 262 && decoy == null && !zs.isEmpty()) {
                decoy = zs.get(0);
                pipSay("Hey zombie, over here! I'll keep this one busy!");
                pip.setItemInHand(H, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.BOW));
                fight = true;
            }
            if (decoy != null && decoy.isAlive()) {
                decoy.setTarget(pip);
                Vec3 away = decoy.position().subtract(hero.position()).multiply(1, 0, 1);
                away = away.lengthSqr() < 1e-3 ? new Vec3(1, 0, 0) : away.normalize();
                Vec3 side = new Vec3(-away.z, 0, away.x);
                pipFly(decoy.getX() - away.x * 4 + side.x * 3, decoy.getY() + 3.2, decoy.getZ() - away.z * 4 + side.z * 3, .1);
                if (ct % 16 == 0) {
                    Vec3 to = decoy.position().add(0, 1.1, 0).subtract(pip.position()).normalize().scale(1.7);
                    cmd("summon minecraft:arrow %.2f %.2f %.2f {Motion:[%.3f,%.3f,%.3f],pickup:0b,damage:3.0d,Tags:[\"%s\"]}", pip.getX() + to.x * .4, pip.getY() + .2, pip.getZ() + to.z * .4, to.x, to.y + .06, to.z, TAG);
                    cmd("playsound minecraft:entity.arrow.shoot neutral @a %.2f %.2f %.2f 1 1.2", pip.getX(), pip.getY(), pip.getZ());
                }
            } else if (decoy != null) { pipFly(sh.x, sh.y, sh.z, .15); if (pip.getMainHandItem().is(net.minecraft.world.item.Items.BOW)) { pip.setItemInHand(H, net.minecraft.world.item.ItemStack.EMPTY); pipSay("Got it!"); } }
            else pipFly(sh.x, sh.y, sh.z, .15);
            return;
        }
        if (ct == 380) {                                            // the rest is the film's business: on to the way home
            for (Entity e : zs) e.discard();
            fight = false; hunt = false;
            pip.setItemInHand(H, net.minecraft.world.item.ItemStack.EMPTY);
            pipSay("Home is this way. Follow me!");
            cmd("playsound minecraft:entity.allay.ambient_with_item neutral @a %.2f %.2f %.2f 1 1", pip.getX(), pip.getY(), pip.getZ());
        }
        double gx = hx0 - 16, gz = hz0 - 5;                         // home, off to the west
        Vec3 d = new Vec3(gx - hero.getX(), 0, gz - hero.getZ());
        if (d.horizontalDistance() > 1.5) {
            Vec3 st = d.normalize().scale(0.13);
            double nx = hero.getX() + st.x, nz = hero.getZ() + st.z;
            hero.teleportTo(nx, sy(nx, nz), nz);
            look((float) Math.toDegrees(Math.atan2(-st.x, st.z)));
        }
        Vec3 dir = d.horizontalDistance() > .1 ? d.normalize() : new Vec3(-1, 0, 0);
        double px = hero.getX() + dir.x * 4.5, pz = hero.getZ() + dir.z * 4.5;
        pipFly(px, sy(px, pz) + 1.8, pz, .12);
        if (ct % 2 == 0) cmd("particle minecraft:end_rod %.2f %.2f %.2f 0.05 0.05 0.05 0.005 1 force", pip.getX(), pip.getY() + .2, pip.getZ());
    }
}
