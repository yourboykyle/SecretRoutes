package xyz.yourboykyle.secretroutes.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.AnchorMode;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.SecretType;
import xyz.yourboykyle.secretroutes.recorder.data.RouteExporter;
import xyz.yourboykyle.secretroutes.recorder.recording.DungeonRouteTools;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayController;
import xyz.yourboykyle.secretroutes.recorder.relpay.ReplayManager;
import xyz.yourboykyle.secretroutes.recorder.ui.RecordingHud;
import xyz.yourboykyle.secretroutes.recorder.ui.RecordingScreen;
import xyz.yourboykyle.secretroutes.recorder.ui.RoutePreviewRenderer;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;
import xyz.yourboykyle.secretroutes.recorder.world.RecorderSecrets;
import xyz.yourboykyle.secretroutes.recorder.world.RoomNameMapper;

import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Consumer;

public final class DungeonRouteCommand {
    private static final SuggestionProvider<FabricClientCommandSource> ROOM_SUGGESTIONS =
            (ctx, builder) -> {
                RoomNameMapper.getSuggestions(builder.getRemaining()).forEach(builder::suggest);
                return builder.buildFuture();
            };
    private static final SuggestionProvider<FabricClientCommandSource> SECRET_SUGGESTIONS =
            (ctx, builder) -> {
                SecretType.allIds().forEach(builder::suggest);
                return builder.buildFuture();
            };

    private DungeonRouteCommand() {
    }

