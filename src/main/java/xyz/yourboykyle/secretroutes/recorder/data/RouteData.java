package xyz.yourboykyle.secretroutes.recorder.data;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

public final class RouteData {
    public static final String DEFAULT_PROFILE = "default";

    private RouteData() {
    }

    public enum EventType {
        HELD("held"), PEARL("pearl"), ETHERWARP("etherwarp"), MINE("mine"),
        TNT("tnt"), PLACE("place"), BONZO("bonzo"), SECRET("secret");

        private static final Map<String, EventType> BY_ID = Arrays.stream(values())
                .collect(Collectors.toUnmodifiableMap(EventType::id, Function.identity()));

        private final String id;

        EventType(String id) {
            this.id = id;
        }

        public static Optional<EventType> fromId(String raw) {
            return raw == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(raw));
        }

        public String id() {
            return id;
        }
    }

    public enum SecretType {
        INTERACT("interact"), ITEM("item"), BAT("bat"), EXIT_ROUTE("exitroute");

        private static final Map<String, SecretType> BY_ID = Arrays.stream(values())
                .collect(Collectors.toUnmodifiableMap(SecretType::id, Function.identity()));

        private final String id;

        SecretType(String id) {
            this.id = id;
        }

        public static Optional<SecretType> fromId(String raw) {
            return raw == null ? Optional.empty() : Optional.ofNullable(BY_ID.get(raw.trim().toLowerCase(Locale.ROOT)));
        }

        public static List<String> allIds() {
            return Arrays.stream(values()).map(SecretType::id).toList();
        }

        public String id() {
            return id;
        }
    }

    public enum AnchorMode {
        CLAY(0), CORNER_NW(1), CORNER_NE(2), CORNER_SE(3), CORNER_SW(4);

        private final int index;

        AnchorMode(int index) {
            this.index = index;
        }

        public static AnchorMode fromIndex(int index) {
            return switch (index) {
                case 1 -> CORNER_NW;
                case 2 -> CORNER_NE;
                case 3 -> CORNER_SE;
                case 4 -> CORNER_SW;
                default -> CLAY;
            };
        }

        public int index() {
            return index;
        }

        public Vec3 resolve(Vec3 clayPos, List<Vec3> corners) {
            return this == CLAY || corners == null || corners.size() < 4 ? clayPos : corners.get(index - 1);
        }
    }

    public record ChunkKey(int x, int z) {
        public static ChunkKey fromBlockPos(BlockPos pos) {
            return new ChunkKey(pos.getX() >> 4, pos.getZ() >> 4);
        }
    }

    public record Frame(
            double x, double y, double z,
            double vx, double vy, double vz,
            float yaw, float pitch, float headYaw,
            int flags
    ) {
        public static final int ON_GROUND = 1, SNEAKING = 2, SPRINTING = 4;
        public static final Frame DEFAULT_START = new Frame(0, 64, 0, 0, 0, 0, 0, 0, 0, 0);

        public static int packFlags(boolean onGround, boolean sneaking, boolean sprinting) {
            return (onGround ? ON_GROUND : 0) | (sneaking ? SNEAKING : 0) | (sprinting ? SPRINTING : 0);
        }

        public boolean onGround() {
            return (flags & ON_GROUND) != 0;
        }

        public boolean sneaking() {
            return (flags & SNEAKING) != 0;
        }

        public boolean sprinting() {
            return (flags & SPRINTING) != 0;
        }

        public Vec3 pos() {
            return new Vec3(x, y, z);
        }

        public Vec3 velocity() {
            return new Vec3(vx, vy, vz);
        }
    }

    public record RouteEvent(int tick, EventType type, Vec3 pos, String data) {
        public RouteEvent {
            if (tick < 0) throw new IllegalArgumentException("tick must be >= 0");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(pos, "pos");
            data = data == null ? "" : data;
        }
    }

    public record BlockDelta(int tick, int dx, int dy, int dz, String blockStateString) {
        public BlockDelta {
            if (tick < 0) throw new IllegalArgumentException("tick must be >= 0");
            blockStateString = (blockStateString == null
                    || blockStateString.isBlank())
                    ? "minecraft:air" : blockStateString;
        }
    }

    public record Recording(
            long id,
            String room,
            String profile,
            int step,
            int recordedRotation,
            int durationTicks,
            long createdAtEpochMs,
            List<String> tags,
            List<Frame> frames,
            List<RouteEvent> events,
            List<BlockDelta> blockDeltas
    ) {
        public Recording {
            Objects.requireNonNull(room, "room");
            profile = RouteStorage.normalizeProfile(profile);
            step = Math.max(0, step);
            durationTicks = Math.max(0, durationTicks);
            tags = tags == null ? List.of() : List.copyOf(tags);
            frames = frames == null ? List.of() : List.copyOf(frames);
            events = events == null ? List.of() : List.copyOf(events);
            blockDeltas = blockDeltas == null ? List.of() : List.copyOf(blockDeltas);
        }

        public Recording withTags(List<String> newTags) {
            return new Recording(id, room, profile, step, recordedRotation,
                    durationTicks, createdAtEpochMs, newTags, frames, events, blockDeltas);
        }

        public Recording withId(long newId) {
            return new Recording(newId, room, profile, step, recordedRotation,
                    durationTicks, createdAtEpochMs, tags, frames, events, blockDeltas);
        }

        public double durationSeconds() {
            return durationTicks / 20.0;
        }

        public Vec3 worldPosAt(int tick, Vec3 anchor, int rotation) {
            if (frames.isEmpty()) return anchor;
            Frame f = frames.get(Math.clamp(tick, 0, frames.size() - 1));
            return RoomRoutes.toWorld(anchor, rotation, f.x(), f.y(), f.z());
        }
    }
}