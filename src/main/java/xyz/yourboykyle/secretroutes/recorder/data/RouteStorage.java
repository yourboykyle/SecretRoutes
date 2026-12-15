package xyz.yourboykyle.secretroutes.recorder.data;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.*;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;

import static xyz.yourboykyle.secretroutes.recorder.data.RouteData.DEFAULT_PROFILE;

public final class RouteStorage {
    private static final Logger LOG = LoggerFactory.getLogger("SRM RouteStorage");
    private static final Path ROOT =
            FabricLoader.getInstance().getConfigDir().resolve("SecretRoutes/recording").resolve("routes");

    private RouteStorage() {
    }

    public static void init() {
    }

    public static synchronized long insert(Recording r) {
        Objects.requireNonNull(r, "recording");
        try {
            CompoundTag root = readRoom(r.room());
            long id = Math.max(1L, root.getLongOr("next_id", 1L));
            root.putLong("next_id", id + 1);

            String profile = normalizeProfile(r.profile());
            ensureProfile(root, profile);

            ListTag recs = root.getListOrEmpty("recordings");
            recs.add(encodeRecording(id, profile, r));
            root.put("recordings", recs);
            writeRoom(r.room(), root);
            return id;
        } catch (Exception e) {
            LOG.error("insert failed", e);
            return -1L;
        }
    }

    public static synchronized void delete(String room, long recordingId) {
        try {
            CompoundTag root = readRoom(room);
            ListTag kept = new ListTag();
            ListTag recs = root.getListOrEmpty("recordings");
            for (Tag rec : recs) {
                CompoundTag c = (CompoundTag) rec;
                if (c.getLongOr("id", -1L) != recordingId) kept.add(c);
            }
            root.put("recordings", kept);

            CompoundTag profSel = root.getCompoundOrEmpty("profile_selections");
            for (String pKey : profSel.keySet()) {
                CompoundTag stepMap = profSel.getCompoundOrEmpty(pKey);
                stepMap.keySet().stream()
                        .filter(sKey -> stepMap.getLongOr(sKey, -1L) == recordingId)
                        .toList()
                        .forEach(stepMap::remove);
                profSel.put(pKey, stepMap);
            }
            root.put("profile_selections", profSel);
            writeRoom(room, root);
        } catch (Exception e) {
            LOG.error("delete failed", e);
        }
    }

    public static synchronized void updateTags(String room, long recordingId, List<String> tags) {
        try {
            CompoundTag root = readRoom(room);
            ListTag recs = root.getListOrEmpty("recordings");
            String encoded = String.join(",", sanitizeTags(tags));
            for (Tag rec : recs) {
                CompoundTag c = (CompoundTag) rec;
                if (c.getLongOr("id", -1L) == recordingId) {
                    c.putString("tags", encoded);
                    break;
                }
            }
            root.put("recordings", recs);
            writeRoom(room, root);
        } catch (Exception e) {
            LOG.error("updateTags failed", e);
        }
    }

    public static synchronized List<String> profilesFor(String room) {
        try {
            CompoundTag root = readRoom(room);
            Set<String> out = new LinkedHashSet<>();
            out.add(DEFAULT_PROFILE);

            ListTag profList = root.getListOrEmpty("profiles");
            IntStream.range(0, profList.size())
                    .mapToObj(i -> profList.getString(i).orElse(""))
                    .filter(s -> !s.isBlank())
                    .map(RouteStorage::normalizeProfile)
                    .forEach(out::add);

            ListTag recs = root.getListOrEmpty("recordings");
            recs.stream().map(rec -> (CompoundTag) rec)
                    .map(c -> normalizeProfile(c.getStringOr("profile", DEFAULT_PROFILE)))
                    .forEach(out::add);

            return List.copyOf(out);
        } catch (Exception e) {
            return List.of(DEFAULT_PROFILE);
        }
    }

    public static synchronized void createProfile(String room, String profileName) {
        try {
            CompoundTag root = readRoom(room);
            ensureProfile(root, normalizeProfile(profileName));
            writeRoom(room, root);
        } catch (Exception e) {
            LOG.error("createProfile failed", e);
        }
    }

    public static synchronized List<Recording> loadRoom(String room) {
        try {
            CompoundTag root = readRoom(room);
            ListTag recs = root.getListOrEmpty("recordings");
            List<Recording> out = new ArrayList<>(recs.size());
            for (Tag rec : recs) {
                out.add(decodeRecording(room, (CompoundTag) rec));
            }
            return List.copyOf(out);
        } catch (Exception e) {
            LOG.error("loadRoom failed", e);
            return List.of();
        }
    }