    public static void register(CommandDispatcher<FabricClientCommandSource> d) {
        d.register(ClientCommands.literal("srr")
                .executes(c -> sendHelp(c.getSource()))
                .then(ClientCommands.literal("help").executes(c -> sendHelp(c.getSource())))
                .then(ClientCommands.literal("load")
                        .then(ClientCommands.argument("worldname", StringArgumentType.greedyString())
                                .suggests(ROOM_SUGGESTIONS)
                                .executes(c -> loadRoom(c.getSource(), StringArgumentType.getString(c, "worldname")))))
                .then(ClientCommands.literal("unload").executes(c -> unloadRoom(c.getSource())))
                .then(ClientCommands.literal("diag").executes(c -> run(p -> {
                    var server = Minecraft.getInstance().getSingleplayerServer();
                    boolean ready = DungeonWorldLoader.dimensionReady(server);
                    RecordingUtil.info(p, "dim " + DungeonWorldLoader.ROUTE_DIMENSION.identifier() + ": " + (ready ? "ready" : "missing"));
                    RecordingUtil.info(p, "room: " + RouteRecorder.activeRoom());
                    RecordingUtil.info(p, "bounds: " + Arrays.toString(DungeonWorldLoader.roomBounds()));
                })))

                .then(ClientCommands.literal("start").executes(c -> run(RouteRecorder::start)))
                .then(ClientCommands.literal("startchain")
                        .executes(c -> run(RouteRecorder::startFromChain))
                        .then(ClientCommands.argument("step", IntegerArgumentType.integer(0))
                                .executes(c -> run(p -> RouteRecorder.startFromChain(p, IntegerArgumentType.getInteger(c, "step"))))))
                .then(ClientCommands.literal("stop").executes(c -> run(RouteRecorder::stop)))
                .then(ClientCommands.literal("pause").executes(c -> run(RouteRecorder::togglePause)))
                .then(ClientCommands.literal("status").executes(c -> run(RouteRecorder::status)))
                .then(ClientCommands.literal("items").executes(c -> run(DungeonRouteTools::giveRecordingInventory)))
                .then(ClientCommands.literal("savehotbar").executes(c -> run(DungeonRouteTools::saveHotbar)))
                .then(ClientCommands.literal("resethotbar").executes(c -> run(DungeonRouteTools::resetHotbar)))

                .then(ClientCommands.literal("speed")
                        .executes(c -> {
                            int s = SRMConfig.get().recorderPlayerSpeed;
                            RecordingUtil.feedback(c.getSource(),
                                    "speed " + s + "% (" + String.format(Locale.ROOT, "%.2fx", s / 100.0) + ")",
                                    ChatFormatting.AQUA);
                            return 1;
                        })
                        .then(ClientCommands.literal("reset").executes(c -> run(p -> setPlayerSpeed(p, 400))))
                        .then(ClientCommands.argument("value", IntegerArgumentType.integer(50, 1000))
                                .executes(c -> run(p -> setPlayerSpeed(p, IntegerArgumentType.getInteger(c, "value"))))))
                .then(ClientCommands.literal("autostep")
                        .executes(c -> run(p -> setAutostep(p, !SRMConfig.get().recorderAutostepTalisman)))
                        .then(ClientCommands.literal("on").executes(c -> run(p -> setAutostep(p, true))))
                        .then(ClientCommands.literal("off").executes(c -> run(p -> setAutostep(p, false)))))

                .then(ClientCommands.literal("gui").executes(c -> {
                    Minecraft mc = Minecraft.getInstance();
                    mc.execute(() -> mc.gui.setScreen(new RecordingScreen(mc.gui.screen())));
                    return 1;
                }))
                .then(ClientCommands.literal("hud").executes(c -> {
                    RecordingHud.toggle();
                    RecordingUtil.feedback(c.getSource(), "hud " + (RecordingHud.visible() ? "on" : "off"), ChatFormatting.GREEN);
                    return 1;
                }))
                .then(ClientCommands.literal("preview")
                        .executes(c -> {
                            RoutePreviewRenderer.toggle();
                            RecordingUtil.feedback(c.getSource(), "preview " + (RoutePreviewRenderer.enabled() ? "on" : "off"), ChatFormatting.GREEN);
                            return 1;
                        })
                        .then(ClientCommands.literal("step").executes(c -> {
                            RoutePreviewRenderer.setScope(RoutePreviewRenderer.Scope.STEP);
                            RecordingUtil.feedback(c.getSource(), "preview: step", ChatFormatting.GREEN);
                            return 1;
                        }))
                        .then(ClientCommands.literal("all").executes(c -> {
                            RoutePreviewRenderer.setScope(RoutePreviewRenderer.Scope.ALL);
                            RecordingUtil.feedback(c.getSource(), "preview: all", ChatFormatting.GREEN);
                            return 1;
                        }))
                        .then(ClientCommands.literal("secrets").executes(c -> {
                            RecorderSecrets.toggleOverlays();
                            RecordingUtil.feedback(c.getSource(), "secret overlays " + (RecorderSecrets.renderOverlays() ? "on" : "off"), ChatFormatting.GREEN);
                            return 1;
                        })))
                .then(ClientCommands.literal("export").executes(c -> run(p -> {
                    RoomRoutes routes = RouteRecorder.routes();
                    if (routes == null) {
                        RecordingUtil.err(p, "no room");
                        return;
                    }
                    try {
                        var path = RouteExporter.exportRoom(routes);
                        RecordingUtil.ok(p, "exported " + routes.room() + " -> " + path.getFileName());
                    } catch (Exception e) {
                        RecordingUtil.err(p, "export failed: " + e.getMessage());
                    }
                })))

                .then(ClientCommands.literal("next").executes(c -> run(RouteRecorder::nextStep)))
                .then(ClientCommands.literal("prev").executes(c -> run(RouteRecorder::prevStep)))
                .then(ClientCommands.literal("flip").executes(c -> run(RouteRecorder::flip)))
                .then(ClientCommands.literal("step")
                        .then(ClientCommands.argument("n", IntegerArgumentType.integer(0))
                                .executes(c -> run(p -> RouteRecorder.setStep(p, IntegerArgumentType.getInteger(c, "n"))))))
                .then(ClientCommands.literal("anchor")
                        .then(ClientCommands.argument("mode", IntegerArgumentType.integer(0, 4))
                                .executes(c -> run(p -> RouteRecorder.setAnchor(p, AnchorMode.fromIndex(IntegerArgumentType.getInteger(c, "mode")))))))

                .then(ClientCommands.literal("secret")
                        .executes(c -> run(p -> secret(p, SecretType.INTERACT)))
                        .then(ClientCommands.argument("type", StringArgumentType.word())
                                .suggests(SECRET_SUGGESTIONS)
                                .executes(c -> run(p -> {
                                    String raw = StringArgumentType.getString(c, "type");
                                    SecretType.fromId(raw).ifPresentOrElse(
                                            type -> secret(p, type),
                                            () -> RecordingUtil.err(p, "unknown secret: " + raw)
                                    );
                                }))))

                .then(ClientCommands.literal("replay")
                        .executes(c -> run(p -> replayStep(p, RouteRecorder.currentStep())))
                        .then(ClientCommands.argument("step", IntegerArgumentType.integer(0))
                                .executes(c -> run(p -> replayStep(p, IntegerArgumentType.getInteger(c, "step")))))
                        .then(ClientCommands.literal("route")
                                .executes(c -> run(p -> replayRoute(p, ReplayController.Mode.MAIN))))
                        .then(ClientCommands.literal("ghost")
                                .executes(c -> run(p -> replayRoute(p, ReplayController.Mode.GHOST_ROUTE)))
                                .then(ClientCommands.argument("step", IntegerArgumentType.integer(0))
                                        .executes(c -> run(p -> replayGhostStep(p, IntegerArgumentType.getInteger(c, "step"))))))
                        .then(ClientCommands.literal("pause").executes(c -> run(p -> {
                            var active = ReplayManager.active();
                            active.forEach(ReplayController::pause);
                            RecordingUtil.warn(p, "paused " + active.size());
                        })))
                        .then(ClientCommands.literal("resume").executes(c -> run(p -> {
                            var active = ReplayManager.active();
                            active.forEach(ReplayController::resume);
                            RecordingUtil.ok(p, "resumed " + active.size());
                        })))
                        .then(ClientCommands.literal("speed")
                                .then(ClientCommands.argument("x", DoubleArgumentType.doubleArg(0.1, 5.0))
                                        .executes(c -> run(p -> {
                                            float x = (float) DoubleArgumentType.getDouble(c, "x");
                                            ReplayManager.active().forEach(r -> r.setSpeed(x));
                                            RecordingUtil.accent(p, "speed x" + x);
                                        }))))
                        .then(ClientCommands.literal("stop").executes(c -> run(p -> {
                            ReplayManager.stopAll();
                            DungeonRouteTools.giveRecordingInventory(p);
                            RecordingUtil.info(p, "replays stopped");
                        })))
                        .then(ClientCommands.literal("tp").executes(c -> run(p -> {
                            var active = ReplayManager.active();
                            if (active.isEmpty()) return;
                            var e = active.getFirst().player();
                            p.teleportTo(e.getX(), e.getY(), e.getZ());
                            RecordingUtil.accent(p, "teleported");
                        }))))

                .then(ClientCommands.literal("replayitems").executes(c -> run(DungeonRouteTools::giveReplayInventory)))
        );

        registerLoadWorldAlias(d, "loadWorld");
        registerLoadWorldAlias(d, "loadworld");
    }

