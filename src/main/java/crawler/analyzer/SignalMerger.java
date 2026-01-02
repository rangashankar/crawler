package crawler.analyzer;

import crawler.util.TypeUtils;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class SignalMerger {
    private SignalMerger() {
    }

    public static List<Map<String, Object>> merge(
        List<Map<String, Object>> staticSignals,
        List<Map<String, Object>> runtimeSignals,
        Map<String, Map<String, Object>> coverage,
        Map<String, Map<String, Object>> deltas,
        List<String> envContext
    ) {
        Map<String, Map<String, Object>> merged = new HashMap<>();
        for (Map<String, Object> item : staticSignals) {
            String module = TypeUtils.getString(item, "module", "");
            if (module.isEmpty()) {
                continue;
            }
            merged.put(module, new HashMap<>(item));
        }
        for (Map<String, Object> item : runtimeSignals) {
            String module = TypeUtils.getString(item, "module", "");
            if (module.isEmpty()) {
                continue;
            }
            merged.computeIfAbsent(module, k -> new HashMap<>()).putAll(item);
        }
        for (Map.Entry<String, Map<String, Object>> entry : coverage.entrySet()) {
            merged.computeIfAbsent(entry.getKey(), k -> new HashMap<>()).putAll(entry.getValue());
        }
        for (Map.Entry<String, Map<String, Object>> entry : deltas.entrySet()) {
            merged.computeIfAbsent(entry.getKey(), k -> new HashMap<>()).putAll(entry.getValue());
        }
        if (envContext != null && !envContext.isEmpty()) {
            for (Map<String, Object> item : merged.values()) {
                Set<String> combined = new HashSet<>();
                Object existing = item.get("env");
                if (existing != null) {
                    combined.addAll(TypeUtils.toStringList(existing));
                }
                combined.addAll(envContext);
                item.put("env", new ArrayList<>(combined));
            }
        }
        return new ArrayList<>(merged.values());
    }
}
