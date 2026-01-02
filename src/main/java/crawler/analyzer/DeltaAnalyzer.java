package crawler.analyzer;

import crawler.util.TypeUtils;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class DeltaAnalyzer {
    private static final Pattern HUNK_RE = Pattern.compile("@@ -(\\d+)(?:,(\\d+))? \\+(\\d+)(?:,(\\d+))? @@");

    private DeltaAnalyzer() {
    }

    public static Map<String, Map<String, Object>> analyzeGitDelta(Path repoRoot) {
        ProcessBuilder builder = new ProcessBuilder("git", "diff", "--unified=0", "--no-color");
        builder.directory(repoRoot.toFile());
        String output;
        try {
            Process process = builder.start();
            output = readAll(process);
            int code = process.waitFor();
            if (code != 0 && code != 1) {
                return Map.of();
            }
        } catch (IOException | InterruptedException exc) {
            Thread.currentThread().interrupt();
            return Map.of();
        }

        Map<String, Map<String, Object>> deltas = new HashMap<>();
        String currentFile = null;
        String[] lines = output.split("\\R");
        for (String line : lines) {
            if (line.startsWith("+++ b/")) {
                currentFile = line.substring("+++ b/".length()).trim();
                continue;
            }
            Matcher matcher = HUNK_RE.matcher(line);
            if (matcher.find() && currentFile != null) {
                int addLen = TypeUtils.toInt(matcher.group(4), 1);
                Map<String, Object> entry = deltas.computeIfAbsent(currentFile, path -> {
                    Map<String, Object> data = new HashMap<>();
                    data.put("path", path);
                    data.put("lines_changed", 0);
                    data.put("covered_changed_lines", 0);
                    return data;
                });
                int changed = TypeUtils.getInt(entry, "lines_changed", 0) + addLen;
                entry.put("lines_changed", changed);
            }
        }
        return deltas;
    }

    private static String readAll(Process process) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line).append("\n");
            }
        }
        return builder.toString();
    }
}
