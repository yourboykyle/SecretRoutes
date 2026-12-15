package xyz.yourboykyle.secretroutes.recorder.world;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetObjectivePacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.ChunkKey;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public final class OdinIntegration {
    private static final String DUNGEON_SCAN = "com.odtheking.odin.features.impl.dungeon.map.DungeonScan";
    private static final String WORLD_SCAN = "com.odtheking.odin.features.impl.dungeon.map.WorldScan";
    private static final String MAP_UPDATE_EVENT = "com.odtheking.odin.events.MapUpdateEvent";

    private static boolean objectiveSent = false;

    private OdinIntegration() {
    }

    public static boolean isLoaded() {
        return FabricLoader.getInstance().isModLoaded("odin");
    }

    public static void clearSessionState() {
        objectiveSent = false;
        resetRoomState();
    }

    public static void resetRoomState() {
        if (!isLoaded()) return;
        Minecraft.getInstance().execute(() -> {
            if (!isLoaded()) return;
            singleton(DUNGEON_SCAN).ifPresent(ds -> invokeQuietly(ds, "reset"));
            singleton(WORLD_SCAN).ifPresent(ws -> {
                clearCollectionField(ws, "dataToRoom");
                clearCollectionField(ws, "chunksToScan");
                setFieldQuietly(ws, "currentRoom", null);
            });
            singleton(MAP_UPDATE_EVENT).ifPresent(ev -> invokeQuietly(ev, "postAndCatch"));
        });
    }

    public static void spoofDungeon(MinecraftServer server, ServerPlayer player) {
        if (!isLoaded() || server == null || player == null) return;

        Objective objective = new Objective(
                new Scoreboard(), "SBScoreboard", ObjectiveCriteria.DUMMY,
                Component.literal("SKYBLOCK"), ObjectiveCriteria.RenderType.INTEGER, false, null
        );
        int method = objectiveSent
                ? ClientboundSetObjectivePacket.METHOD_CHANGE
                : ClientboundSetObjectivePacket.METHOD_ADD;
        objectiveSent = true;

        player.connection.send(new ClientboundSetObjectivePacket(objective, method));
        player.connection.send(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(player)));

        Scoreboard sb = server.getScoreboard();
        PlayerTeam team = sb.getPlayerTeam("odin_floor_trick");
        boolean isNew = team == null;
        if (isNew) team = sb.addPlayerTeam("odin_floor_trick");
        team.setPlayerPrefix(Component.literal("§7The Catacombs (§bF7§7)"));
        team.setPlayerSuffix(Component.empty());
        player.connection.send(ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(team, isNew));
    }

    public static void scanRoomBounds(int minX, int maxX, int minZ, int maxZ) {
        if (!isLoaded()) return;

        Set<ChunkKey> chunks = new HashSet<>();
        for (int cx = minX >> 4; cx <= maxX >> 4; cx++) {
            for (int cz = minZ >> 4; cz <= maxZ >> 4; cz++) {
                int evenX = Math.floorMod(cx, 2) == 0 ? cx : cx - 1;
                int evenZ = Math.floorMod(cz, 2) == 0 ? cz : cz - 1;
                if (evenX >= -12 && evenX <= -2 && evenZ >= -12 && evenZ <= -2) {
                    chunks.add(new ChunkKey(evenX, evenZ));
                }
            }
        }
        if (chunks.isEmpty()) return;

        Minecraft mc = Minecraft.getInstance();
        mc.execute(() -> {
            if (!isLoaded() || mc.level == null) return;
            singleton(WORLD_SCAN).ifPresent(ws ->
                    findMethod(ws.getClass(), "scanChunk", LevelChunk.class).ifPresent(scanChunk -> {
                        try {
                            for (ChunkKey key : chunks) {
                                LevelChunk chunk = mc.level.getChunk(key.x(), key.z());
                                if (chunk != null) scanChunk.invoke(ws, chunk);
                            }
                            singleton(MAP_UPDATE_EVENT).ifPresent(ev -> invokeQuietly(ev, "postAndCatch"));
                        } catch (Exception ignored) {
                        }
                    }));
        });
    }

    private static Optional<Object> singleton(String className) {
        try {
            return findField(Class.forName(className), "INSTANCE").map(f -> {
                try {
                    f.setAccessible(true);
                    return f.get(null);
                } catch (IllegalAccessException e) {
                    return null;
                }
            });
        } catch (ClassNotFoundException e) {
            return Optional.empty();
        }
    }

    private static void clearCollectionField(Object target, String name) {
        findField(target.getClass(), name).ifPresent(f -> {
            try {
                f.setAccessible(true);
                Object val = f.get(target);
                if (val instanceof Map<?, ?> m) m.clear();
                else if (val instanceof Set<?> s) s.clear();
            } catch (IllegalAccessException ignored) {
            }
        });
    }

    private static void setFieldQuietly(Object target, String name, Object val) {
        findField(target.getClass(), name).ifPresent(f -> {
            try {
                f.setAccessible(true);
                f.set(target, val);
            } catch (IllegalAccessException ignored) {
            }
        });
    }

    private static void invokeQuietly(Object target, String name) {
        findMethod(target.getClass(), name).ifPresent(m -> {
            try {
                m.invoke(target);
            } catch (ReflectiveOperationException ignored) {
            }
        });
    }

    private static Optional<Field> findField(Class<?> type, String name) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                return Optional.of(c.getDeclaredField(name));
            } catch (NoSuchFieldException ignored) {
            }
        }
        return Optional.empty();
    }

    private static Optional<Method> findMethod(Class<?> type, String name, Class<?>... params) {
        for (Class<?> c = type; c != null; c = c.getSuperclass()) {
            try {
                Method m = c.getDeclaredMethod(name, params);
                m.setAccessible(true);
                return Optional.of(m);
            } catch (NoSuchMethodException ignored) {
            }
        }
        return Optional.empty();
    }
}