    private static int sendHelp(FabricClientCommandSource src) {
        RecordingUtil.feedback(src, "SRM Route Recorder", ChatFormatting.AQUA);
        RecordingUtil.feedback(src, "/srr load <room> | unload", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr start | startchain [step] | pause | stop", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr next | prev | step <n> | flip | anchor <0-4>", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr speed [50-1000|reset] | autostep [on|off]", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr savehotbar | resethotbar | items | replayitems", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr replay [step|route|ghost [step]|pause|resume|speed|tp|stop]", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr gui | hud | preview [step|all|secrets] | export", ChatFormatting.GRAY);
        RecordingUtil.feedback(src, "/srr secret [type] | status", ChatFormatting.GRAY);
        return 1;
    }

    private static void registerLoadWorldAlias(CommandDispatcher<FabricClientCommandSource> d, String literal) {
        d.register(ClientCommands.literal(literal)
                .then(ClientCommands.argument("worldname", StringArgumentType.greedyString())
                        .suggests(ROOM_SUGGESTIONS)
                        .executes(c -> loadRoom(c.getSource(), StringArgumentType.getString(c, "worldname")))));
    }

    private static int loadRoom(FabricClientCommandSource src, String rawInput) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return 0;

        var resolved = RoomNameMapper.resolve(rawInput);
        RecordingUtil.feedback(src, "loading " + resolved.drmName(), ChatFormatting.GRAY);

