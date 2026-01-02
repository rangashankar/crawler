package crawler.analyzer;

import crawler.util.TypeUtils;

import java.util.Map;

public final class GapDetector {
    private GapDetector() {
    }

    public static RiskResult detectRisk(Map<String, Object> signal) {
        boolean runtimeEnabled = TypeUtils.getBoolean(signal, "runtime_enabled", false);
        int runtimeHits = TypeUtils.getInt(signal, "runtime_hits", 0);
        boolean runtimeObserved = TypeUtils.getBoolean(signal, "runtime_observed", false);
        boolean hasCoverage = signal.containsKey("coverage_pct") || TypeUtils.getInt(signal, "lines_total", 0) > 0;
        double coverage = TypeUtils.getDouble(signal, "coverage_pct", TypeUtils.getDouble(signal, "coverage", 0));
        int changedLines = TypeUtils.getInt(signal, "lines_changed", 0);
        int fanIn = TypeUtils.getInt(signal, "static_used_by", 0);

        if (!hasCoverage && (!runtimeEnabled || runtimeHits == 0)) {
            return new RiskResult("UNKNOWN", "No test signals available");
        }
        if (runtimeHits > 0 && coverage < 40) {
            return new RiskResult("CRITICAL", "Executed at runtime with low coverage");
        }
        if (changedLines > 0 && coverage < 60) {
            return new RiskResult("BLOCKER", "Changed code with insufficient coverage");
        }
        if (fanIn >= 5 && coverage < 50) {
            return new RiskResult("HIGH", "High fan-in module with low coverage");
        }
        if (runtimeEnabled && runtimeObserved && coverage >= 80 && runtimeHits == 0) {
            return new RiskResult("LOW", "Covered but never executed in runtime data");
        }
        if (coverage < 50) {
            return new RiskResult("MEDIUM", "Low coverage");
        }
        if (coverage >= 80) {
            return new RiskResult("OK", "Coverage meets threshold");
        }
        return new RiskResult("MEDIUM", "Moderate coverage");
    }

    public static final class RiskResult {
        public final String risk;
        public final String reason;

        public RiskResult(String risk, String reason) {
            this.risk = risk;
            this.reason = reason;
        }
    }
}
