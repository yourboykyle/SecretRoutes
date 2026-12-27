package xyz.yourboykyle.secretroutes.recorder.world;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractSkullBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.SkullBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.lighting.LevelLightEngine;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.Main;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.ChunkKey;
import xyz.yourboykyle.secretroutes.recorder.data.RouteStorage;
import xyz.yourboykyle.secretroutes.recorder.recording.DungeonRouteTools;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;
import xyz.yourboykyle.secretroutes.swc.dag.NodeHandle;
import xyz.yourboykyle.secretroutes.swc.dag.Octant;
import xyz.yourboykyle.secretroutes.swc.dag.SVDAG;
import xyz.yourboykyle.secretroutes.swc.world.BlockStateSWC;
import xyz.yourboykyle.secretroutes.swc.world.ChunkPosSWC;
import xyz.yourboykyle.secretroutes.swc.world.SomeWorldCompressor;
import xyz.yourboykyle.secretroutes.swc.world.WorldSnapshot;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

public final class DungeonWorldLoader {
    public static final ResourceKey<Level> ROUTE_DIMENSION = ResourceKey.create(
            Registries.DIMENSION,
            Identifier.fromNamespaceAndPath(Main.MODID, "srm_routes_world")
    );

    private static final int ROOM_XZ_OFFSET = -168;
    private static final int F7_BOSS_XZ_OFFSET = -16;
    private static final int SCAN_DELAY_TICKS = 6;
    private static final Set<ChunkKey> PREVIOUS_CHUNKS = new HashSet<>();
    private static volatile String activeRouteName;
    private static volatile int[] roomBounds;
    private static volatile LoadedRoomContext loadedContext;
    private static int scanDelayTicks = -1;
    private static int[] pendingScanBounds;

