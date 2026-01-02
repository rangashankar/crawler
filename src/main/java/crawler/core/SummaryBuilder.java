package crawler.core;

import crawler.util.TypeUtils;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class SummaryBuilder {
    private SummaryBuilder() {
    }

    public static Map<String, Object> build(List<Map<String, Object>> signals,
                                            Object baselineSummary,
                                            String baselinePath) {
        Map<String, Object> summary = new HashMap<>();
        Map<String, Integer> riskCounts = new HashMap<>();
        int total = 0;
        int unknown = 0;
        int actionable = 0;
        int newRisks = 0;
        int changedRisks = 0;
        int newModules = 0;

        for (Map<String, Object> item : signals) {
            total += 1;
            String risk = TypeUtils.getString(item, "risk", "UNKNOWN");
            riskCounts.put(risk, riskCounts.getOrDefault(risk, 0) + 1);
            if ("UNKNOWN".equals(risk)) {
                unknown += 1;
            }
            if (!"OK".equals(risk)) {
                actionable += 1;
            }
            if (TypeUtils.getBoolean(item, "new_risk", false)) {
                newRisks += 1;
            }
            if (TypeUtils.getBoolean(item, "risk_changed", false)) {
                changedRisks += 1;
            }
            if (TypeUtils.getBoolean(item, "new_module", false)) {
                newModules += 1;
            }
        }

        summary.put("total_modules", total);
        summary.put("actionable_modules", actionable);
        summary.put("unknown_modules", unknown);
        summary.put("risk_counts", riskCounts);
        if (baselineSummary != null) {
            summary.put("baseline_path", baselinePath);
            summary.put("new_risks", newRisks);
            summary.put("changed_risks", changedRisks);
            summary.put("new_modules", newModules);
        }
        return summary;
    }
}
