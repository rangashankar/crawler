package crawler.scanner.staticanalysis;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public final class ImportGraph {
    private ImportGraph() {
    }

    public static Map<String, Set<String>> buildGraph(Map<String, Set<String>> moduleImports) {
        Map<String, Set<String>> graph = new HashMap<>();
        for (Map.Entry<String, Set<String>> entry : moduleImports.entrySet()) {
            graph.put(entry.getKey(), new HashSet<>(entry.getValue()));
        }
        return graph;
    }

    public static Map<String, Set<String>> buildReverse(Map<String, Set<String>> graph) {
        Map<String, Set<String>> reverse = new HashMap<>();
        for (Map.Entry<String, Set<String>> entry : graph.entrySet()) {
            String mod = entry.getKey();
            for (String imp : entry.getValue()) {
                reverse.computeIfAbsent(imp, k -> new HashSet<>()).add(mod);
            }
        }
        return reverse;
    }

    public static Map<String, Integer> countFanIn(Map<String, Set<String>> reverse, Iterable<String> modules) {
        Map<String, Integer> counts = new HashMap<>();
        for (String mod : modules) {
            counts.put(mod, reverse.getOrDefault(mod, Set.of()).size());
        }
        return counts;
    }
}
