package xyz.yourboykyle.secretroutes.recorder.recording;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData;
import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;
import xyz.yourboykyle.secretroutes.recorder.world.DungeonWorldLoader;
import xyz.yourboykyle.secretroutes.recorder.world.RecorderSecrets;

import java.util.*;

public final class RouteRecorder {

    public enum Mode {
        IDLE,
        RECORDING,
        PAUSED
    }

    private static final Rotations[] CARDINAL = {
            Rotations.NORTH, Rotations.SOUTH, Rotations.WEST, Rotations.EAST
    };

    private static final Map<BlockPos, BlockState> RECORD_ORIGINAL_BLOCKS = new LinkedHashMap<>();
    private static Mode mode = Mode.IDLE;
    private static String room;
    private static RoomRoutes routes;
    private static RecordingSession session;
    private static int currentStep;

    private static Rotations baseRotation = Rotations.NONE;
    private static Rotations appliedRotation = Rotations.NONE;
    private static int flipState;
    private static RouteData.AnchorMode anchorMode = RouteData.AnchorMode.CLAY;
    private static Vec3 clayPos = Vec3.ZERO;
    private static Vec3 activeAnchor = Vec3.ZERO;
    private static List<Vec3> corners = List.of(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, Vec3.ZERO);
    private static ServerLevel recordLevel;

