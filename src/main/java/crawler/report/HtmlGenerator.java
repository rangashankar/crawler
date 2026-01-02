package crawler.report;

import crawler.util.TypeUtils;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class HtmlGenerator {
    private HtmlGenerator() {
    }

    public static void generate(Path outputPath, String title, List<Map<String, Object>> signals,
                                List<Map<String, Object>> history, Map<String, Object> meta) throws IOException {
        String template = loadTemplate();
        String analysisMode = "";
        if (meta != null && meta.get("analysis_mode") != null) {
            analysisMode = "<div class='banner'>Analysis mode: " + meta.get("analysis_mode") + "</div>";
        }
        double unknownRatio = 0.0;
        if (signals != null && !signals.isEmpty()) {
            long unknownCount = signals.stream().filter(s -> "UNKNOWN".equals(s.get("risk"))).count();
            unknownRatio = unknownCount / (double) signals.size();
        }
        String legendList = "<ul class='compact-list'>"
            + "<li>NO_SIGNAL → No coverage or runtime data</li>"
            + "<li>PARTIAL_SIGNAL → Coverage OR runtime only</li>"
            + "<li>FULL_SIGNAL → Coverage + runtime</li>"
            + "</ul>";
        String baselineCard = renderBaselineSummary(meta);
        String content;
        if (unknownRatio >= 0.5) {
            String legend = "<div class='card'>"
                + "<div class='grid'>"
                + "<div><strong>Signal Legend</strong>" + legendList + "</div>"
                + "<div><strong>Next Recommended Actions</strong>"
                + "<ul class='compact-list'>"
                + "<li>Ingest unit test coverage (JaCoCo / coverage.py)</li>"
                + "<li>Enable runtime analysis in CI for real execution data</li>"
                + "<li>Configure CODEOWNERS to route findings</li>"
                + "<li>Re-run report to surface real risk</li>"
                + "</ul>"
                + "</div>"
                + "</div>"
                + "</div>";
            content = analysisMode + renderSummary(signals) + baselineCard + legend;
        } else {
            String legend = "<div class='card'>"
                + "<div><strong>Signal Legend</strong></div>"
                + legendList
                + "</div>";
            content = analysisMode + renderSummary(signals) + baselineCard + legend;
        }
        if (history != null) {
            content += renderHistory(history);
        }
        if (signals != null) {
            for (Map<String, Object> signal : signals) {
                content += renderSignal(signal);
            }
        }
        String rendered = template
            .replace("{{TITLE}}", title)
            .replace("{{SUBTITLE}}", "Generated " + Instant.now().toString())
            .replace("{{CONTENT}}", content);
        Files.createDirectories(outputPath.getParent());
        Files.writeString(outputPath, rendered, StandardCharsets.UTF_8);
    }

    private static String loadTemplate() {
        try (InputStream stream = HtmlGenerator.class.getResourceAsStream("/report/templates/base.html")) {
            if (stream != null) {
                return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            }
        } catch (IOException exc) {
            // Fall through.
        }
        return "<html><head><title>{{TITLE}}</title></head><body>{{CONTENT}}</body></html>";
    }

    private static String renderSignal(Map<String, Object> signal) {
        String module = TypeUtils.getString(signal, "module", "unknown");
        String risk = TypeUtils.getString(signal, "risk", "OK");
        String reason = TypeUtils.getString(signal, "reason", "");
        String explanation = TypeUtils.getString(signal, "explanation", "");
        double coverage = TypeUtils.getDouble(signal, "coverage_pct", 0.0);
        int runtimeHits = TypeUtils.getInt(signal, "runtime_hits", 0);
        int staticUsedBy = TypeUtils.getInt(signal, "static_used_by", 0);
        int changed = TypeUtils.getInt(signal, "lines_changed", 0);
        String owner = TypeUtils.getString(signal, "owner", "");
        boolean coverageKnown = TypeUtils.getBoolean(signal, "coverage_known", false);
        String coverageLabel = coverageKnown ? "" : "Test coverage: UNKNOWN";
        String coveredBy = String.join(", ", TypeUtils.toStringList(signal.get("covered_by")));
        String missing = String.join(", ", TypeUtils.toStringList(signal.get("missing")));
        String ownerLine = "";
        if (!owner.isEmpty() && !"unknown@company.com".equals(owner)) {
            ownerLine = "Owner: " + owner + " | ";
        }
        String coverageDetail;
        if (coverageKnown) {
            coverageDetail = "<div class='muted'>" + ownerLine + "Covered by: "
                + (coveredBy.isEmpty() ? "n/a" : coveredBy)
                + " | Missing: " + (missing.isEmpty() ? "n/a" : missing)
                + "</div>";
        } else {
            coverageDetail = "<div class='muted'>" + coverageLabel + "</div>";
        }
        String signalBadge = signalBadge(signalStatus(signal));
        String fanInClass = faninClass(staticUsedBy);
        String explainHtml = explainLines(explanation);
        return "<div class='card'>"
            + "<div><strong>" + module + "</strong> " + riskBadge(risk) + " " + signalBadge + "</div>"
            + "<div class='muted'>" + reason + "</div>"
            + explainHtml
            + "<div>Coverage: " + coverage + "% | Runtime hits: " + runtimeHits + " | Fan-in: "
            + "<span class='fanin " + fanInClass + "'>" + staticUsedBy + "</span>"
            + " | Changed lines: " + changed + "</div>"
            + coverageDetail
            + "</div>";
    }

    private static String renderSummary(List<Map<String, Object>> signals) {
        int total = signals.size();
        int unknown = (int) signals.stream().filter(s -> "UNKNOWN".equals(s.get("risk"))).count();
        int critical = (int) signals.stream().filter(s -> "CRITICAL".equals(s.get("risk"))).count();
        int blocker = (int) signals.stream().filter(s -> "BLOCKER".equals(s.get("risk"))).count();
        int high = (int) signals.stream().filter(s -> "HIGH".equals(s.get("risk"))).count();
        int ok = (int) signals.stream().filter(s -> "OK".equals(s.get("risk"))).count();
        return "<div class='card'>"
            + "<div class='grid'>"
            + "<div class='summary-item'><div class='label'>Total modules</div><div class='value'>" + total + "</div></div>"
            + "<div class='summary-item unknown'><div class='label'>Unknown / No Signal</div><div class='value'>" + unknown + "</div></div>"
            + "<div class='summary-item critical'><div class='label'>Critical</div><div class='value'>" + critical + "</div></div>"
            + "<div class='summary-item blocker'><div class='label'>Blocker</div><div class='value'>" + blocker + "</div></div>"
            + "<div class='summary-item high'><div class='label'>High</div><div class='value'>" + high + "</div></div>"
            + "<div class='summary-item ok'><div class='label'>OK</div><div class='value'>" + ok + "</div></div>"
            + "</div>"
            + "<div class='muted'>UNKNOWN means insufficient test or runtime data — not low risk.</div>"
            + "</div>";
    }

    private static String renderHistory(List<Map<String, Object>> history) {
        if (history == null || history.isEmpty()) {
            return "<div class='card'><div><strong>Coverage trend unavailable (no historical data ingested)</strong></div></div>";
        }
        List<Map<String, Object>> valid = new ArrayList<>();
        for (Map<String, Object> item : history) {
            if (TypeUtils.getBoolean(item, "coverage_known", false)) {
                valid.add(item);
            }
        }
        if (valid.size() < 2) {
            return "<div class='card'><div><strong>Coverage trend unavailable (no historical data ingested)</strong></div></div>";
        }
        int start = Math.max(0, valid.size() - 8);
        List<String> points = new ArrayList<>();
        for (int i = start; i < valid.size(); i++) {
            Map<String, Object> item = valid.get(i);
            points.add(item.get("week") + ": " + item.get("coverage") + "%");
        }
        return "<div class='card'>"
            + "<div><strong>Coverage trend (last 8)</strong></div>"
            + "<div class='muted'>" + String.join(", ", points) + "</div>"
            + "</div>";
    }

    @SuppressWarnings("unchecked")
    private static String renderBaselineSummary(Map<String, Object> meta) {
        if (meta == null) {
            return "";
        }
        Object raw = meta.get("baseline_summary");
        if (!(raw instanceof Map)) {
            return "";
        }
        Map<String, Object> summary = (Map<String, Object>) raw;
        int newRisks = TypeUtils.getInt(summary, "new_risks", 0);
        int changedRisks = TypeUtils.getInt(summary, "changed_risks", 0);
        int newModules = TypeUtils.getInt(summary, "new_modules", 0);
        return "<div class='card'>"
            + "<div><strong>Baseline comparison</strong></div>"
            + "<div class='muted'>New risks: " + newRisks
            + " | Changed risks: " + changedRisks
            + " | New modules: " + newModules + "</div>"
            + "</div>";
    }

    private static String riskBadge(String risk) {
        return "<span class='risk " + risk + "'>" + risk + "</span>";
    }

    private static String signalBadge(String status) {
        return "<span class='signal " + status + "'>" + status + "</span>";
    }

    private static String signalStatus(Map<String, Object> signal) {
        boolean coverageKnown = TypeUtils.getBoolean(signal, "coverage_known", false);
        int runtimeHits = TypeUtils.getInt(signal, "runtime_hits", 0);
        if (!coverageKnown && runtimeHits == 0) {
            return "NO_SIGNAL";
        }
        if (coverageKnown && runtimeHits > 0) {
            return "FULL_SIGNAL";
        }
        return "PARTIAL_SIGNAL";
    }

    private static String faninClass(int fanIn) {
        if (fanIn >= 5) {
            return "high";
        }
        if (fanIn >= 2) {
            return "medium";
        }
        return "low";
    }

    private static String explainLines(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String[] parts = text.split("\\.");
        List<String> lines = new ArrayList<>();
        for (String part : parts) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                lines.add(trimmed);
            }
        }
        if (lines.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder("<ul class='explain-list'>");
        for (String line : lines) {
            builder.append("<li>").append(line).append("</li>");
        }
        builder.append("</ul>");
        return builder.toString();
    }
}
