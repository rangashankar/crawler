package crawler.storage;

import crawler.util.JsonUtils;
import crawler.util.TypeUtils;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.WeekFields;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class HistoryStore {
    private HistoryStore() {
    }

    public static List<Map<String, Object>> loadHistory(Path path) {
        return JsonUtils.readList(path);
    }

    public static void saveSnapshot(Path path, Map<String, Object> snapshot) throws IOException {
        List<Map<String, Object>> history = loadHistory(path);
        history.add(snapshot);
        JsonUtils.write(path, history);
    }

    public static Map<String, Object> buildSnapshot(List<Map<String, Object>> signals) {
        int total = 0;
        int covered = 0;
        int runtimeHits = 0;
        for (Map<String, Object> item : signals) {
            total += TypeUtils.getInt(item, "lines_total", 0);
            covered += TypeUtils.getInt(item, "lines_covered", 0);
            runtimeHits += TypeUtils.getInt(item, "runtime_hits", 0);
        }
        double pct = total > 0 ? (covered / (double) total) * 100.0 : 0.0;
        Map<String, Object> snapshot = new HashMap<>();
        snapshot.put("week", weekKey());
        snapshot.put("coverage", Math.round(pct * 100.0) / 100.0);
        snapshot.put("runtime_hits", runtimeHits);
        snapshot.put("coverage_known", total > 0);
        return snapshot;
    }

    private static String weekKey() {
        Instant now = Instant.now();
        WeekFields wf = WeekFields.of(Locale.US);
        int week = now.atZone(ZoneOffset.UTC).get(wf.weekOfWeekBasedYear());
        int year = now.atZone(ZoneOffset.UTC).get(wf.weekBasedYear());
        return String.format("%d-W%02d", year, week);
    }
}
