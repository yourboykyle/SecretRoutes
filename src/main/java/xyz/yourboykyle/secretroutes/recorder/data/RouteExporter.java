package xyz.yourboykyle.secretroutes.recorder.data;

import com.google.gson.*;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Frame;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.RouteEvent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public final class RouteExporter {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path EXPORT_DIR = FabricLoader.getInstance()
            .getConfigDir()
            .resolve("SecretRoutes/recording");

    private RouteExporter() {
    }

    public static Path exportRoom(RoomRoutes routes) throws IOException {
        Files.createDirectories(EXPORT_DIR);
        String profile = RouteStorage.normalizeProfile(routes.activeProfile());
        Path file = EXPORT_DIR.resolve("recording-" + profile + ".json");

        JsonObject root = Files.exists(file)
                ? JsonParser
                .parseString(Files.readString(file, StandardCharsets.UTF_8))
                .getAsJsonObject()
                : new JsonObject();

        JsonArray roomSteps = new JsonArray();
        List<Integer> stepNums = routes.stepNumbers();
        int maxStep = stepNums.isEmpty() ? -1 : stepNums.getLast();

        for (int s = 0; s <= maxStep; s++) {
            JsonObject stepObj = routes.selectedOrDefault(s)
                    .map(RouteExporter::encodeStep)
                    .orElseGet(RouteExporter::emptyStep);
            roomSteps.add(stepObj);
        }

        root.add(routes.room(), roomSteps);
        Files.writeString(file, GSON.toJson(root), StandardCharsets.UTF_8);
        return file;
    }

    private static JsonObject emptyStep() {
        JsonObject step = new JsonObject();
        step.add("locations", new JsonArray());
        step.add("etherwarps", new JsonArray());
        step.add("mines", new JsonArray());
        step.add("interacts", new JsonArray());
        step.add("tnts", new JsonArray());
        step.add("enderpearls", new JsonArray());
        step.add("enderpearlangles", new JsonArray());
        step.add("bonzo_staffs", new JsonArray());
        return step;
    }

    private static JsonObject encodeStep(Recording rec) {
        JsonObject step = emptyStep();

        JsonArray locations = step.getAsJsonArray("locations");
        Vec3 lastLoc = null;
        for (Frame f : rec.frames()) {
            Vec3 pos = f.pos();
            if (lastLoc == null || pos.distanceTo(lastLoc) >= 2.0) {
                lastLoc = pos;
                locations.add(intCoord(pos));
            }
        }
        if (!rec.frames().isEmpty()) {
            Vec3 end = rec.frames().getLast().pos();
            if (lastLoc == null || end.distanceTo(lastLoc) >= 0.5) {
                locations.add(intCoord(end));
            }
        }

        Rotations[] rots = Rotations.values();
        Rotations rot = rots[Math.floorMod(rec.recordedRotation(), rots.length)];
        float yawOffset = switch (rot) {
            case WEST -> 90f;
            case NORTH -> 180f;
            case EAST -> 270f;
            default -> 0f;
        };

        for (RouteEvent ev : rec.events()) {
            switch (ev.type()) {
                case ETHERWARP -> step.getAsJsonArray("etherwarps").add(intCoord(ev.pos()));
                case MINE -> step.getAsJsonArray("mines").add(intCoord(ev.pos()));
                case TNT -> step.getAsJsonArray("tnts").add(intCoord(ev.pos()));
                case BONZO -> step.getAsJsonArray("bonzo_staffs").add(intCoord(ev.pos()));
                case PEARL -> addPearl(step, ev, yawOffset);
                case SECRET -> {
                    JsonObject secret = new JsonObject();
                    secret.addProperty("type", ev.data().isEmpty() ? "interact" : ev.data());
                    secret.add("location", intCoord(ev.pos()));
                    step.add("secret", secret);
                }
                case HELD, PLACE -> {
                }
            }
        }
        return step;
    }

    private static void addPearl(JsonObject step, RouteEvent ev, float yawOffset) {
        JsonArray pearls = step.getAsJsonArray("enderpearls");
        if (!pearls.isEmpty()) {
            JsonArray last = pearls.get(pearls.size() - 1).getAsJsonArray();
            if (Math.abs(last.get(0).getAsDouble() - ev.pos().x) < 0.01
                    && Math.abs(last.get(1).getAsDouble() - ev.pos().y) < 0.01
                    && Math.abs(last.get(2).getAsDouble() - ev.pos().z) < 0.01) {
                return;
            }
        }
        JsonArray p = new JsonArray();
        p.add(ev.pos().x);
        p.add(ev.pos().y);
        p.add(ev.pos().z);
        pearls.add(p);

        float yaw = 0f, pitch = 0f;
        if (!ev.data().isEmpty()) {
            try {
                for (String part : ev.data()
                        .replace("{", "")
                        .replace("}", "")
                        .split(",")) {
                    String[] kv = part.split(":");
                    if (kv.length == 2) {
                        String k = kv[0].replace("\"", "").trim();
                        float v = Float.parseFloat(kv[1].trim());
                        if ("yaw".equals(k)) yaw = v;
                        else if ("pitch".equals(k)) pitch = v;
                    }
                }
            } catch (Exception ignored) {
            }
        }
        JsonArray angle = new JsonArray();
        angle.add(pitch);
        angle.add((yaw % 360f) - yawOffset - 90.0f);
        step.getAsJsonArray("enderpearlangles").add(angle);
    }

    private static JsonArray intCoord(Vec3 pos) {
        JsonArray arr = new JsonArray();
        arr.add((int) Math.floor(pos.x));
        arr.add((int) Math.floor(pos.y));
        arr.add((int) Math.floor(pos.z));
        return arr;
    }
}