    public static synchronized long selectedFor(String room, String profile, int step) {
        try {
            CompoundTag profSel = readRoom(room).getCompoundOrEmpty("profile_selections");
            return profSel
                    .getCompoundOrEmpty(
                            normalizeProfile(profile)
                    ).getLongOr(String.valueOf(step), -1L);
        } catch (Exception e) {
            return -1L;
        }
    }

    public static synchronized void select(String room, String profile, int step, long recordingId) {
        try {
            String p = normalizeProfile(profile);
            CompoundTag root = readRoom(room);
            ensureProfile(root, p);
            CompoundTag profSel = root.getCompoundOrEmpty("profile_selections");
            CompoundTag stepMap = profSel.getCompoundOrEmpty(p);
            stepMap.putLong(String.valueOf(step), recordingId);
            profSel.put(p, stepMap);
            root.put("profile_selections", profSel);
            writeRoom(room, root);
        } catch (Exception e) {
            LOG.error("select failed", e);
        }
    }

    public static String normalizeProfile(String raw) {
        if (raw == null || raw.isBlank()) return DEFAULT_PROFILE;
        String cleaned = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_-]", "_");
        return cleaned.isEmpty() ? DEFAULT_PROFILE : cleaned;
    }

    public static List<String> sanitizeTags(List<String> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) return List.of();
        return rawTags.stream()
                .filter(Objects::nonNull)
                .map(t -> t.trim().toLowerCase(Locale.ROOT))
                .filter(t -> !t.isEmpty())
                .distinct()
                .toList();
    }

    public static String encodeBlockState(BlockState state) {
        if (state == null) return "minecraft:air";
        Identifier id = BuiltInRegistries.BLOCK.getKey(state.getBlock());
        var values = state.getValues().toList();
        if (values.isEmpty()) return id.toString();
        String props = values.stream()
                .map(v -> v.property().getName() + "=" + v.value())
                .collect(Collectors.joining(","));
        return id + "[" + props + "]";
    }

    public static BlockState decodeBlockState(String spec) {
        if (spec == null || spec.isBlank()) return Blocks.AIR.defaultBlockState();
        int bracket = spec.indexOf('[');
        Identifier id = Identifier.tryParse((bracket >= 0 ? spec.substring(0, bracket) : spec).trim());
        if (id == null || !BuiltInRegistries.BLOCK.containsKey(id)) return Blocks.AIR.defaultBlockState();

        BlockState state = BuiltInRegistries.BLOCK.getValue(id).defaultBlockState();
        if (bracket >= 0 && spec.endsWith("]")) {
            for (String pair : spec.substring(bracket + 1, spec.length() - 1).split(",")) {
                int eq = pair.indexOf('=');
                if (eq > 0) state = applyProperty(state, pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            }
        }
        return state;
    }

    public static BlockState applyProperty(BlockState state, String name, String rawValue) {
        Property prop = state.getBlock()
                .getStateDefinition()
                .getProperty(name);

        if (prop == null) return state;

        Optional<?> parsed = prop
                .getValue(rawValue)
                .or(() -> prop.getValue(rawValue.toLowerCase(Locale.ROOT)));

        return parsed
                .isPresent()
                ? state.setValue(prop, (Comparable) parsed.get())
                : state;
    }

    public static String normalizeRoomKey(String room) {
        if (room == null || room.isBlank()) return "unknown_room";
        return room.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9._-]", "_");
    }

    private static CompoundTag encodeRecording(long id, String profile, Recording r) throws IOException {
        CompoundTag rec = new CompoundTag();
        rec.putLong("id", id);
        rec.putString("profile", profile);
        rec.putInt("step", r.step());
        rec.putInt("rotation", r.recordedRotation());
        rec.putInt("duration", r.durationTicks());
        rec.putLong("created_at", r.createdAtEpochMs());
        rec.putString("tags", String.join(",", r.tags()));
        rec.putByteArray("frames", encodeFrames(r.frames()));
        rec.putString("events", encodeEvents(r.events()));
        rec.putString("deltas", encodeDeltas(r.blockDeltas()));
        return rec;
    }

    private static Recording decodeRecording(String room, CompoundTag c) throws IOException {
        String rawTags = c.getStringOr("tags", "");
        List<String> tags = rawTags.isBlank() ? List.of() : sanitizeTags(Arrays.asList(rawTags.split(",")));
        return new Recording(
                c.getLongOr("id", 0L), room,
                normalizeProfile(c.getStringOr("profile", DEFAULT_PROFILE)),
                c.getIntOr("step", 0), c.getIntOr("rotation", 0),
                c.getIntOr("duration", 0), c.getLongOr("created_at", 0L),
                tags,
                decodeFrames(c.getByteArray("frames").orElse(new byte[0])),
                decodeEvents(c.getStringOr("events", "")),
                decodeDeltas(c.getStringOr("deltas", ""))
        );
    }

    private static void ensureProfile(CompoundTag root, String profile) {
        ListTag list = root.getListOrEmpty("profiles");
        boolean exists = IntStream.range(0, list.size()).anyMatch(i -> profile.equals(list.getString(i).orElse("")));
        if (!exists) {
            list.add(StringTag.valueOf(profile));
            root.put("profiles", list);
        }
    }

    private static Path fileFor(String room) {
        return ROOT.resolve(normalizeRoomKey(room) + ".nbt.gz");
    }

    private static CompoundTag readRoom(String room) {
        Path p = fileFor(room);
        if (!Files.exists(p)) return new CompoundTag();
        try (DataInputStream in = new DataInputStream(new GZIPInputStream(Files.newInputStream(p)))) {
            return NbtIo.read(in);
        } catch (Exception e) {
            LOG.warn("readRoom({}) failed", room, e);
            return new CompoundTag();
        }
    }

    private static void writeRoom(String room, CompoundTag root) throws IOException {
        Files.createDirectories(ROOT);
        Path p = fileFor(room);
        Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
        try (DataOutputStream out = new DataOutputStream(new GZIPOutputStream(Files.newOutputStream(tmp)))) {
            NbtIo.write(root, out);
        }
        Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING);
    }

    private static byte[] encodeFrames(List<Frame> frames) throws IOException {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(frames.size() * 64);
        try (DataOutputStream d = new DataOutputStream(baos)) {
            d.writeInt(frames.size());
            for (Frame f : frames) {
                d.writeDouble(f.x());
                d.writeDouble(f.y());
                d.writeDouble(f.z());
                d.writeDouble(f.vx());
                d.writeDouble(f.vy());
                d.writeDouble(f.vz());
                d.writeFloat(f.yaw());
                d.writeFloat(f.pitch());
                d.writeFloat(f.headYaw());
                d.writeInt(f.flags());
            }
        }
        return baos.toByteArray();
    }

    private static List<Frame> decodeFrames(byte[] raw) throws IOException {
        if (raw == null || raw.length == 0) return List.of();
        try (DataInputStream d = new DataInputStream(new ByteArrayInputStream(raw))) {
            int n = d.readInt();
            List<Frame> out = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                out.add(new Frame(
                        d.readDouble(), d.readDouble(), d.readDouble(),
                        d.readDouble(), d.readDouble(), d.readDouble(),
                        d.readFloat(), d.readFloat(), d.readFloat(),
                        d.readInt()));
            }
            return List.copyOf(out);
        }
    }

    private static String encodeEvents(List<RouteEvent> events) {
        return events.stream()
                .map(e -> e.tick() + "|" + e.type().id() + "|"
                        + e.pos().x + "|" + e.pos().y + "|" + e.pos().z + "|"
                        + e.data().replace("\n", " "))
                .collect(Collectors.joining("\n", "", events.isEmpty() ? "" : "\n"));
    }

    private static List<RouteEvent> decodeEvents(String text) {
        if (text == null || text.isBlank()) return List.of();
        return Arrays.stream(text.split("\n"))
                .filter(line -> !line.isBlank())
                .map(line -> line.split("\\|", 6))
                .filter(p -> p.length >= 5)
                .flatMap(p -> EventType
                        .fromId(p[1]).stream()
                        .map(type -> new RouteEvent(
                                Math.max(0, Integer.parseInt(p[0])), type,
                                new Vec3(
                                        Double.parseDouble(p[2]),
                                        Double.parseDouble(p[3]),
                                        Double.parseDouble(p[4])),
                                p.length == 6 ? p[5] : "")))
                .toList();
    }

    private static String encodeDeltas(List<BlockDelta> deltas) {
        return deltas.stream()
                .map(d -> d.tick()
                        + "|" + d.dx() + "|" + d.dy() + "|" + d.dz() + "|"
                        + d.blockStateString().replace("\n", ""))
                .collect(Collectors.joining("\n", "", deltas.isEmpty() ? "" : "\n"));
    }

    private static List<BlockDelta> decodeDeltas(String text) {
        if (text == null || text.isBlank()) return List.of();
        return Arrays.stream(text.split("\n"))
                .filter(line -> !line.isBlank())
                .map(line -> line.split("\\|", 5))
                .filter(p -> p.length >= 5)
                .map(p -> new BlockDelta(
                        Math.max(0, Integer.parseInt(p[0])),
                        Integer.parseInt(p[1]),
                        Integer.parseInt(p[2]),
                        Integer.parseInt(p[3]),
                        p[4]))
                .toList();
    }
}
