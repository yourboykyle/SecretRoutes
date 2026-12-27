package xyz.yourboykyle.secretroutes.recorder.relpay;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.BlockDelta;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;
import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class ReplayManager {
    private static final List<ReplayController> ACTIVE = new ArrayList<>();

    private ReplayManager() {
    }

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(_ -> tick());
    }

    public static void tick() {
        for (int i = ACTIVE.size() - 1; i >= 0; i--) {
            ReplayController r = ACTIVE.get(i);
            r.tick();
            if (r.player().isRemoved()) ACTIVE.remove(i);
        }
    }

    public static ReplayController start(ServerPlayer requester, Recording rec, Vec3 anchor, Rotations rotation) {
        return startWithMode(requester, List.of(rec), anchor, rotation, ReplayController.Mode.MAIN, true, null);
    }

    public static ReplayController startGhost(ServerPlayer requester, Recording rec, Vec3 anchor, Rotations rotation) {
        return startWithMode(requester, List.of(rec), anchor, rotation, ReplayController.Mode.GHOST, false, null);
    }

    public static ReplayController startGhostRoute(
            ServerPlayer requester, RoomRoutes model, Vec3 anchor, Rotations rotation
    ) {
        return startFullRoute(requester, model, anchor, rotation, ReplayController.Mode.GHOST_ROUTE, -1, null);
    }

    public static List<Recording> collectRouteSequence(RoomRoutes model, int overrideStep, Recording overrideRec) {
        if (model == null) return List.of();
        return model.stepNumbers().stream()
                .sorted()
                .map(step -> (overrideRec != null && step == overrideStep)
                        ? Optional.of(overrideRec)
                        : model.selectedOrDefault(step))
                .flatMap(Optional::stream)
                .toList();
    }

    public static ReplayController startFullRoute(
            ServerPlayer requester, RoomRoutes model, Vec3 anchor, Rotations rotation,
            ReplayController.Mode mode, int overrideStep, Recording overrideRec
    ) {
        if (requester == null || model == null) return null;
        List<Recording> sequence = collectRouteSequence(model, overrideStep, overrideRec);
        if (sequence.isEmpty()) return null;

        ReplayController.Mode effectiveMode = mode == null ? ReplayController.Mode.GHOST_ROUTE : mode;
        boolean worldMode = !effectiveMode.isGhost();
        if (worldMode) stopAll();

        MinecraftServer server = requester.level().getServer();
        String activeRoom = RouteRecorder.activeRoom();
        if (server != null && activeRoom != null && worldMode) {
            DungeonWorldLoader.resetDimensionToCleanRoom(server, activeRoom);
        }

        var ctx = DungeonWorldLoader.loadedContext();
        Vec3 effectiveAnchor = (anchor == null || anchor.equals(Vec3.ZERO)) && ctx != null ? ctx.defaultAnchor() : anchor;
        Rotations effectiveRot = rotation == null ? Rotations.NONE : rotation;
        Runnable cleanupChain = (server != null && activeRoom != null && worldMode)
                ? () -> DungeonWorldLoader.resetDimensionToCleanRoom(server, activeRoom)
                : null;

        return startWithMode(requester, sequence, effectiveAnchor, effectiveRot, effectiveMode, false, cleanupChain);
    }

    public static void startStepChain(
            ServerPlayer requester, RoomRoutes model, int targetStep,
            Vec3 anchor, Rotations rotation, ReplayController.Mode mode
    ) {
        startStepChain(requester, model, targetStep, null, anchor, rotation, mode);
    }

    public static void startStepChain(
            ServerPlayer requester, RoomRoutes model, int targetStep, Recording targetOverride,
            Vec3 anchor, Rotations rotation, ReplayController.Mode mode
    ) {
        if (requester == null || model == null) return;
        ReplayController.Mode effectiveMode = mode == null ? ReplayController.Mode.MAIN : mode;
        if (effectiveMode == ReplayController.Mode.GHOST_ROUTE) {
            startFullRoute(requester, model, anchor, rotation, effectiveMode, targetStep, targetOverride);
            return;
        }

        stopAll();

        boolean worldMode = !effectiveMode.isGhost();
        MinecraftServer server = requester.level().getServer();
        String activeRoom = RouteRecorder.activeRoom();
        if (server != null && activeRoom != null && worldMode) {
            DungeonWorldLoader.resetDimensionToCleanRoom(server, activeRoom);
        }

        var ctx = DungeonWorldLoader.loadedContext();
        Vec3 effectiveAnchor = (anchor == null || anchor.equals(Vec3.ZERO)) && ctx != null ? ctx.defaultAnchor() : anchor;
        Rotations effectiveRot = rotation == null ? Rotations.NONE : rotation;

        if (requester.level() instanceof ServerLevel sl && worldMode) {
            for (int s = 0; s < targetStep; s++) {
                model.selectedOrDefault(s).ifPresent(prior -> {
                    for (BlockDelta delta : prior.blockDeltas()) {
                        Vec3 worldPos = RoomRoutes.toWorld(effectiveAnchor, effectiveRot,
                                delta.dx(), delta.dy(), delta.dz());
                        BlockPos pos = new BlockPos(
                                (int) Math.round(worldPos.x), (int) Math.round(worldPos.y), (int) Math.round(worldPos.z));
                        sl.setBlock(pos, RouteStorage.decodeBlockState(delta.blockStateString()), 3);
                    }
                });
            }
        }

        Runnable cleanupChain = (server != null && activeRoom != null && worldMode)
                ? () -> DungeonWorldLoader.resetDimensionToCleanRoom(server, activeRoom)
                : null;

        Optional.ofNullable(targetOverride)
                .or(() -> model.selectedOrDefault(targetStep))
                .ifPresentOrElse(
                        target -> startWithMode(requester, List.of(target), effectiveAnchor, effectiveRot, effectiveMode, false, cleanupChain),
                        () -> {
                            if (cleanupChain != null) cleanupChain.run();
                        }
                );
    }

    public static void stopAll() {
        List.copyOf(ACTIVE).forEach(ReplayController::stop);
        ACTIVE.clear();
    }

    public static List<ReplayController> active() {
        return List.copyOf(ACTIVE);
    }

    private static ReplayController startWithMode(
            ServerPlayer requester, List<Recording> recordings, Vec3 anchor, Rotations rotation,
            ReplayController.Mode mode, boolean replaceExisting, Runnable onChainDone
    ) {
        if (replaceExisting) stopAll();
        ReplayController rc = new ReplayController(requester, recordings, anchor, rotation, mode, _ -> {
            if (onChainDone != null) onChainDone.run();
        });
        ACTIVE.add(rc);
        return rc;
    }
}
