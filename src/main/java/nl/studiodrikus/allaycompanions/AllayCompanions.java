package nl.studiodrikus.allaycompanions;

import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.animal.allay.Allay;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Allay Companions — find a spirit allay, befriend it, name it, and talk to it.
 * Fully server-side: works with vanilla clients.
 */
public class AllayCompanions implements ModInitializer {
    public static final String MOD_ID = "allay_companions";
    public static final Logger LOG = LoggerFactory.getLogger("Allay Companions");

    private Companions companions;
    /** film, demo and selftest: tools for making films and testing, off on a normal server (config devTools) */
    boolean devTools() { return companions != null && companions.cfg != null && companions.cfg.devTools; }
    private FilmScenes film;                       // showcase film scenes (only when the film client asks for them)

    @Override
    public void onInitialize() {
        // the Verdon gorges are part of world generation: register them before any world loads
        GorgeStructure.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTING.register(s -> Terraces.SERVER = s);
        VerdonFeatures.register();
        try { Config c0 = Config.load(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("allay_companions.json")); GorgeStructure.ENABLED = c0.generateGorges; GorgeVillage.ENABLED = c0.gorgeVillages; Verdon.NEW_CELL = Math.max(3000, Math.min(14000, c0.canyonSpacing)); Verdon.VARIETY = c0.canyonVariety; Terraces.apply(c0); }
        catch (Exception e) { LOG.warn("Allay Companions: could not read the config early", e); }
        // vulture models: Polymer sends them to players automatically (no client mod or pack to install)
        if (net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("polymer-resource-pack")) {
            try {
                Class.forName("eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils").getMethod("addModAssets", String.class).invoke(null, "allay_companions");
                LOG.info("Allay Companions: vulture models added to the Polymer resource pack");
            } catch (Exception e) { LOG.warn("Allay Companions: could not add vulture models to Polymer", e); }
        }
        ServerLifecycleEvents.SERVER_STARTING.register(server -> Verdon.WORLD_DIR = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> { companions = new Companions(server); Companions.live = companions; });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (companions != null) { try { companions.tricks.stopAll(); companions.colourRig.clear(); companions.vultures.clear(); } catch (Exception ignored) {} companions.shutdown(); }
            companions = null; Companions.live = null;
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (companions != null) companions.tick();
            if (companions != null && film != null && film.c == companions) film.tick();
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (companions != null) companions.onJoin(handler.getPlayer());
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (companions != null) companions.onLeave(handler.getPlayer());
        });
        // messages to your own companion stay private (only you see them and its answer)
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) ->
                companions == null || companions.chatAllowed(sender, message.signedContent()));
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (companions != null && !companions.cfg.privateChat) companions.onChat(sender, message.signedContent());
        });
        // sneak + right-click your own companion (whatever is in your hand): open its bag
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                companions == null || companions.allowDamage(entity, source));
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (companions != null && companions.quest != null) companions.quest.onDeath(entity);
            if (companions != null) companions.vultures.died(entity);
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, base, taken, blocked) -> {
            if (companions != null && taken > 0) companions.vultures.hurt(entity, source);
        });
        net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents.ALLOW_DEATH.register((entity, source, amount) ->
                companions == null || companions.allowDeath(entity, source));

        // Byxin Minds: noise draws monsters (mining, breaking, fighting)
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((level, player, pos, state, be) -> {
            if (companions != null && companions.minds != null && player instanceof net.minecraft.server.level.ServerPlayer sp)
                companions.minds.noise(sp, net.minecraft.world.phys.Vec3.atCenterOf(pos), 16);
        });
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (companions != null && companions.minds != null && player instanceof net.minecraft.server.level.ServerPlayer sp)
                companions.minds.noise(sp, sp.position(), 12);
            return net.minecraft.world.InteractionResult.PASS;
        });
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (companions != null && player instanceof ServerPlayer sp && isCompanionEgg(sp.getItemInHand(hand))) {
                companions.hatch(sp, hit.getBlockPos().relative(hit.getDirection()));
                if (!sp.getAbilities().instabuild) sp.getItemInHand(hand).shrink(1);
                return InteractionResult.SUCCESS;
            }
            if (companions != null && companions.travel != null && player instanceof ServerPlayer sp) companions.travel.onDoorUsed(sp, hit.getBlockPos());
            return InteractionResult.PASS;     // just remembers which door you opened, so it may follow you through it
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (entity instanceof Allay al && hand == net.minecraft.world.InteractionHand.OFF_HAND && Arms.isShield(player.getItemInHand(hand))) {
                if (player instanceof ServerPlayer sp) {   // your game may already have shown it going over: put it right again
                    sp.inventoryMenu.sendAllDataToRemote();
                    var eq = new java.util.ArrayList<com.mojang.datafixers.util.Pair<net.minecraft.world.entity.EquipmentSlot, net.minecraft.world.item.ItemStack>>();
                    eq.add(com.mojang.datafixers.util.Pair.of(net.minecraft.world.entity.EquipmentSlot.MAINHAND, al.getMainHandItem().copy()));
                    sp.connection.send(new net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket(al.getId(), eq));
                }
                return InteractionResult.FAIL;        // the shield in your left hand is yours: it never goes to an allay
            }
            if (companions != null && Vultures.isVulture(entity)) return companions.vultures.interact(player, hand, entity);
            if (companions != null && companions.quest != null && player instanceof ServerPlayer sp && entity.entityTags().contains(Quest.BABY_HIT))
                return companions.quest.pickUp(sp) ? InteractionResult.SUCCESS : InteractionResult.PASS;
            if (companions != null && player instanceof ServerPlayer sp && entity instanceof Allay allay
                    && sp.isShiftKeyDown() && hand == net.minecraft.world.InteractionHand.MAIN_HAND && companions.isCompanionOf(allay, sp)) {
                net.minecraft.world.item.ItemStack h = sp.getMainHandItem();
                if (Arms.isWeapon(h) || Arms.isShield(h) || Arms.isBow(h)) companions.openGear(sp);   // crouch-click holding a sword, shield or bow: its gear
                else companions.openBag(sp);                                                     // else its bag
                return InteractionResult.SUCCESS;
            }
            if (companions != null && player instanceof ServerPlayer sp && entity instanceof Allay allay && companions.isCompanionOf(allay, sp)
                    && hand == net.minecraft.world.InteractionHand.MAIN_HAND && companions.arms.give(sp, allay, hand))
                return InteractionResult.SUCCESS;     // a sword, axe, mace, trident or shield: into its gear, to fight with
            if (companions != null && entity instanceof Allay allay && Arms.isView(allay.getMainHandItem()) && !player.getItemInHand(hand).isEmpty() && !companions.arms.busy(allay))
                allay.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.ItemStack.EMPTY);   // something to carry: the sword goes back in its bag and it takes it
            if (companions != null && entity instanceof Allay allay && Arms.holdsView(allay) && player.getItemInHand(hand).isEmpty())
                return InteractionResult.FAIL;        // its weapon and shield stay with it (take them out of its bag)
            if (companions != null && player instanceof ServerPlayer sp && entity instanceof Allay allay && companions.isCompanion(allay)
                    && sp.getItemInHand(hand).isDamageableItem()) {
                return InteractionResult.FAIL;       // a companion never takes your pickaxe, sword or armor when you click it by accident
            }
            if (companions != null && player instanceof ServerPlayer sp && entity instanceof Allay allay && !sp.getItemInHand(hand).isEmpty())
                companions.onGive(sp, allay);       // befriending: vanilla hands the item over, we bond right after
            return InteractionResult.PASS;
        });

        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
            dispatcher.register(Commands.literal("companion")
                    .executes(ctx -> { companions.status(ctx.getSource().getPlayerOrException()); return 1; })
                    .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.greedyString())
                            .executes(ctx -> { companions.rename(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "name")); return 1; })))
                    .then(Commands.literal("bag").executes(ctx -> { companions.openBag(ctx.getSource().getPlayerOrException()); return 1; }))
                    .then(Commands.literal("gear").executes(ctx -> { companions.openGear(ctx.getSource().getPlayerOrException()); return 1; }))
                    .then(Commands.literal("color").then(Commands.argument("color", StringArgumentType.word())
                            .executes(ctx -> { companions.setColor(ctx.getSource().getPlayerOrException(), StringArgumentType.getString(ctx, "color")); return 1; })))
                    .then(Commands.literal("places").executes(ctx -> { companions.listPlaces(ctx.getSource().getPlayerOrException()); return 1; }))
                    .then(Commands.literal("stay").executes(ctx -> { companions.setMode(ctx.getSource().getPlayerOrException(), "stay"); return 1; }))
                    .then(Commands.literal("follow").executes(ctx -> { companions.setMode(ctx.getSource().getPlayerOrException(), "follow"); return 1; })));
            dispatcher.register(Commands.literal("allaycompanions")
                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                    .then(Commands.literal("egg").executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        p.getInventory().add(companionEgg());
                        ctx.getSource().sendSuccess(() -> Component.literal("Allay Companion spawn egg given"), true);
                        return 1;
                    }))
                    .then(Commands.literal("reload").executes(ctx -> {
                        companions.reloadConfig();
                        ctx.getSource().sendSuccess(() -> Component.literal("Allay Companions config reloaded"), true);
                        return 1;
                    }))
                    .then(Commands.literal("minds").executes(ctx -> {
                        String r = companions.minds == null ? "Byxin Minds has not started yet." : companions.minds.status();
                        ctx.getSource().sendSuccess(() -> Component.literal(r), false);
                        return 1;
                    }))
                    .then(Commands.literal("quest")
                            .then(Commands.literal("build").executes(ctx -> {
                                var src = ctx.getSource();
                                if (companions.quest == null) companions.quest = new Quest(companions);
                                companions.quest.build(src.getLevel(), net.minecraft.core.BlockPos.containing(src.getPosition()));
                                src.sendSuccess(() -> Component.literal(companions.quest.status()), true);
                                return 1;
                            }))
                            .then(Commands.literal("probe").executes(ctx -> {
                                var src = ctx.getSource(); var lv = src.getLevel();
                                Verdon v = Verdon.of(lv.getChunkSource().randomState());
                                var at = net.minecraft.core.BlockPos.containing(src.getPosition());
                                String r = v == null ? "no verdon" : v.probe(at.getX(), at.getZ());
                                AllayCompanions.LOG.info("probe {} {}: {}", at.getX(), at.getZ(), r);
                                src.sendSuccess(() -> Component.literal(r), false);
                                return 1;
                            }))
                            .then(Commands.literal("tunnel").requires(src -> devTools()).executes(ctx -> {
                                // the vultures of the nearest site fly to the lair and break it open, as when the baby is brought home (testing)
                                var src = ctx.getSource();
                                if (companions.quest == null) companions.quest = new Quest(companions);
                                Quest.Site best = null; double bd = Double.MAX_VALUE;
                                for (Quest.Site s0 : companions.quest.sites) if (s0.dim.equals(src.getLevel().dimension().identifier().toString()) && s0.entrance.distSqr(net.minecraft.core.BlockPos.containing(src.getPosition())) < bd) { bd = s0.entrance.distSqr(net.minecraft.core.BlockPos.containing(src.getPosition())); best = s0; }
                                if (best == null) return 0;
                                companions.quest.vulturesOpen(src.getLevel(), best);
                                final Quest.Site fb = best;
                                src.sendSuccess(() -> Component.literal("tunnel at " + fb.entrance.toShortString()), false);
                                return 1;
                            }))
                            .then(Commands.literal("walk").requires(src -> devTools()).executes(ctx -> {
                                // walks the nearest gorge village from house to house and reports where it stops or needs a jump
                                var src = ctx.getSource(); var lv = src.getLevel();
                                Verdon v = Verdon.of(lv.getChunkSource().randomState());
                                if (v == null) return 0;
                                var at = net.minecraft.core.BlockPos.containing(src.getPosition());
                                Verdon.Massif best = null; double bd = 1e18;
                                for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
                                    Verdon.Massif m = v.cell(Math.floorDiv(at.getX(), v.cellSize()) + a, Math.floorDiv(at.getZ(), v.cellSize()) + b);
                                    if (m == Verdon.NONE) continue;
                                    double d = Math.hypot(m.sx - at.getX(), m.sz - at.getZ());
                                    if (d < bd) { bd = d; best = m; }
                                }
                                GorgeVillage.Plan vp = best == null ? null : GorgeVillage.plan(v, best, lv);
                                if (vp == null || vp.first == null) { src.sendSuccess(() -> Component.literal("no gorge village near here"), false); return 0; }
                                var r = GorgeVillage.walkReport(lv, vp);
                                String out = "walk: " + (r[0].isEmpty() ? "all houses reachable" : String.join(" | ", r[0])) + " ;; jumps: " + (r[1].isEmpty() ? "none" : String.join(" | ", r[1]));
                                LOG.info(out);
                                src.sendSuccess(() -> Component.literal(out), false);
                                return 1;
                            }))
                            .then(Commands.literal("gorge").executes(ctx -> {
                                // the nearest Verdon massif and its quest site (like /locate, but quick)
                                var src = ctx.getSource(); var lv = src.getLevel();
                                Verdon v = Verdon.of(lv.getChunkSource().randomState());
                                var at = net.minecraft.core.BlockPos.containing(src.getPosition());
                                if (v == null) { src.sendSuccess(() -> Component.literal("No canyon massifs in this dimension (or generateGorges is off)."), false); return 0; }
                                Verdon.Massif best = null; double bd = 1e18;
                                for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) {
                                    Verdon.Massif m = v.cell(Math.floorDiv(at.getX(), v.cellSize()) + a, Math.floorDiv(at.getZ(), v.cellSize()) + b);
                                    if (m == Verdon.NONE) continue;
                                    double d = Math.hypot(m.sx - at.getX(), m.sz - at.getZ());
                                    if (d < bd) { bd = d; best = m; }
                                }
                                if (best == null) { src.sendSuccess(() -> Component.literal("No canyon massif near here."), false); return 0; }
                                Verdon.Massif fb = best;
                                GorgeStructure.Piece pc = fb.peaks.length == 0 ? null : GorgeStructure.piece(v, fb, lv.getMinY(), lv.getMaxY());
                                String r = String.format(java.util.Locale.ROOT, "Verdon massif at %d %d (radius %d, +%d), gorge from %d %d to %d %d, quest site %d %d, %d peaks; Wizard's lair %s",
                                        (int) fb.cx, (int) fb.cz, (int) fb.R, (int) fb.H, (int) fb.ex0, (int) fb.ez0, (int) fb.ex1, (int) fb.ez1, (int) fb.sx, (int) fb.sz, fb.peaks.length,
                                        pc == null ? "none" : pc.lx + " " + pc.ly + " " + pc.lz);
                                GorgeVillage.Plan vp = GorgeVillage.ENABLED ? GorgeVillage.plan(v, fb, lv) : null;
                                String r2 = r + (vp != null && vp.first != null ? "; gorge village at " + vp.first.getX() + " " + vp.first.getY() + " " + vp.first.getZ() + " (middle " + vp.mid.getX() + " " + vp.mid.getZ() + ", axis " + String.format(java.util.Locale.ROOT, "%.3f %.3f", vp.tx, vp.tz) + ", " + vp.wood + ")" : "; no gorge village (" + GorgeVillage.why + ")");
                                AllayCompanions.LOG.info(r2);
                                src.sendSuccess(() -> Component.literal(r2), false);
                                return 1;
                            }))
                            .then(Commands.literal("status").executes(ctx -> {
                                if (companions.quest == null) companions.quest = new Quest(companions);
                                String r = companions.quest.status();
                                ctx.getSource().sendSuccess(() -> Component.literal(r), false);
                                return 1;
                            })))
                    .then(Commands.literal("film").requires(src -> devTools()).then(Commands.argument("args", StringArgumentType.greedyString()).executes(ctx -> {
                        var src = ctx.getSource();
                        if (companions.quest == null) companions.quest = new Quest(companions);
                        if (film == null || film.c != companions) film = new FilmScenes(companions);
                        String[] a = StringArgumentType.getString(ctx, "args").trim().split("\\s+");
                        String r;
                        try {
                            r = switch (a[0]) {
                                case "arena" -> film.arena(src.getLevel(), Integer.parseInt(a[1]), a[2].equals("auto") ? FilmScenes.AUTO : Integer.parseInt(a[2]), Integer.parseInt(a[3]));
                                case "scene" -> a.length > 2 ? film.scene(a[1], Float.parseFloat(a[2])) : film.scene(a[1]);
                                case "labels" -> { film.labels = a.length < 2 || !a[1].equals("off"); yield "labels " + (film.labels ? "on" : "off"); }
                                case "look" -> { film.look(Float.parseFloat(a[1])); yield "hero looks " + a[1]; }
                                case "lair" -> film.lair(src.getLevel(), net.minecraft.core.BlockPos.containing(src.getPosition()), a.length > 1 && a[1].equals("fight"));
                                case "done" -> film.done();
                                case "place" -> film.place(src.getLevel(), Integer.parseInt(a[1]), Integer.parseInt(a[2]), a.length > 3 ? Integer.valueOf(a[3]) : null);
                                case "status" -> film.status();
                                case "templates" -> Terraces.listTemplates(a.length > 1 ? a[1] : "");
                                case "heights" -> Terraces.heights(src.getLevel(), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]), a.length > 4 ? Integer.parseInt(a[4]) : 8);
                                case "terrace" -> Terraces.gallery(src.getLevel(), Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]), a[4], java.util.Arrays.asList(a).subList(5, a.length));
                                case "watch" -> film.watch();
                                case "hit" -> film.hit(src.getLevel(), a.length > 1 ? a[1] : "iron_golem", net.minecraft.core.BlockPos.containing(src.getPosition()));
                                case "trialtest" -> film.trialTest(src.getLevel(), net.minecraft.core.BlockPos.containing(src.getPosition()), a.length > 1 ? a[1] : "minecraft:trial_chamber/melee/zombie/normal");
                                default -> "film arena x y z | scene zombies|skeletons|creeper|village|herd|clear | look yaw | lair [fight] | done";
                            };
                        } catch (Exception e) { r = "film: " + e; LOG.error("film command", e); }
                        String out = r;
                        LOG.info("Allay Companions film: {}", out);
                        src.sendSuccess(() -> Component.literal(out), false);
                        return 1;
                    })))
                    .then(Commands.literal("selftest").requires(src -> devTools()).executes(ctx -> {
                        companions.startSelfTest();
                        ctx.getSource().sendSuccess(() -> Component.literal("Allay Companions self-test started (see server log)"), true);
                        return 1;
                    }))
                    .then(Commands.literal("debug").then(Commands.argument("q", StringArgumentType.greedyString()).executes(ctx -> {
                        String r = companions.debug(StringArgumentType.getString(ctx, "q"));
                        ctx.getSource().sendSuccess(() -> Component.literal(r), false);
                        return 1;
                    })))
                    // for recording trailers with a remote-controlled client: performs the real interaction server-side
                    .then(Commands.literal("demo").requires(src -> devTools()).then(Commands.argument("what", StringArgumentType.word()).then(Commands.argument("player", StringArgumentType.word()).executes(ctx -> {
                        String r = companions.demo(StringArgumentType.getString(ctx, "what"), StringArgumentType.getString(ctx, "player"));
                        ctx.getSource().sendSuccess(() -> Component.literal(r), false);
                        return 1;
                    }))))
                    .then(Commands.literal("spirits")
                            .then(Commands.literal("place").executes(ctx -> {
                                int n = companions.placeSpirits();
                                ctx.getSource().sendSuccess(() -> Component.literal("Placed " + n + " spirit allays"), true);
                                return n;
                            }))
                            .then(Commands.literal("here").executes(ctx -> {
                                companions.addSpiritHere(ctx.getSource().getPlayerOrException());
                                ctx.getSource().sendSuccess(() -> Component.literal("Spirit allay placed and saved in the config"), true);
                                return 1;
                            }))));
        });
        LOG.info("Allay Companions loaded");
    }

    static MinecraftServer serverOf(ServerPlayer p) {
        return p.level().getServer();
    }

    /** The Allay Companion spawn egg: a vanilla allay egg (so plain clients still see an egg) with our own look. */
    public static net.minecraft.world.item.ItemStack companionEgg() {
        var st = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ALLAY_SPAWN_EGG);
        st.set(net.minecraft.core.component.DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.parse("allay_companions:companion_egg"));
        st.set(net.minecraft.core.component.DataComponents.ITEM_NAME, Component.literal("Allay Companion Spawn Egg"));
        var tag = new net.minecraft.nbt.CompoundTag(); tag.putBoolean("allay_companions_egg", true);
        st.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(tag));
        return st;
    }
    public static boolean isCompanionEgg(net.minecraft.world.item.ItemStack st) {
        var cd = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return st.is(net.minecraft.world.item.Items.ALLAY_SPAWN_EGG) && cd != null && cd.copyTag().getBooleanOr("allay_companions_egg", false);
    }
}
