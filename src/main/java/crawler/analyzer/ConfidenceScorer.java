package crawler.analyzer;

import java.util.Map;

public final class ConfidenceScorer {
    private ConfidenceScorer() {
    }

    public static double score(Map<String, Object> signal) {
        double score = 0.3;
        if (signal.get("static_used_by") != null) {
            score += 0.2;
        }
        if (signal.get("runtime_hits") != null) {
            score += 0.2;
        }
        if (signal.get("lines_covered") != null) {
            score += 0.2;
        }
        if (signal.get("lines_changed") != null) {
            score += 0.1;
        }
        return Math.min(score, 0.99);
    }
}
