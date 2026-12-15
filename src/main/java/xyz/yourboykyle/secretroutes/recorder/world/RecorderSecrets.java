package xyz.yourboykyle.secretroutes.recorder.world;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ambient.Bat;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3d;
import xyz.yourboykyle.secretroutes.config.SRMConfig;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.dungeons.rendering.RenderTypes;
import xyz.yourboykyle.secretroutes.dungeons.rendering.RenderingBackend;
import xyz.yourboykyle.secretroutes.recorder.data.RecordingUtil;
import xyz.yourboykyle.secretroutes.recorder.data.RoomRoutes;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.SecretType;
import xyz.yourboykyle.secretroutes.recorder.recording.RouteRecorder;

import java.awt.*;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

public final class RecorderSecrets {
    private static final String RESOURCE = "/assets/secretroutesmod/secretlocations.json";
    private static final double INTERACT_RANGE = 5.0;
    private static final Set<String> VISIBLE_CATEGORIES = Set.of("item", "chest", "wither", "lever", "bat");
    private static final List<Entity> SPAWNED_ENTITIES = new ArrayList<>();
    private static volatile JsonObject cache;
    private RecorderSecrets() {
    }

    public static boolean renderOverlays() {
        return SRMConfig.get().recorderSecretOverlays;
    }

    public static void toggleOverlays() {
        SRMConfig.get().recorderSecretOverlays = !SRMConfig.get().recorderSecretOverlays;
    }