    private DungeonWorldLoader() {
    }

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(_ -> {
            if (scanDelayTicks > 0 && --scanDelayTicks == 0 && pendingScanBounds != null) {
                OdinIntegration.scanRoomBounds(
                        pendingScanBounds[0], pendingScanBounds[1], pendingScanBounds[2], pendingScanBounds[3]);
                pendingScanBounds = null;
            }
        });
    }

    public static void clear() {
        PREVIOUS_CHUNKS.clear();
        activeRouteName = null;
        scanDelayTicks = -1;
        pendingScanBounds = null;
        roomBounds = null;
        loadedContext = null;
        OdinIntegration.clearSessionState();
        RouteRecorder.reset();
    }

    public static String activeRouteName() {
        return activeRouteName;
    }

    public static int[] roomBounds() {
        return roomBounds;
    }

    public static LoadedRoomContext loadedContext() {
        return loadedContext;
    }

    public static boolean dimensionReady(MinecraftServer server) {
        return server != null && server.getLevel(ROUTE_DIMENSION) != null;
    }

    public static SomeWorldCompressor loadFromJar(String worldName) throws IOException {
        String clean = worldName.endsWith(".swc") ? worldName.substring(0, worldName.length() - 4) : worldName;
        InputStream in = DungeonWorldLoader.class.getResourceAsStream("/swc_worlds/" + clean + ".swc");
        if (in == null) {
            in = DungeonWorldLoader.class.getResourceAsStream("/assets/secretroutesmod/swc_worlds/" + clean + ".swc");
        }
        if (in == null) throw new IOException("SWC resource not found in JAR: " + clean);

        try (InputStream stream = in) {
            SomeWorldCompressor compressor = new SomeWorldCompressor(4, 65536);
            compressor.readFromStream(stream);
            activeRouteName = clean;
            return compressor;
        }
    }

    public static void loadRouteAsync(
            Minecraft mc, MinecraftServer server, UUID playerId, String worldName, Callback callback
    ) {
        Thread.startVirtualThread(() -> {
            try {
                SomeWorldCompressor decoded = loadFromJar(worldName);
                String routeName = activeRouteName;
                int offset = xzOffsetFor(routeName);
                int[] minMax = emptyMinMax();
                List<PlacedBlock> blocks = flattenSnapshot(decoded.snapshot(), offset, offset, minMax);

                server.execute(() -> applyLoadedRoom(mc, server, playerId, routeName, offset, minMax, blocks, callback));
            } catch (Throwable t) {
                String msg = t.getMessage() != null ? t.getMessage() : t.toString();
                mc.execute(() -> callback.onFailure(msg));
            }
        });
    }

    public static void resetDimensionToCleanRoom(MinecraftServer server, String worldName) {
        if (server == null || worldName == null) return;
        ServerLevel level = server.getLevel(ROUTE_DIMENSION);
        if (level == null) return;
        try {
            SomeWorldCompressor decoded = loadFromJar(worldName);
            int offset = xzOffsetFor(worldName);
            List<PlacedBlock> blocks = flattenSnapshot(decoded.snapshot(), offset, offset, emptyMinMax());
            applyToChunks(level, blocks);
            syncChunksToLevelPlayers(level);
        } catch (IOException ignored) {
        }
    }

    private static void applyLoadedRoom(
            Minecraft mc, MinecraftServer server, UUID playerId, String routeName,
            int offset, int[] minMax, List<PlacedBlock> blocks, Callback callback
    ) {
        ServerLevel level = server.getLevel(ROUTE_DIMENSION);
        if (level == null) {
            mc.execute(() -> callback.onFailure(
                    "Route dimension '" + ROUTE_DIMENSION.identifier()
                            + "' was not created. Check data/secretroutesmod/dimension/srm_routes_world.json."));
            return;
        }

        level.getGameRules().set(GameRules.RANDOM_TICK_SPEED, 0, server);
        OdinIntegration.resetRoomState();
        applyToChunks(level, blocks);

        boolean hasBlocks = minMax[0] != Integer.MAX_VALUE;
        BlockPos landing = hasBlocks
                ? new BlockPos((minMax[0] + minMax[1]) / 2, minMax[3] + 1, (minMax[4] + minMax[5]) / 2)
                : new BlockPos(offset, 90, offset);
        int[] boundsArr = hasBlocks
                ? new int[]{minMax[0], minMax[1], minMax[4], minMax[5]}
                : new int[]{offset - 16, offset + 16, offset - 16, offset + 16};
        Vec3 fallbackAnchor = hasBlocks
                ? new Vec3((minMax[0] + minMax[1]) / 2.0, minMax[3], (minMax[4] + minMax[5]) / 2.0)
                : new Vec3(offset, 64.0, offset);

        loadedContext = new LoadedRoomContext(routeName, offset, boundsArr, landing, fallbackAnchor);
        if (hasBlocks) {
            roomBounds = boundsArr;
            pendingScanBounds = boundsArr;
            scanDelayTicks = SCAN_DELAY_TICKS;
        }

        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player != null) {
            player.teleportTo(level, landing.getX() + 0.5, landing.getY(), landing.getZ() + 0.5,
                    Set.of(), player.getYRot(), player.getXRot(), false);
            player.addEffect(new MobEffectInstance(
                    MobEffects.NIGHT_VISION, MobEffectInstance.INFINITE_DURATION, 0, true, false, false));
            OdinIntegration.spoofDungeon(server, player);
            syncChunksToLevelPlayers(level);
            RouteRecorder.onRouteLoaded(player);
            if (SRMConfig.get().recorderSpectatorOnLoad) {
                player.setGameMode(GameType.SPECTATOR);
            }
            DungeonRouteTools.syncPlayerState(player);
        }

        mc.execute(() -> callback.onSuccess(routeName, blocks.size(), landing));
    }

    private static int xzOffsetFor(String routeName) {
        return routeName != null && routeName.toLowerCase(Locale.ROOT).contains("f7boss")
                ? F7_BOSS_XZ_OFFSET : ROOM_XZ_OFFSET;
    }

    private static int[] emptyMinMax() {
        return new int[]{
                Integer.MAX_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MIN_VALUE
        };
    }

    private static void applyToChunks(ServerLevel level, List<PlacedBlock> blocks) {
        Map<ChunkKey, List<PlacedBlock>> byChunk = new HashMap<>();
        Set<ChunkKey> allChunks = new HashSet<>(PREVIOUS_CHUNKS);
        for (PlacedBlock pb : blocks) {
            ChunkKey key = ChunkKey.fromBlockPos(pb.pos());
            allChunks.add(key);
            byChunk.computeIfAbsent(key, _ -> new ArrayList<>()).add(pb);
        }

        BlockState air = Blocks.AIR.defaultBlockState();
        LevelLightEngine light = level.getLightEngine();

        for (ChunkKey key : allChunks) {
            LevelChunk chunk = level.getChunk(key.x(), key.z());
            if (chunk == null) continue;

            if (PREVIOUS_CHUNKS.contains(key)) {
                for (LevelChunkSection sec : chunk.getSections()) {
                    if (sec.hasOnlyAir()) continue;
                    for (int y = 0; y < 16; y++)
                        for (int z = 0; z < 16; z++)
                            for (int x = 0; x < 16; x++)
                                sec.setBlockState(x, y, z, air, false);
                }
            }

            for (PlacedBlock pb : byChunk.getOrDefault(key, List.of())) {
                int secIdx = chunk.getSectionIndex(pb.pos().getY());
                if (secIdx >= 0 && secIdx < chunk.getSections().length) {
                    chunk.getSections()[secIdx].setBlockState(
                            pb.pos().getX() & 15, pb.pos().getY() & 15, pb.pos().getZ() & 15, pb.state(), false);
                    light.checkBlock(pb.pos());
                    if (pb.state().getBlock() instanceof AbstractSkullBlock) {
                        chunk.setBlockEntity(new SkullBlockEntity(pb.pos(), pb.state()));
                    }
                }
            }
            chunk.markUnsaved();
        }

        PREVIOUS_CHUNKS.clear();
        PREVIOUS_CHUNKS.addAll(byChunk.keySet());
    }

    private static void syncChunksToLevelPlayers(ServerLevel level) {
        List<ServerPlayer> players = level.players();
        if (players.isEmpty()) return;
        LevelLightEngine light = level.getLightEngine();
        for (ChunkKey key : PREVIOUS_CHUNKS) {
            LevelChunk chunk = level.getChunkSource().getChunkNow(key.x(), key.z());
            if (chunk == null) continue;
            var packet = new ClientboundLevelChunkWithLightPacket(chunk, light, null, null);
            players.forEach(sp -> sp.connection.send(packet));
        }
    }

    private static List<PlacedBlock> flattenSnapshot(WorldSnapshot snap, int offsetX, int offsetZ, int[] minMax) {
        List<PlacedBlock> out = new ArrayList<>();
        Map<BlockStateSWC, BlockState> cache = new HashMap<>();
        int maxDepth = snap.maxDepth;
        for (var entry : snap.chunks.entrySet()) {
            ChunkPosSWC cp = entry.getKey();
            collectDag(snap.dag, snap, cache, entry.getValue().rootHandle(),
                    (cp.x() << maxDepth) + offsetX, cp.y() << maxDepth, (cp.z() << maxDepth) + offsetZ,
                    maxDepth - 1, minMax, out);
        }
        return out;
    }

    private static void collectDag(
            SVDAG dag, WorldSnapshot snap, Map<BlockStateSWC, BlockState> cache,
            int handle, int x0, int y0, int z0, int shift, int[] minMax, List<PlacedBlock> out
    ) {
        if (NodeHandle.isLeaf(handle)) {
            BlockStateSWC swc = snap.stateOf.stateOf(NodeHandle.leafBlockId(handle));
            if (swc != null && "minecraft".equals(swc.namespace()) && "air".equals(swc.name()) && swc.properties().isEmpty()) {
                return;
            }
            BlockState mcState = cache.computeIfAbsent(swc, DungeonWorldLoader::toMinecraftState);
            int size = 1 << (shift + 1);
            for (int y = y0; y < y0 + size; y++) {
                for (int z = z0; z < z0 + size; z++) {
                    for (int x = x0; x < x0 + size; x++) {
                        minMax[0] = Math.min(minMax[0], x);
                        minMax[1] = Math.max(minMax[1], x);
                        minMax[2] = Math.min(minMax[2], y);
                        minMax[3] = Math.max(minMax[3], y);
                        minMax[4] = Math.min(minMax[4], z);
                        minMax[5] = Math.max(minMax[5], z);
                        out.add(new PlacedBlock(new BlockPos(x, y, z), mcState));
                    }
                }
            }
        } else {
            for (int o = 0; o < 8; o++) {
                collectDag(dag, snap, cache, dag.getChild(handle, Octant.fromIndex(o)),
                        x0 + ((o & 1) << shift), y0 + (((o >>> 2) & 1) << shift), z0 + (((o >>> 1) & 1) << shift),
                        shift - 1, minMax, out);
            }
        }
    }

    private static BlockState toMinecraftState(BlockStateSWC swc) {
        if (swc == null) return Blocks.AIR.defaultBlockState();
        Identifier id = Identifier.tryParse(swc.namespace() + ":" + swc.name());
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return Blocks.STONE.defaultBlockState();
        BlockState state = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
        for (var e : swc.properties().entrySet()) {
            state = RouteStorage.applyProperty(state, e.getKey().trim(), e.getValue().trim());
        }
        return state;
    }

    public interface Callback {
        void onSuccess(String routeName, int placedBlocks, BlockPos landingPos);

        void onFailure(String errorMessage);
    }

    public record LoadedRoomContext(
            String routeName, int xzOffset, int[] bounds, BlockPos landingPos, Vec3 defaultAnchor
    ) {
    }

    private record PlacedBlock(BlockPos pos, BlockState state) {
    }
}
