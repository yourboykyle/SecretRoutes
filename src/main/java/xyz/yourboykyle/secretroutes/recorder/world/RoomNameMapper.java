package xyz.yourboykyle.secretroutes.recorder.world;

import com.google.gson.Gson;
import xyz.yourboykyle.secretroutes.utils.LogUtils;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

public final class RoomNameMapper {
    private static volatile Map<String, String> drmToOdin = Map.of();
    private static volatile Map<String, String> drmLowerToExact = Map.of();
    private static volatile Map<String, String> odinLowerToDrm = Map.of();

    private RoomNameMapper() {
    }

    public static void load() {
        if (!drmToOdin.isEmpty()) return;
        try (InputStream stream = DungeonWorldLoader.class.getResourceAsStream(
                "/assets/secretroutesmod/drm_to_odin_mapping.json")) {
            if (stream == null) {
                LogUtils.info("drm_to_odin_mapping.json not found on classpath");
                return;
            }
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                Map<?, ?> parsed = new Gson().fromJson(reader, Map.class);
                if (parsed == null) return;
                Map<String, String> d2o = new HashMap<>(), dLow = new HashMap<>(), oLow = new HashMap<>();
                for (Map.Entry<?, ?> e : parsed.entrySet()) {
                    if (e.getKey() == null || e.getValue() == null) continue;
                    String drm = e.getKey().toString().trim(), odin = e.getValue().toString().trim();
                    if (drm.isEmpty() || odin.isEmpty()) continue;
                    d2o.put(drm, odin);
                    dLow.putIfAbsent(drm.toLowerCase(Locale.ROOT), drm);
                    oLow.putIfAbsent(odin.toLowerCase(Locale.ROOT), drm);
                }
                drmToOdin = Map.copyOf(d2o);
                drmLowerToExact = Map.copyOf(dLow);
                odinLowerToDrm = Map.copyOf(oLow);
            }
        } catch (Exception e) {
            LogUtils.error(e);
        }
    }

    public static List<String> getSuggestions(String rawRemaining) {
        load();
        String query = rawRemaining == null ? "" : rawRemaining.trim();
        if (query.startsWith("\"")) query = query.substring(1);
        String lowerQuery = query.toLowerCase(Locale.ROOT);
        String normQuery = normalize(query);

        return drmToOdin.entrySet().stream()
                .flatMap(e -> {
                    String drm = e.getKey() + "-DRM", odin = e.getValue() + "-Odin";
                    return odin.equalsIgnoreCase(drm) ? Stream.of(drm) : Stream.of(drm, odin);
                })
                .filter(c -> lowerQuery.isEmpty()
                        || c.toLowerCase(Locale.ROOT).contains(lowerQuery)
                        || normalize(c).contains(normQuery))
                .map(c -> c.contains(" ") ? "\"" + c + "\"" : c)
                .toList();
    }

    public static ResolvedName resolve(String rawInput) {
        load();
        String cleaned = rawInput == null ? "" : rawInput.trim();
        if (cleaned.length() >= 2 && cleaned.startsWith("\"") && cleaned.endsWith("\"")) {
            cleaned = cleaned.substring(1, cleaned.length() - 1).trim();
        }

        MatchSource forced = null;
        String lowerCleaned = cleaned.toLowerCase(Locale.ROOT);
        if (lowerCleaned.endsWith("-drm")) {
            cleaned = cleaned.substring(0, cleaned.length() - 4).trim();
            forced = MatchSource.DRM;
        } else if (lowerCleaned.endsWith("-odin")) {
            cleaned = cleaned.substring(0, cleaned.length() - 5).trim();
            forced = MatchSource.ODIN;
        }

        String lower = cleaned.toLowerCase(Locale.ROOT);
        String norm = normalize(cleaned);

        if (forced == MatchSource.DRM && drmLowerToExact.containsKey(lower)) {
            return resolvedDrm(drmLowerToExact.get(lower), MatchSource.DRM);
        }
        if (forced == MatchSource.ODIN && odinLowerToDrm.containsKey(lower)) {
            return resolvedDrm(odinLowerToDrm.get(lower), MatchSource.ODIN);
        }
        if (drmLowerToExact.containsKey(lower)) return resolvedDrm(drmLowerToExact.get(lower), MatchSource.DRM);
        if (odinLowerToDrm.containsKey(lower)) return resolvedDrm(odinLowerToDrm.get(lower), MatchSource.ODIN);

        for (Map.Entry<String, String> e : drmToOdin.entrySet()) {
            if (normalize(e.getKey()).equals(norm)) return new ResolvedName(e.getKey(), e.getValue(), MatchSource.DRM);
            if (normalize(e.getValue()).equals(norm))
                return new ResolvedName(e.getKey(), e.getValue(), MatchSource.ODIN);
        }
        return new ResolvedName(cleaned, null, forced != null ? forced : MatchSource.DIRECT);
    }

    private static ResolvedName resolvedDrm(String drm, MatchSource src) {
        return new ResolvedName(drm, drmToOdin.get(drm), src);
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).replaceAll("[\\s\\-_]+", "");
    }

    public enum MatchSource {
        DRM("DRM"), ODIN("Odin"), DIRECT("Direct");

        public final String label;

        MatchSource(String label) {
            this.label = label;
        }
    }

    public record ResolvedName(String drmName, String odinName, MatchSource source) {
    }
}
