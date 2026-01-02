package crawler.core;

import crawler.analyzer.ConfidenceScorer;
import crawler.analyzer.DeltaAnalyzer;
import crawler.analyzer.GapDetector;
import crawler.analyzer.SignalMerger;
import crawler.coverage.CoverageNormalizer;
import crawler.coverage.JacocoReader;
import crawler.coverage.PyCoverageReader;
import crawler.ownership.OwnerResolver;
import crawler.report.HtmlGenerator;
import crawler.scanner.staticanalysis.JavaStaticScanner;
import crawler.scanner.staticanalysis.PythonStaticScanner;
import crawler.storage.HistoryStore;
import crawler.util.JsonUtils;
import crawler.util.TypeUtils;
import crawler.util.YamlLoader;

import com.fasterxml.jackson.core.type.TypeReference;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class CrawlerRunner {
    private CrawlerRunner() {
    }

    public static void main(String[] args) throws Exception {
        Args parsed = Args.parse(args);
        Path repoRoot = Path.of(parsed.repoRoot).toAbsolutePath().normalize();
        Path configPath = repoRoot.resolve(parsed.configPath);
        Map<String, Object> config = YamlLoader.load(configPath);
        Map<String, Object> scannerConfig = asMap(getNested(config, "scanner"));
        List<String> includeGlobs = TypeUtils.toStringList(scannerConfig.get("include_globs"));
        List<String> excludeGlobs = TypeUtils.toStringList(scannerConfig.get("exclude_globs"));
        Map<String, Object> pythonConfig = asMap(scannerConfig.get("python"));
        boolean useAst = TypeUtils.getBoolean(pythonConfig, "use_ast", false);
        String pythonCmd = TypeUtils.getString(pythonConfig, "python_cmd", "python");
        Map<String, Object> javaConfig = asMap(scannerConfig.get("java"));
        boolean useJavaParser = TypeUtils.getBoolean(javaConfig, "use_parser", false);
        Set<String> modes = new HashSet<>();
        for (String mode : parsed.mode.split(",")) {
            String trimmed = mode.trim();
            if (!trimmed.isEmpty()) {
                modes.add(trimmed);
            }
        }
        if (parsed.autoCoverage && (parsed.jacocoXml == null || parsed.jacocoXml.isEmpty())) {
            String jacocoPath = autoGenerateCoverage(repoRoot, config);
            if (jacocoPath != null && !jacocoPath.isEmpty()) {
                parsed.jacocoXml = jacocoPath;
            } else {
                System.err.println("Warning: --auto-coverage requested but no JaCoCo XML found.");
            }
        }

        List<String> runtimePaths = new ArrayList<>();
        if (parsed.runtimeJava != null) {
            runtimePaths.add(parsed.runtimeJava);
        }
        if (parsed.runtimePython != null) {
            runtimePaths.add(parsed.runtimePython);
        }
        String baselinePath = parsed.baselinePath;
        if (baselinePath == null || baselinePath.isEmpty()) {
            baselinePath = TypeUtils.getString(asMap(getNested(config, "report")), "baseline_path", "");
        }
        Path reportPath = run(
            repoRoot,
            modes,
            Path.of(parsed.outputDir),
            config,
            runtimePaths,
            includeGlobs,
            excludeGlobs,
            useAst,
            pythonCmd,
            useJavaParser,
            baselinePath,
            parsed.jacocoXml != null && !parsed.jacocoXml.isEmpty() ? parsed.jacocoXml : (String) getNested(config, "coverage", "jacoco_xml"),
            parsed.pythonCoverageXml != null && !parsed.pythonCoverageXml.isEmpty() ? parsed.pythonCoverageXml : (String) getNested(config, "coverage", "python_xml")
        );
        System.out.println("Report generated: " + reportPath);
    }

    public static Path run(Path repoRoot,
                           Set<String> modes,
                           Path outputDir,
                           Map<String, Object> config,
                           List<String> runtimePaths,
                           List<String> includeGlobs,
                           List<String> excludeGlobs,
                           boolean useAst,
                           String pythonCmd,
                           boolean useJavaParser,
                           String baselinePath,
                           String jacocoXml,
                           String pyXml) throws Exception {
        List<Map<String, String>> services = parseServiceOverrides(config);
        if (services.isEmpty()) {
            services = ServiceDetector.detectServices(repoRoot);
        }
        List<Map<String, Object>> staticSignals = new ArrayList<>();
        for (Map<String, String> service : services) {
            String language = service.get("language");
            List<Map<String, Object>> signals;
            if ("java".equals(language)) {
                signals = JavaStaticScanner.scan(
                    service.get("source_root"),
                    service.get("test_root"),
                    useJavaParser,
                    includeGlobs,
                    excludeGlobs
                );
            } else {
                signals = PythonStaticScanner.scan(
                    service.get("source_root"),
                    service.get("test_root"),
                    useAst,
                    pythonCmd,
                    includeGlobs,
                    excludeGlobs
                );
            }
            staticSignals.addAll(attachServiceMetadata(signals, service));
        }

        List<Map<String, Object>> runtimeSignals = Collections.emptyList();
        if (modes.contains("runtime")) {
            runtimeSignals = loadRuntimeSignals(runtimePaths);
        }

        List<Map<String, Object>> coverages = new ArrayList<>();
        if (jacocoXml != null && !jacocoXml.isEmpty()) {
            coverages.addAll(JacocoReader.read(Path.of(jacocoXml)));
        }
        if (pyXml != null && !pyXml.isEmpty()) {
            coverages.addAll(PyCoverageReader.read(Path.of(pyXml)));
        }
        Map<String, Map<String, Object>> normalized = CoverageNormalizer.normalize(coverages);

        Map<String, Map<String, Object>> rawDeltas = DeltaAnalyzer.analyzeGitDelta(repoRoot);
        Map<String, String> moduleByPath = new HashMap<>();
        for (Map<String, Object> item : staticSignals) {
            String path = TypeUtils.getString(item, "source_path", "");
            String module = TypeUtils.getString(item, "module", "");
            if (!path.isEmpty() && !module.isEmpty()) {
                String rel = repoRoot.relativize(Path.of(path)).toString();
                moduleByPath.put(rel, module);
            }
        }
        Map<String, Map<String, Object>> deltas = new HashMap<>();
        for (Map.Entry<String, Map<String, Object>> entry : rawDeltas.entrySet()) {
            String path = entry.getKey();
            String module = moduleByPath.get(path);
            if (module == null) {
                for (Map.Entry<String, String> modEntry : moduleByPath.entrySet()) {
                    if (modEntry.getKey().endsWith(path)) {
                        module = modEntry.getValue();
                        break;
                    }
                }
            }
            if (module != null) {
                Map<String, Object> delta = new HashMap<>();
                delta.put("module", module);
                delta.put("lines_changed", TypeUtils.getInt(entry.getValue(), "lines_changed", 0));
                delta.put("covered_changed_lines", TypeUtils.getInt(entry.getValue(), "covered_changed_lines", 0));
                deltas.put(module, delta);
            }
        }

        List<Map<String, Object>> merged = SignalMerger.merge(
            staticSignals,
            runtimeSignals,
            normalized,
            deltas,
            List.of("test")
        );

        List<Map<String, Object>> scored = new ArrayList<>();
        boolean runtimeEnabled = modes.contains("runtime");
        boolean runtimeObserved = runtimeSignals.stream()
            .anyMatch(item -> TypeUtils.getInt(item, "runtime_hits", 0) > 0);
        for (Map<String, Object> item : merged) {
            item.put("runtime_enabled", runtimeEnabled);
            item.put("runtime_observed", runtimeObserved);
            GapDetector.RiskResult risk = GapDetector.detectRisk(item);
            item.put("risk", risk.risk);
            item.put("reason", risk.reason);
            item.put("confidence", ConfidenceScorer.score(item));
            scored.add(item);
        }

        scored = mapOwner(scored, repoRoot, asMap(getNested(config, "ownership")));
        scored = classifyTestTypes(scored);
        scored = applyExplainability(scored, runtimeEnabled, runtimeObserved);
        List<Map<String, Object>> baselineSignals = loadBaselineSignals(baselinePath);
        BaselineSummary baselineSummary = applyBaseline(scored, baselineSignals);

        Files.createDirectories(outputDir);
        Path reportPath = outputDir.resolve("report.html");
        Path historyPath = outputDir.resolve("history.json");
        boolean includeHistory = TypeUtils.getBoolean(asMap(getNested(config, "report")), "include_history", true);
        List<Map<String, Object>> history = includeHistory ? HistoryStore.loadHistory(historyPath) : List.of();

        String analysisMode = "Static only (runtime disabled)";
        if (runtimeEnabled && runtimeObserved) {
            analysisMode = "Static + Runtime";
        } else if (runtimeEnabled) {
            analysisMode = "Static + Runtime (no executions observed)";
        }
        String reportTitle = TypeUtils.getString(asMap(getNested(config, "report")), "title", "Test Intelligence Report");
        Map<String, Object> meta = new HashMap<>();
        meta.put("analysis_mode", analysisMode);
        if (baselineSummary != null) {
            meta.put("baseline_summary", baselineSummary.toMap());
        }
        HtmlGenerator.generate(reportPath, reportTitle, scored, history, meta);

        Map<String, Object> snapshot = HistoryStore.buildSnapshot(scored);
        HistoryStore.saveSnapshot(historyPath, snapshot);

        Path outputJson = outputDir.resolve("signals.json");
        JsonUtils.write(outputJson, scored);
        Path summaryJson = outputDir.resolve("summary.json");
        JsonUtils.write(summaryJson, SummaryBuilder.build(scored, baselineSummary, baselinePath));

        return reportPath;
    }

    private static List<Map<String, Object>> loadRuntimeSignals(List<String> paths) {
        List<Map<String, Object>> signals = new ArrayList<>();
        for (String path : paths) {
            if (path == null || path.isEmpty()) {
                continue;
            }
            Path file = Path.of(path);
            if (!Files.exists(file)) {
                continue;
            }
            try {
                String json = Files.readString(file);
                Map<String, Object> payload = JsonUtils.readValue(json, new TypeReference<Map<String, Object>>() {});
                Object classes = payload.get("classes");
                if (classes instanceof List) {
                    for (Object item : (List<?>) classes) {
                        if (item instanceof Map) {
                            signals.add(new HashMap<>((Map<String, Object>) item));
                        }
                    }
                }
                Object files = payload.get("files");
                if (files instanceof List) {
                    for (Object item : (List<?>) files) {
                        if (item instanceof Map) {
                            signals.add(new HashMap<>((Map<String, Object>) item));
                        }
                    }
                }
            } catch (IOException exc) {
                // Ignore parsing failures.
            }
        }
        return signals;
    }

    private static List<Map<String, Object>> attachServiceMetadata(List<Map<String, Object>> signals, Map<String, String> service) {
        for (Map<String, Object> item : signals) {
            item.put("service", service.get("service"));
            item.put("language", service.get("language"));
            item.put("source_root", service.get("source_root"));
            item.put("test_root", service.get("test_root"));
        }
        return signals;
    }

    private static List<Map<String, Object>> mapOwner(List<Map<String, Object>> signals, Path repoRoot, Map<String, Object> ownershipConfig) {
        for (Map<String, Object> item : signals) {
            String path = TypeUtils.getString(item, "source_path", "");
            if (path.isEmpty()) {
                continue;
            }
            Map<String, Object> ownerInfo = OwnerResolver.resolveOwner(path, repoRoot, ownershipConfig);
            if (ownerInfo.get("owner") != null) {
                item.put("owner", ownerInfo.get("owner"));
            }
            if (ownerInfo.get("slack") != null) {
                item.put("slack", ownerInfo.get("slack"));
            }
        }
        return signals;
    }

    private static List<Map<String, Object>> applyExplainability(List<Map<String, Object>> signals,
                                                                  boolean runtimeEnabled,
                                                                  boolean runtimeObserved) {
        for (Map<String, Object> item : signals) {
            boolean hasCoverage = item.containsKey("coverage_pct") || TypeUtils.getInt(item, "lines_total", 0) > 0;
            double coverage = TypeUtils.getDouble(item, "coverage_pct", 0.0);
            int runtimeHits = TypeUtils.getInt(item, "runtime_hits", 0);
            int changed = TypeUtils.getInt(item, "lines_changed", 0);
            String runtimeNote;
            if (!runtimeEnabled) {
                runtimeNote = "Runtime analysis disabled for this run.";
            } else if (runtimeHits > 0) {
                runtimeNote = "Runtime executed " + runtimeHits + " times.";
            } else {
                runtimeNote = "Runtime enabled but no executions observed for this module.";
            }
            if (hasCoverage) {
                item.put("explanation", runtimeNote + " Coverage is " + coverage + "% with " + changed + " changed lines.");
            } else {
                item.put("explanation", "Coverage data not ingested or tests were not executed in this run. " + runtimeNote);
            }
            item.put("reason", TypeUtils.getString(item, "reason", ""));
        }
        return signals;
    }

    private static List<Map<String, Object>> classifyTestTypes(List<Map<String, Object>> signals) {
        for (Map<String, Object> item : signals) {
            boolean coverageKnown = item.containsKey("coverage_pct") || TypeUtils.getInt(item, "lines_total", 0) > 0;
            List<String> coveredBy = new ArrayList<>();
            if (coverageKnown && TypeUtils.getInt(item, "static_test_refs", 0) > 0) {
                coveredBy.add("unit");
            }
            List<String> env = TypeUtils.toStringList(item.get("env"));
            if (coverageKnown && TypeUtils.getInt(item, "runtime_hits", 0) > 0 && env.contains("prod")) {
                coveredBy.add("integration");
            }
            List<String> missing = new ArrayList<>();
            if (coverageKnown) {
                if (!coveredBy.contains("unit")) {
                    missing.add("unit");
                }
                if (!coveredBy.contains("integration")) {
                    missing.add("integration");
                }
            }
            item.put("coverage_known", coverageKnown);
            item.put("covered_by", coveredBy);
            item.put("missing", missing);
        }
        return signals;
    }

    private static List<Map<String, Object>> loadBaselineSignals(String baselinePath) {
        if (baselinePath == null || baselinePath.isEmpty()) {
            return List.of();
        }
        return JsonUtils.readList(Path.of(baselinePath));
    }

    private static BaselineSummary applyBaseline(List<Map<String, Object>> signals, List<Map<String, Object>> baselineSignals) {
        if (baselineSignals == null || baselineSignals.isEmpty()) {
            return null;
        }
        Map<String, String> baselineRisk = new HashMap<>();
        for (Map<String, Object> item : baselineSignals) {
            String module = TypeUtils.getString(item, "module", "");
            if (!module.isEmpty()) {
                baselineRisk.put(module, TypeUtils.getString(item, "risk", ""));
            }
        }
        int newRisks = 0;
        int changedRisks = 0;
        int newModules = 0;
        for (Map<String, Object> item : signals) {
            String module = TypeUtils.getString(item, "module", "");
            String risk = TypeUtils.getString(item, "risk", "");
            String baseline = baselineRisk.get(module);
            boolean actionable = !risk.equals("OK");
            boolean baselineActionable = baseline != null && !baseline.equals("OK");
            boolean isNewModule = baseline == null;
            boolean riskChanged = baseline != null && !baseline.equals(risk);
            boolean newRisk = (isNewModule && actionable) || (!baselineActionable && actionable);
            item.put("baseline_risk", baseline);
            item.put("risk_changed", riskChanged);
            item.put("new_module", isNewModule);
            item.put("new_risk", newRisk);
            if (newRisk) {
                newRisks += 1;
            }
            if (riskChanged) {
                changedRisks += 1;
            }
            if (isNewModule) {
                newModules += 1;
            }
        }
        return new BaselineSummary(newRisks, changedRisks, newModules);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return new HashMap<>();
    }

    @SuppressWarnings("unchecked")
    private static Object getNested(Map<String, Object> map, String key) {
        if (map == null) {
            return null;
        }
        return map.get(key);
    }

    @SuppressWarnings("unchecked")
    private static Object getNested(Map<String, Object> map, String first, String second) {
        if (map == null) {
            return null;
        }
        Object obj = map.get(first);
        if (obj instanceof Map) {
            return ((Map<String, Object>) obj).get(second);
        }
        return null;
    }

    private static List<Map<String, String>> parseServiceOverrides(Map<String, Object> config) {
        Object raw = config.get("services");
        if (!(raw instanceof List)) {
            return List.of();
        }
        List<Map<String, String>> services = new ArrayList<>();
        for (Object item : (List<?>) raw) {
            if (!(item instanceof Map)) {
                continue;
            }
            Map<?, ?> map = (Map<?, ?>) item;
            Map<String, String> entry = new HashMap<>();
            for (Map.Entry<?, ?> field : map.entrySet()) {
                String key = String.valueOf(field.getKey());
                String value = String.valueOf(field.getValue());
                entry.put(key, value);
            }
            if (!entry.isEmpty()) {
                services.add(entry);
            }
        }
        return services;
    }

    private static String autoGenerateCoverage(Path repoRoot, Map<String, Object> config) {
        Path gradlew = repoRoot.resolve("gradlew");
        Path buildGradle = repoRoot.resolve("build.gradle");
        Path buildGradleKts = repoRoot.resolve("build.gradle.kts");
        Path pom = repoRoot.resolve("pom.xml");
        Map<String, Object> runtimeConfig = asMap(getNested(config, "runtime"));
        Map<String, Object> javaRuntimeConfig = asMap(getNested(runtimeConfig, "java"));
        List<String> coverageCommand = TypeUtils.toStringList(javaRuntimeConfig.get("coverage_command"));
        try {
            if (!coverageCommand.isEmpty()) {
                runCommand(repoRoot, coverageCommand);
            } else if (Files.isExecutable(gradlew)) {
                runCommand(repoRoot, List.of("./gradlew", "test", "jacocoTestReport"));
            } else if (Files.exists(buildGradle) || Files.exists(buildGradleKts)) {
                runCommand(repoRoot, List.of("gradle", "test", "jacocoTestReport"));
            } else if (Files.exists(pom)) {
                runCommand(repoRoot, List.of("mvn", "test", "jacoco:report"));
            }
        } catch (Exception exc) {
            return "";
        }
        Path jacocoGradle = repoRoot.resolve("build/reports/jacoco/test/jacocoTestReport.xml");
        if (Files.exists(jacocoGradle)) {
            return jacocoGradle.toString();
        }
        Path jacocoMaven = repoRoot.resolve("target/site/jacoco/jacoco.xml");
        if (Files.exists(jacocoMaven)) {
            return jacocoMaven.toString();
        }
        try {
            return Files.find(repoRoot, 8, (path, attrs) -> path.getFileName().toString().startsWith("jacoco") && path.toString().endsWith(".xml"))
                .map(Path::toString)
                .findFirst()
                .orElse("");
        } catch (IOException exc) {
            return "";
        }
    }

    private static void runCommand(Path repoRoot, List<String> command) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(command);
        builder.directory(repoRoot.toFile());
        builder.inheritIO();
        Process process = builder.start();
        int code = process.waitFor();
        if (code != 0) {
            throw new IOException("Command failed with exit code " + code + ": " + String.join(" ", command));
        }
    }

    private static final class Args {
        private String repoRoot = ".";
        private String mode = "static";
        private String outputDir = "./output";
        private String configPath = "config/crawler.yaml";
        private String jacocoXml = "";
        private String pythonCoverageXml = "";
        private String runtimeJava = "";
        private String runtimePython = "";
        private String baselinePath = "";
        private boolean autoCoverage = false;

        private static Args parse(String[] args) {
            Args parsed = new Args();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--repo-root":
                        parsed.repoRoot = nextValue(args, ++i, arg);
                        break;
                    case "--mode":
                        parsed.mode = nextValue(args, ++i, arg);
                        break;
                    case "--output":
                        parsed.outputDir = nextValue(args, ++i, arg);
                        break;
                    case "--config":
                        parsed.configPath = nextValue(args, ++i, arg);
                        break;
                    case "--jacoco-xml":
                        parsed.jacocoXml = nextValue(args, ++i, arg);
                        break;
                    case "--python-coverage-xml":
                        parsed.pythonCoverageXml = nextValue(args, ++i, arg);
                        break;
                    case "--runtime-java":
                        parsed.runtimeJava = nextValue(args, ++i, arg);
                        break;
                    case "--runtime-python":
                        parsed.runtimePython = nextValue(args, ++i, arg);
                        break;
                    case "--auto-coverage":
                        parsed.autoCoverage = true;
                        break;
                    case "--baseline":
                        parsed.baselinePath = nextValue(args, ++i, arg);
                        break;
                    default:
                        break;
                }
            }
            return parsed;
        }

        private static String nextValue(String[] args, int index, String arg) {
            if (index >= args.length) {
                throw new IllegalArgumentException(arg + " requires a value");
            }
            return args[index];
        }
    }

    private static final class BaselineSummary {
        private final int newRisks;
        private final int changedRisks;
        private final int newModules;

        private BaselineSummary(int newRisks, int changedRisks, int newModules) {
            this.newRisks = newRisks;
            this.changedRisks = changedRisks;
            this.newModules = newModules;
        }

        private Map<String, Object> toMap() {
            Map<String, Object> map = new HashMap<>();
            map.put("new_risks", newRisks);
            map.put("changed_risks", changedRisks);
            map.put("new_modules", newModules);
            return map;
        }
    }
}