    private RouteRecorder() {
    }

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (active()) server
                    .getPlayerList()
                    .getPlayers()
                    .forEach(session::tick);
        });
    }

    public static void trackBlockChange(ServerLevel level, BlockPos pos, BlockState newState) {
        BlockPos imm = pos.immutable();
        BlockState oldState = level.getBlockState(imm);
        if (active()) {
            recordLevel = level;
            RECORD_ORIGINAL_BLOCKS.putIfAbsent(imm, oldState);
            session.recordBlockDelta(imm, newState);
        }
        level.setBlock(imm, newState, 3);
        level.sendBlockUpdated(imm, oldState, newState, 3);
    }

    public static void restoreRecordingWorld() {
        if (recordLevel != null && !RECORD_ORIGINAL_BLOCKS.isEmpty()) {
            List<Map.Entry<BlockPos, BlockState>> entries = new ArrayList<>(RECORD_ORIGINAL_BLOCKS.entrySet());
            Collections.reverse(entries);
            for (var e : entries) {
                BlockState cur = recordLevel.getBlockState(e.getKey());
                recordLevel.setBlock(e.getKey(), e.getValue(), 3);
                recordLevel.sendBlockUpdated(e.getKey(), cur, e.getValue(), 3);
            }
        }
        RECORD_ORIGINAL_BLOCKS.clear();
        recordLevel = null;
    }

    public static void onRouteLoaded(ServerPlayer p) {
        mode = Mode.IDLE;
        session = null;
        currentStep = 0;
        RECORD_ORIGINAL_BLOCKS.clear();
        recordLevel = null;
        DungeonRouteTools.clearMemory();
        room = DungeonWorldLoader.activeRouteName();
        routes = RoomRoutes.load(room);
        ServerLevel level = p.level();
        analyzeRoom(level);
        RecorderSecrets.respawnEntities(level);
        DungeonRouteTools.giveRecordingInventory(p);
        RecordingUtil.ok(p, "loaded " + room + " (" + routes.stepNumbers().size() + " steps)");
    }

    public static void reset() {
        restoreRecordingWorld();
        DungeonRouteTools.clearMemory();
        RecorderSecrets.clearEntities();
        mode = Mode.IDLE;
        session = null;
        routes = null;
        room = null;
        currentStep = 0;
    }

    public static void start(ServerPlayer p) {
        startInternal(p, true);
    }

    public static void startFromChain(ServerPlayer p) {
        startFromChain(p, currentStep);
    }

    public static void startFromChain(ServerPlayer p, int targetStep) {
        if (room == null || routes == null) {
            RecordingUtil.err(p, "no room");
            return;
        }
        int step = Math.max(0, targetStep);
        ServerLevel level = p.level();

        DungeonWorldLoader.resetDimensionToCleanRoom(level.getServer(), room);

        if (!analyzeRoom(level)) {
            RecordingUtil.err(p, "anchor not found");
            return;
        }

        RECORD_ORIGINAL_BLOCKS.clear();
        recordLevel = level;

        for (int s = 0; s < step; s++) {
            routes.selectedOrDefault(s).ifPresent(prior -> {
                for (RouteData.BlockDelta delta : prior.blockDeltas()) {
                    Vec3 worldPos = RoomRoutes.toWorld(activeAnchor, appliedRotation,
                            delta.dx(), delta.dy(), delta.dz());

                    BlockPos pos = new BlockPos(
                            (int) Math.round(worldPos.x),
                            (int) Math.round(worldPos.y),
                            (int) Math.round(worldPos.z));

                    BlockState oldState = level.getBlockState(pos);

                    BlockState newState = RouteStorage
                            .decodeBlockState(delta.blockStateString());

                    RECORD_ORIGINAL_BLOCKS.putIfAbsent(pos, oldState);
                    level.setBlock(pos, newState, 3);
                    level.sendBlockUpdated(pos, oldState, newState, 3);
                }
            });
        }

        if (step > 0) {
            routes.selectedOrDefault(step - 1).ifPresent(prev -> {
                if (!prev.frames().isEmpty()) {
                    RouteData.Frame last = prev.frames().getLast();
                    Vec3 endWorld = RoomRoutes.toWorld(
                            activeAnchor,
                            appliedRotation,
                            last.x(), last.y(), last.z()
                    );
                    p.teleportTo(level,
                            endWorld.x, endWorld.y, endWorld.z,
                            Set.of(), last.yaw(), last.pitch(),
                            false);
                }
            });
        }

        currentStep = step;
        startInternal(p, false);
    }

    private static void startInternal(ServerPlayer p, boolean clearRollbackJournal) {
        if (room == null) {
            RecordingUtil.err(p, "no room");
            return;
        }

        if (!analyzeRoom(p.level())) {
            RecordingUtil.err(p, "anchor not found");
            return;
        }

        if (p.isSpectator()) {
            p.setGameMode(GameType.SURVIVAL);
            p.getAbilities().mayfly = true;
            p.onUpdateAbilities();
        }
        DungeonRouteTools.syncPlayerState(p);

        if (clearRollbackJournal) RECORD_ORIGINAL_BLOCKS.clear();
        recordLevel = p.level();

        String prof = routes != null
                ? routes.activeProfile()
                : RouteData.DEFAULT_PROFILE;

        session = new RecordingSession(room, prof, currentStep, appliedRotation, activeAnchor);
        mode = Mode.RECORDING;
        RecordingUtil.ok(p, "recording step " + currentStep);
    }

    public static void stop(ServerPlayer p) {
        if (mode == Mode.IDLE) return;

        saveCurrentSession(p, true);
        restoreRecordingWorld();
        DungeonRouteTools.clearMemory();

        if (SRMConfig.get().recorderSwitchToReplayOnStop) {
            DungeonRouteTools.giveReplayInventory(p);
        } else {
            DungeonRouteTools.giveRecordingInventory(p);
        }
    }

    public static void togglePause(Player p) {
        if (mode == Mode.IDLE) return;

        mode = (mode == Mode.RECORDING)
                ? Mode.PAUSED
                : Mode.RECORDING;

        if (mode == Mode.PAUSED) RecordingUtil.warn(p, "paused");
        else RecordingUtil.ok(p, "resumed");
    }

    public static void setStep(Player p, int step) {
        currentStep = Math.max(0, step);
        RecordingUtil.accent(p, "step " + currentStep);
    }

    public static void nextStep(Player p) {
        stepBy(p, currentStep + 1);
    }

    public static void prevStep(Player p) {
        stepBy(p, Math.max(0, currentStep - 1));
    }

    private static void stepBy(Player p, int next) {
        if (mode == Mode.RECORDING && p instanceof ServerPlayer sp) {
            saveCurrentSession(sp, false);
            currentStep = next;
            startInternal(sp, false);
        } else {
            setStep(p, next);
        }
    }

    private static void saveCurrentSession(ServerPlayer p, boolean reportFailure) {
        if (session != null) {
            RouteData.Recording rec = session.finish();
            long id = RouteStorage.insert(rec);
            if (id > 0) {
                RouteData.Recording saved = rec.withId(id);
                if (routes != null) routes.add(saved);
                RecordingUtil.ok(p,
                        "saved #" + id + " step "
                                + saved.step() + " ("
                                + saved.durationTicks() + "t)"
                );

            } else if (reportFailure) {
                RecordingUtil.err(p, "save failed");
            }
        }
        session = null;
        mode = Mode.IDLE;
    }

    public static void recordPearl(ServerPlayer p, Vec3 eyePos, float pitch, float yaw) {
        recordEvent(
                RouteData.EventType.PEARL,
                eyePos.subtract(0, 1.62, 0),
                "{\"yaw\":" + yaw + ",\"pitch\":" + pitch + "}"
        );
    }

    public static void recordEtherwarp(BlockPos target) {
        recordEvent(RouteData.EventType.ETHERWARP, Vec3.atLowerCornerOf(target), "");
    }

    public static void recordMine(BlockPos pos) {
        recordEvent(RouteData.EventType.MINE, Vec3.atLowerCornerOf(pos), "");
    }

    public static void recordTnt(BlockPos pos) {
        recordEvent(RouteData.EventType.TNT, Vec3.atLowerCornerOf(pos), "");
    }

    public static void removeTnt(BlockPos pos) {
        if (!active()) return;
        session.removeLastEvent(
                RouteData.EventType.TNT,
                RoomRoutes.toRelative(Vec3.atLowerCornerOf(pos), activeAnchor, appliedRotation)
        );
    }

    public static void recordPlace(BlockPos pos) {
        recordEvent(RouteData.EventType.PLACE, Vec3.atLowerCornerOf(pos), "");
    }

    public static void recordBonzo(Vec3 pos) {
        recordEvent(RouteData.EventType.BONZO, pos, "");
    }

    public static void recordSecret(ServerPlayer p, RouteData.SecretType type, BlockPos pos) {
        if (!active()) return;
        recordEvent(RouteData.EventType.SECRET, Vec3.atLowerCornerOf(pos), type.id());
        RecordingUtil.ok(p, "secret " + type.id() + " step " + currentStep);
    }

    private static void recordEvent(RouteData.EventType type, Vec3 worldPos, String data) {
        if (!active()) return;
        session.event(type, RoomRoutes.toRelative(worldPos, activeAnchor, appliedRotation), data);
    }

    public static boolean active() {
        return mode == Mode.RECORDING && session != null;
    }

    public static Mode mode() {
        return mode;
    }

    public static int currentStep() {
        return currentStep;
    }

    public static String activeRoom() {
        return room;
    }

    public static RoomRoutes routes() {
        return routes;
    }

    public static Vec3 activeAnchor() {
        return activeAnchor;
    }

    public static Rotations appliedRotation() {
        return appliedRotation;
    }

    public static RecordingSession session() {
        return session;
    }

    public static void flip(Player p) {
        flipState = (flipState + 1) % 4;
        applyTransform();
        RecordingUtil.send(p, "rot " + appliedRotation, ChatFormatting.LIGHT_PURPLE);
    }

    public static void setAnchor(Player p, RouteData.AnchorMode selection) {
        anchorMode = selection == null ? RouteData.AnchorMode.CLAY : selection;
        applyTransform();
        RecordingUtil.send(p, "anchor " + anchorMode.index(), ChatFormatting.LIGHT_PURPLE);
    }

    public static void status(Player p) {
        RecordingUtil.info(p, room + " | "
                + mode.name().toLowerCase()
                + " | step " + currentStep
                + " | " + appliedRotation);
    }

    private static void applyTransform() {
        appliedRotation = RoomRoutes.applyFlip(baseRotation, flipState);
        if (activeAnchor.equals(Vec3.ZERO) && DungeonWorldLoader.loadedContext() != null) {
            activeAnchor = DungeonWorldLoader.loadedContext().defaultAnchor();
        }
        activeAnchor = anchorMode.resolve(clayPos, corners);
    }

    private static boolean analyzeRoom(ServerLevel level) {
        var ctx = DungeonWorldLoader.loadedContext();

        int[] b = DungeonWorldLoader.roomBounds() != null
                ? DungeonWorldLoader.roomBounds()
                : (ctx != null ? ctx.bounds() : null);

        if (b == null) return false;

        int minX = b[0];
        int maxX = b[1];
        int minZ = b[2];
        int maxZ = b[3];
        corners = List.of(
                new Vec3(minX - 15, 0, minZ - 15),
                new Vec3(maxX + 15, 0, minZ - 15),
                new Vec3(maxX + 15, 0, maxZ + 15),
                new Vec3(minX - 15, 0, maxZ + 15)
        );

        baseRotation = Rotations.NONE;
        clayPos = Vec3.ZERO;

        List<RouteData.ChunkKey> tiles = findTiles(level, b);
        if (!tiles.isEmpty()) {
            detectClayAnchor(level, tiles, topLayer(level, tiles.getFirst()));
        }

        if (baseRotation == Rotations.NONE) {
            baseRotation = (appliedRotation != null && appliedRotation != Rotations.NONE)
                    ? appliedRotation
                    : Rotations.SOUTH;

            clayPos = (ctx != null && ctx.defaultAnchor() != null)
                    ? ctx.defaultAnchor()
                    : new Vec3((minX + maxX) / 2.0, 0, (minZ + maxZ) / 2.0);
        }

        flipState = 0;
        anchorMode = RouteData.AnchorMode.CLAY;
        applyTransform();
        return true;
    }

    private static void detectClayAnchor(ServerLevel level, List<RouteData.ChunkKey> tiles, int top) {
        for (RouteData.ChunkKey tile : tiles) {
            for (Rotations rot : CARDINAL) {
                BlockPos check = new BlockPos(
                        tile.x() + rot.x, top, tile.z() + rot.z);

                if (!level.getBlockState(check).is(Blocks.DYED_TERRACOTTA.blue())) continue;

                boolean valid = tiles.size() == 1
                        || Arrays.stream(Direction.Plane.HORIZONTAL.stream().toArray(Direction[]::new))
                        .map(d -> level.getBlockState(check.relative(d)))
                        .allMatch(n -> n.isAir() || n.is(Blocks.DYED_TERRACOTTA.blue()));

                if (valid) {
                    clayPos = new Vec3(check.getX(), 0, check.getZ());
                    baseRotation = rot;
                    return;
                }
            }
        }
    }

    private static List<RouteData.ChunkKey> findTiles(ServerLevel level, int[] b) {
        List<RouteData.ChunkKey> tiles = new ArrayList<>();
        Set<RouteData.ChunkKey> seen = new HashSet<>();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = b[0]; x <= b[1]; x++) {
            for (int z = b[2]; z <= b[3]; z++) {
                for (int y = 12; y < 160; y++) {
                    if (!level.getBlockState(m.set(x, y, z)).isAir()) {
                        RouteData.ChunkKey tile = new RouteData.ChunkKey(
                                Math.floorDiv(x + 8, 32) * 32 + 7,
                                Math.floorDiv(z + 8, 32) * 32 + 7);

                        if (seen.add(tile)) tiles.add(tile);

                        break;
                    }
                }
            }
        }
        return tiles;
    }

    private static int topLayer(ServerLevel level, RouteData.ChunkKey tile) {
        for (int y = 160; y >= 12; y--) {
            BlockState s = level.getBlockState(new BlockPos(tile.x(), y, tile.z()));
            if (!s.isAir()) return s.is(Blocks.GOLD_BLOCK) ? y - 1 : y;
        }
        return 0;
    }
}