    public static void load() {
        if (cache != null) return;
        try (InputStream in = RecorderSecrets.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                cache = new JsonObject();
                return;
            }
            try (InputStreamReader reader = new InputStreamReader(in, StandardCharsets.UTF_8)) {
                cache = JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (Exception e) {
            cache = new JsonObject();
        }
    }

    public static void clearEntities() {
        for (Entity e : SPAWNED_ENTITIES) {
            if (!e.isRemoved()) e.remove(Entity.RemovalReason.DISCARDED);
        }
        SPAWNED_ENTITIES.clear();
    }

    public static void respawnEntities(ServerLevel level) {
        clearEntities();
        if (level == null) return;

        for (SecretEntry s : activeRoomSecrets()) {
            Entity entity = createVisualEntity(level, s);
            if (entity != null) {
                level.addFreshEntity(entity);
                SPAWNED_ENTITIES.add(entity);
            }
        }
    }

    private static Entity createVisualEntity(ServerLevel level, SecretEntry s) {
        double cx = s.worldPos().x + 0.5;
        double cy = s.worldPos().y + 0.5;
        double cz = s.worldPos().z + 0.5;

        return switch (s.category()) {
            case "bat" -> {
                Bat bat = new Bat(EntityTypes.BAT, level);
                bat.setPos(cx, cy - 0.25, cz);
                bat.setNoAi(true);
                bat.setNoGravity(true);
                bat.setSilent(true);
                bat.setPermanentlyInvulnerable(true);
                bat.setGlowingTag(true);
                yield bat;
            }
            case "item" -> {
                Display.ItemDisplay item = new Display.ItemDisplay(EntityTypes.ITEM_DISPLAY, level);
                item.setItemStack(new ItemStack(Items.ITEM_FRAME));
                item.setItemTransform(ItemDisplayContext.FIXED);
                item.setPos(cx, cy, cz);
                item.setGlowingTag(true);
                yield item;
            }
            case "chest" -> blockDisplay(level, Blocks.CHEST.defaultBlockState(), s.worldPos());
            case "lever" -> blockDisplay(level, Blocks.LEVER.defaultBlockState(), s.worldPos());
            case "wither" -> blockDisplay(level, Blocks.WITHER_SKELETON_SKULL.defaultBlockState(), s.worldPos());
            default -> null;
        };
    }

    private static Display.BlockDisplay blockDisplay(ServerLevel level, net.minecraft.world.level.block.state.BlockState state, Vec3 pos) {
        Display.BlockDisplay display = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        display.setBlockState(state);
        display.setPos(pos.x, pos.y, pos.z);
        display.setGlowingTag(true);
        return display;
    }

    public static List<SecretEntry> activeRoomSecrets() {
        load();
        String room = RouteRecorder.activeRoom();
        if (room == null || cache == null) return List.of();

        JsonArray arr = findRoomSecrets(room);
        if (arr == null) return List.of();

        Vec3 anchor = RouteRecorder.activeAnchor();
        Rotations rot = RouteRecorder.appliedRotation();
        List<SecretEntry> out = new ArrayList<>();

        for (JsonElement el : arr) {
            if (!el.isJsonObject()) continue;
            JsonObject obj = el.getAsJsonObject();
            String cat = obj.has("category") ? obj.get("category").getAsString().toLowerCase() : "";
            if (!VISIBLE_CATEGORIES.contains(cat)) continue;

            String name = obj.has("secretName") ? obj.get("secretName").getAsString() : cat;
            Vec3 world = RoomRoutes.toWorld(anchor, rot,
                    obj.get("x").getAsDouble(), obj.get("y").getAsDouble(), obj.get("z").getAsDouble());
            out.add(new SecretEntry(name, cat, world));
        }
        return out;
    }

    public static boolean tryInteract(ServerPlayer player) {
        List<SecretEntry> secrets = activeRoomSecrets();
        if (secrets.isEmpty()) return false;

        Vec3 eye = player.getEyePosition();
        Vec3 look = player.getLookAngle().normalize();

        SecretEntry best = null;
        double bestDist = INTERACT_RANGE;

        for (SecretEntry s : secrets) {
            Vec3 center = s.worldPos().add(0.5, 0.5, 0.5);
            double dist = eye.distanceTo(center);
            if (dist > INTERACT_RANGE) continue;

            Vec3 toSecret = center.subtract(eye).normalize();
            if (look.dot(toSecret) < 0.85) continue;

            if (dist < bestDist) {
                bestDist = dist;
                best = s;
            }
        }
        if (best == null) return false;

        SecretType type = switch (best.category()) {
            case "item" -> SecretType.ITEM;
            case "bat" -> SecretType.BAT;
            default -> SecretType.INTERACT;
        };

        if (RouteRecorder.active()) {
            RouteRecorder.recordSecret(player, type, BlockPos.containing(best.worldPos()));
            RecordingUtil.ok(player, "secret " + best.name());
        } else {
            RecordingUtil.accent(player, best.name());
        }
        return true;
    }

    public static void render() {
        SRMConfig cfg = SRMConfig.get();
        if (!cfg.recorderSecretOverlays) return;
        int alpha = Math.clamp(Math.round(cfg.filledBoxAlpha * 255f), 0, 255);
        for (SecretEntry s : activeRoomSecrets()) {
            Color base = switch (s.category()) {
                case "item" -> cfg.secretsItem;
                case "bat" -> cfg.secretsBat;
                default -> cfg.secretsInteract;
            };
            Color fill = new Color(base.getRed(), base.getGreen(), base.getBlue(), alpha);
            Vector3d pos = new Vector3d(s.worldPos().x, s.worldPos().y, s.worldPos().z);
            RenderingBackend.addFilledBox(new RenderTypes.FilledBox(pos, fill, 1, 1, true));
            RenderingBackend.addOutlinedBox(new RenderTypes.OutlinedBox(pos, base, 1, 1, cfg.secretBoxLineWidth, true));
            RenderingBackend.addWorldText(new RenderTypes.WorldText(
                    RecordingUtil.text(s.name(), net.minecraft.ChatFormatting.GOLD),
                    new Vector3d(s.worldPos().x + 0.5, s.worldPos().y + 1.25, s.worldPos().z + 0.5),
                    true, 1.0f));
        }
    }

    private static JsonArray findRoomSecrets(String roomName) {
        String cleanRoom = roomName.replaceAll("_\\d+$", "");
        for (String key : cache.keySet()) {
            if (!cache.get(key).isJsonArray()) continue;
            String cleanKey = key.replace("-0", "");
            if (cleanKey.equalsIgnoreCase(roomName) || cleanKey.equalsIgnoreCase(cleanRoom)) {
                return cache.getAsJsonArray(key);
            }
        }
        return null;
    }

    public record SecretEntry(String name, String category, Vec3 worldPos) {
    }
}
