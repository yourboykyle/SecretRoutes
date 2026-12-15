package xyz.yourboykyle.secretroutes.recorder.data;

import net.minecraft.world.phys.Vec3;
import xyz.yourboykyle.secretroutes.dungeons.detection.Rotations;
import xyz.yourboykyle.secretroutes.recorder.data.RouteData.Recording;

import java.util.*;

public final class RoomRoutes {
    private static final Comparator<Recording> LATEST_ORDER =
            Comparator.comparingLong(Recording::createdAtEpochMs)
                    .thenComparingLong(Recording::id);

    private static final List<Rotations> FLIP_CYCLE =
            List.of(Rotations.NORTH, Rotations.EAST, Rotations.SOUTH, Rotations.WEST);

    private final String room;
    private final List<String> profiles = new ArrayList<>();
    private final Map<String, Map<Integer, List<Recording>>> profileSteps = new HashMap<>();
    private final Map<String, Map<Integer, Long>> profileSelected = new HashMap<>();
    private String activeProfile = RouteData.DEFAULT_PROFILE;

    public RoomRoutes(String room) {
        this.room = Objects.requireNonNull(room, "room");
        this.profiles.add(RouteData.DEFAULT_PROFILE);
    }

    public static RoomRoutes load(String room) {
        RoomRoutes routes = new RoomRoutes(room);
        RouteStorage.profilesFor(room).forEach(routes::ensureProfile);
        RouteStorage.loadRoom(room).forEach(routes::add);

        for (String p : routes.profiles) {
            for (int step : routes.profileSteps.getOrDefault(p, Map.of()).keySet()) {
                long sel = RouteStorage.selectedFor(room, p, step);
                if (sel > 0)
                    routes.profileSelected
                            .computeIfAbsent(p, _ -> new HashMap<>())
                            .put(step, sel);
            }
        }
        return routes;
    }

    public static Vec3 toRelative(Vec3 a, Vec3 anchor, Rotations rotation) {
        double cx = anchor.x, cz = anchor.z;
        return switch (rotation == null ? Rotations.NONE : rotation) {
            case SOUTH, NONE -> new Vec3(a.x - cx, a.y, a.z - cz);
            case WEST -> new Vec3(a.z - cz, a.y, cx - a.x);
            case NORTH -> new Vec3(cx - a.x, a.y, cz - a.z);
            case EAST -> new Vec3(cz - a.z, a.y, a.x - cx);
        };
    }

    public static Vec3 toWorld(Vec3 anchor, int rotationOrdinal, double x, double y, double z) {
        Rotations[] vals = Rotations.values();
        return toWorld(anchor, vals[Math.floorMod(rotationOrdinal, vals.length)], x, y, z);
    }

    public static Vec3 toWorld(Vec3 anchor, Rotations rotation, double x, double y, double z) {
        double cx = anchor.x, cz = anchor.z;
        return switch (rotation == null ? Rotations.NONE : rotation) {
            case SOUTH, NONE -> new Vec3(x + cx, y, z + cz);
            case WEST -> new Vec3(cx - z, y, x + cz);
            case NORTH -> new Vec3(cx - x, y, cz - z);
            case EAST -> new Vec3(z + cx, y, cz - x);
        };
    }

    public static Rotations applyFlip(Rotations base, int flips) {
        if (base == null || base == Rotations.NONE) return Rotations.NONE;
        int idx = FLIP_CYCLE.indexOf(base);
        return idx < 0 ? base : FLIP_CYCLE.get(Math.floorMod(idx + flips, FLIP_CYCLE.size()));
    }

    public String room() {
        return room;
    }

    public String activeProfile() {
        return activeProfile;
    }

    public List<String> profiles() {
        return List.copyOf(profiles);
    }

    public void ensureProfile(String profileName) {
        String clean = RouteStorage.normalizeProfile(profileName);
        if (!profiles.contains(clean)) {
            profiles.add(clean);
            RouteStorage.createProfile(room, clean);
        }
        profileSteps.computeIfAbsent(clean, _ -> new TreeMap<>());
        profileSelected.computeIfAbsent(clean, _ -> new HashMap<>());
    }

    public void setActiveProfile(String profileName) {
        String clean = RouteStorage.normalizeProfile(profileName);
        ensureProfile(clean);
        this.activeProfile = clean;
    }

    public void add(Recording r) {
        String p = RouteStorage.normalizeProfile(r.profile());
        ensureProfile(p);
        profileSteps.computeIfAbsent(p, _ -> new TreeMap<>())
                .computeIfAbsent(r.step(), _ -> new ArrayList<>())
                .add(r);
    }

    public void remove(int step, long recordingId) {
        Map<Integer, List<Recording>> steps = profileSteps.get(activeProfile);
        if (steps != null) {
            List<Recording> list = steps.get(step);
            if (list != null) {
                list.removeIf(r -> r.id() == recordingId);
                if (list.isEmpty()) steps.remove(step);
            }
        }
        Map<Integer, Long> sel = profileSelected.get(activeProfile);
        if (sel != null && Objects.equals(sel.get(step), recordingId)) sel.remove(step);
        RouteStorage.delete(room, recordingId);
    }

    public void setTags(int step, long recordingId, List<String> tags) {
        List<String> clean = RouteStorage.sanitizeTags(tags);
        List<Recording> list = profileSteps.getOrDefault(activeProfile, Map.of()).get(step);
        if (list == null) return;
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).id() == recordingId) {
                list.set(i, list.get(i).withTags(clean));
                break;
            }
        }
        RouteStorage.updateTags(room, recordingId, clean);
    }

    public List<Recording> recordingsFor(int step) {
        List<Recording> list = profileSteps.getOrDefault(activeProfile, Map.of()).get(step);
        return list == null ? List.of() : List.copyOf(list);
    }

    public Optional<Recording> selectedOrDefault(int step) {
        List<Recording> list = recordingsFor(step);
        if (list.isEmpty()) return Optional.empty();
        Long chosenId = profileSelected.getOrDefault(activeProfile, Map.of()).get(step);
        if (chosenId != null) {
            Optional<Recording> explicit = list.stream()
                    .filter(r -> r.id() == chosenId)
                    .findFirst();
            if (explicit.isPresent()) return explicit;
        }
        return list.stream().max(LATEST_ORDER);
    }

    public boolean isExplicitlySelected(int step, long recordingId) {
        return Objects.equals(profileSelected.getOrDefault(activeProfile, Map.of()).get(step), recordingId);
    }

    public void setSelected(int step, long recordingId) {
        ensureProfile(activeProfile);
        profileSelected
                .computeIfAbsent(activeProfile, _ -> new HashMap<>())
                .put(step, recordingId);
        RouteStorage.select(room, activeProfile, step, recordingId);
    }

    public List<Integer> stepNumbers() {
        return List.copyOf(profileSteps.getOrDefault(activeProfile, Map.of()).keySet());
    }
}
