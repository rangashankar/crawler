package crawler.coverage;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CoverageNormalizer {
    private CoverageNormalizer() {
    }

    public static Map<String, Map<String, Object>> normalize(List<Map<String, Object>> coverages) {
        Map<String, Map<String, Object>> normalized = new HashMap<>();
        for (Map<String, Object> item : coverages) {
            String module = (String) item.get("module");
            if (module == null || module.isEmpty()) {
                continue;
            }
            Map<String, Object> agg = normalized.computeIfAbsent(module, k -> {
                Map<String, Object> entry = new HashMap<>();
                entry.put("lines_total", 0);
                entry.put("lines_covered", 0);
                return entry;
            });
            int linesTotal = ((Number) agg.get("lines_total")).intValue();
            int linesCovered = ((Number) agg.get("lines_covered")).intValue();
            linesTotal += ((Number) item.getOrDefault("lines_total", 0)).intValue();
            linesCovered += ((Number) item.getOrDefault("lines_covered", 0)).intValue();
            agg.put("lines_total", linesTotal);
            agg.put("lines_covered", linesCovered);
        }
        Map<String, Map<String, Object>> results = new HashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : normalized.entrySet()) {
            String module = entry.getKey();
            Map<String, Object> data = entry.getValue();
            int total = ((Number) data.get("lines_total")).intValue();
            int covered = ((Number) data.get("lines_covered")).intValue();
            double pct = total > 0 ? (covered / (double) total) * 100.0 : 0.0;
            Map<String, Object> result = new HashMap<>();
            result.put("module", module);
            result.put("lines_total", total);
            result.put("lines_covered", covered);
            result.put("coverage_pct", Math.round(pct * 100.0) / 100.0);
            results.put(module, result);
        }
        return results;
    }
}