        DungeonWorldLoader.loadRouteAsync(mc, server, mc.player.getUUID(), resolved.drmName(),
                new DungeonWorldLoader.Callback() {
                    @Override
                    public void onSuccess(String routeName, int placedBlocks, BlockPos landingPos) {
                        RecordingUtil.feedback(src, "loaded " + routeName + " (" + placedBlocks + ")", ChatFormatting.GREEN);
                    }

                    @Override
                    public void onFailure(String errorMessage) {
                        RecordingUtil.error(src, "load failed: " + errorMessage);
                    }
                });
        return 1;
    }

    private static int unloadRoom(FabricClientCommandSource src) {
        return run(p -> {
            ReplayManager.stopAll();
            DungeonWorldLoader.clear();
            DungeonRouteTools.clearPlayerModifiers(p);
            RecordingUtil.info(p, "world cleared");
        });
    }

    private static void setPlayerSpeed(ServerPlayer p, int speed) {
        int clamped = Math.clamp(speed, 50, 1000);
        SRMConfig.get().recorderPlayerSpeed = clamped;
        SRMConfig.HANDLER.save();
        DungeonRouteTools.syncPlayerState(p);
        RecordingUtil.ok(p, "speed " + clamped + "% (" + String.format(Locale.ROOT, "%.2fx", clamped / 100.0) + ")");
    }

    private static void setAutostep(ServerPlayer p, boolean enabled) {
        SRMConfig.get().recorderAutostepTalisman = enabled;
        SRMConfig.HANDLER.save();
        DungeonRouteTools.syncPlayerState(p);
        RecordingUtil.ok(p, "autostep " + (enabled ? "on" : "off"));
    }

    private static void secret(ServerPlayer p, SecretType type) {
        Vec3 eye = p.getEyePosition();
        BlockHitResult hit = p.level().clip(new ClipContext(
                eye, eye.add(p.getLookAngle().scale(8)), ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, p));
        if (hit.getType() == HitResult.Type.MISS) return;
        RouteRecorder.recordSecret(p, type, hit.getBlockPos());
    }

    private static void replayStep(ServerPlayer p, int step) {
        RoomRoutes routes = RouteRecorder.routes();
        if (routes == null) {
            RecordingUtil.err(p, "no room");
            return;
        }
        routes.selectedOrDefault(step).ifPresentOrElse(
                rec -> {
                    ReplayManager.start(p, rec, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation());
                    DungeonRouteTools.giveReplayInventory(p);
                    RecordingUtil.accent(p, "replay #" + rec.id() + " step " + step + " (" + rec.durationSeconds() + "s)");
                },
                () -> RecordingUtil.info(p, "no take on step " + step)
        );
    }

    private static void replayRoute(ServerPlayer p, ReplayController.Mode mode) {
        RoomRoutes routes = RouteRecorder.routes();
        if (routes == null) {
            RecordingUtil.err(p, "no room");
            return;
        }
        ReplayController rc = ReplayManager.startFullRoute(
                p, routes, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation(), mode, -1, null);
        if (rc == null) {
            RecordingUtil.info(p, "no recordings in room");
            return;
        }
        if (!mode.isGhost()) DungeonRouteTools.giveReplayInventory(p);
        RecordingUtil.accent(p, (mode.isGhost() ? "ghost " : "") + "replay route (" + rc.sequenceSize() + " steps)");
    }

    private static void replayGhostStep(ServerPlayer p, int step) {
        RoomRoutes routes = RouteRecorder.routes();
        if (routes == null) {
            RecordingUtil.err(p, "no room");
            return;
        }
        routes.selectedOrDefault(step).ifPresentOrElse(
                rec -> {
                    ReplayManager.startGhost(p, rec, RouteRecorder.activeAnchor(), RouteRecorder.appliedRotation());
                    RecordingUtil.accent(p, "ghost #" + rec.id() + " step " + step + " (" + rec.durationSeconds() + "s)");
                },
                () -> RecordingUtil.info(p, "no take on step " + step)
        );
    }

    private static int run(Consumer<ServerPlayer> action) {
        Minecraft mc = Minecraft.getInstance();
        MinecraftServer server = mc.getSingleplayerServer();
        if (server == null || mc.player == null) return 0;
        UUID id = mc.player.getUUID();
        server.execute(() -> {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) action.accept(p);
        });
        return 1;
    }
}
