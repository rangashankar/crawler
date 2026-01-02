package crawler.scanner.staticanalysis;

import crawler.util.JsonUtils;
import crawler.util.PathFilter;
import crawler.util.TypeUtils;

import com.fasterxml.jackson.core.type.TypeReference;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class PythonStaticScanner {
    private static final Pattern IMPORT_RE = Pattern.compile("^\\s*import\\s+(.+)$");
    private static final Pattern FROM_RE = Pattern.compile("^\\s*from\\s+([\\w\\.]+)\\s+import\\s+(.+)$");

    private PythonStaticScanner() {
    }

    public static List<Map<String, Object>> scan(String sourceRoot,
                                                 String testRoot,
                                                 boolean useAst,
                                                 String pythonCmd,
                                                 List<String> includeGlobs,
                                                 List<String> excludeGlobs) {
        Map<String, Map<String, Object>> modules = new HashMap<>();
        Map<String, Set<String>> moduleImports = new HashMap<>();
        Path root = Paths.get(sourceRoot);
        if (!Files.exists(root)) {
            return List.of();
        }
        PathFilter filter = new PathFilter(includeGlobs, excludeGlobs);
        try {
            Files.walk(root)
                .filter(path -> path.toString().endsWith(".py"))
                .filter(path -> filter.shouldInclude(root, path))
                .forEach(path -> {
                    String module = moduleName(path, root);
                    ImportResult imports = useAst ? parseImportsWithAst(path, pythonCmd) : null;
                    if (imports == null) {
                        imports = parseImports(path);
                    }
                    Map<String, Object> entry = new HashMap<>();
                    entry.put("module", module);
                    entry.put("dynamic_imports", imports.dynamic);
                    entry.put("source_path", path.toString());
                    modules.put(module, entry);
                    moduleImports.put(module, imports.imports);
                });
        } catch (IOException exc) {
            return List.of();
        }

        Map<String, Set<String>> graph = ImportGraph.buildGraph(moduleImports);
        Map<String, Set<String>> reverse = ImportGraph.buildReverse(graph);
        Map<String, Integer> fanIn = ImportGraph.countFanIn(reverse, modules.keySet());

        Map<String, Set<String>> testImports = new HashMap<>();
        if (testRoot != null && !testRoot.isEmpty()) {
            Path testPath = Paths.get(testRoot);
            if (Files.exists(testPath)) {
                try {
                    Files.walk(testPath)
                        .filter(path -> path.toString().endsWith(".py"))
                        .filter(path -> filter.shouldInclude(testPath, path))
                        .forEach(path -> {
                            ImportResult imports = useAst ? parseImportsWithAst(path, pythonCmd) : null;
                            if (imports == null) {
                                imports = parseImports(path);
                            }
                            testImports.put(path.toString(), imports.imports);
                        });
                } catch (IOException exc) {
                    // Ignore test import scan failures.
                }
            }
        }

        Map<String, Integer> testRefs = new HashMap<>();
        for (String module : modules.keySet()) {
            testRefs.put(module, 0);
        }
        if (!testImports.isEmpty()) {
            for (String module : modules.keySet()) {
                for (Set<String> imports : testImports.values()) {
                    for (String imp : imports) {
                        if (module.startsWith(imp) || imp.startsWith(module)) {
                            testRefs.put(module, TypeUtils.toInt(testRefs.get(module), 0) + 1);
                            break;
                        }
                    }
                }
            }
        }

        List<Map<String, Object>> results = new ArrayList<>();
        for (String module : modules.keySet()) {
            Map<String, Object> entry = new HashMap<>();
            entry.put("module", module);
            entry.put("static_used_by", fanIn.getOrDefault(module, 0));
            entry.put("static_test_refs", testRefs.getOrDefault(module, 0));
            entry.put("dynamic_imports", modules.get(module).get("dynamic_imports"));
            entry.put("source_path", modules.get(module).get("source_path"));
            results.add(entry);
        }
        return results;
    }

    private static String moduleName(Path filePath, Path sourceRoot) {
        Path rel = sourceRoot.relativize(filePath);
        String relPath = rel.toString().replace(java.io.File.separatorChar, '.');
        if (relPath.endsWith(".py")) {
            relPath = relPath.substring(0, relPath.length() - 3);
        }
        if (relPath.endsWith(".__init__")) {
            relPath = relPath.substring(0, relPath.length() - "__init__".length() - 1);
        }
        return relPath;
    }

    private static ImportResult parseImports(Path filePath) {
        Set<String> imports = new HashSet<>();
        boolean dynamic = false;
        List<String> lines;
        try {
            lines = Files.readAllLines(filePath);
        } catch (IOException exc) {
            return new ImportResult(imports, false);
        }
        StringBuilder buffer = new StringBuilder();
        int parenDepth = 0;
        boolean collecting = false;
        for (String rawLine : lines) {
            String line = stripComment(rawLine);
            if (line.isBlank()) {
                continue;
            }
            String trimmed = line.trim();
            if (collecting) {
                buffer.append(' ').append(trimmed);
            } else if (trimmed.startsWith("import ") || trimmed.startsWith("from ")) {
                buffer.setLength(0);
                buffer.append(trimmed);
            } else {
                continue;
            }
            parenDepth += countDelta(trimmed);
            boolean endsWithSlash = trimmed.endsWith("\\");
            if (parenDepth > 0 || endsWithSlash) {
                collecting = true;
                continue;
            }
            collectImports(buffer.toString(), imports);
            collecting = false;
            parenDepth = 0;
        }
        String text = String.join("\n", lines);
        if (text.contains("__import__(") || text.contains("import_module(")) {
            dynamic = true;
        }
        return new ImportResult(imports, dynamic);
    }

    private static ImportResult parseImportsWithAst(Path filePath, String pythonCmd) {
        String cmd = pythonCmd == null || pythonCmd.isBlank() ? "python" : pythonCmd;
        String script = "import ast, json, sys\\n"
            + "path = sys.argv[1]\\n"
            + "with open(path, 'r', encoding='utf-8', errors='ignore') as f:\\n"
            + "    text = f.read()\\n"
            + "tree = ast.parse(text)\\n"
            + "imports = set()\\n"
            + "dynamic = False\\n"
            + "class Visitor(ast.NodeVisitor):\\n"
            + "    def visit_Import(self, node):\\n"
            + "        for alias in node.names:\\n"
            + "            imports.add(alias.name)\\n"
            + "    def visit_ImportFrom(self, node):\\n"
            + "        if node.module:\\n"
            + "            imports.add(node.module)\\n"
            + "    def visit_Call(self, node):\\n"
            + "        nonlocal dynamic\\n"
            + "        if isinstance(node.func, ast.Name) and node.func.id == '__import__':\\n"
            + "            dynamic = True\\n"
            + "        if isinstance(node.func, ast.Attribute) and node.func.attr == 'import_module':\\n"
            + "            dynamic = True\\n"
            + "        self.generic_visit(node)\\n"
            + "Visitor().visit(tree)\\n"
            + "print(json.dumps({'imports': sorted(imports), 'dynamic': dynamic}))\\n";
        ProcessBuilder builder = new ProcessBuilder(cmd, "-c", script, filePath.toString());
        try {
            Process process = builder.start();
            StreamCollector stderr = new StreamCollector(process.getErrorStream());
            stderr.start();
            String output = readAll(process);
            int code = process.waitFor();
            stderr.join();
            if (code != 0) {
                return null;
            }
            Map<String, Object> payload = JsonUtils.readValue(output, new TypeReference<Map<String, Object>>() {});
            List<String> imports = new ArrayList<>();
            Object raw = payload.get("imports");
            if (raw instanceof List) {
                for (Object item : (List<?>) raw) {
                    imports.add(String.valueOf(item));
                }
            }
            boolean dynamic = Boolean.TRUE.equals(payload.get("dynamic"));
            return new ImportResult(new HashSet<>(imports), dynamic);
        } catch (Exception exc) {
            return null;
        }
    }

    private static String readAll(Process process) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                builder.append(line);
            }
        }
        return builder.toString();
    }

    private static final class StreamCollector extends Thread {
        private final java.io.InputStream stream;

        private StreamCollector(java.io.InputStream stream) {
            this.stream = stream;
        }

        @Override
        public void run() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                while (reader.readLine() != null) {
                    // Drain stderr to avoid blocking.
                }
            } catch (IOException exc) {
                // Ignore.
            }
        }
    }

    private static void collectImports(String statement, Set<String> imports) {
        String cleaned = statement.replace("\\", " ").replace("(", " ").replace(")", " ");
        Matcher importMatcher = IMPORT_RE.matcher(cleaned);
        if (importMatcher.find()) {
            String list = importMatcher.group(1);
            for (String part : list.split(",")) {
                String item = stripAlias(part);
                if (!item.isEmpty()) {
                    imports.add(item);
                }
            }
            return;
        }
        Matcher fromMatcher = FROM_RE.matcher(cleaned);
        if (fromMatcher.find()) {
            String module = fromMatcher.group(1);
            module = module.replaceFirst("^\\.+", "");
            if (!module.isEmpty()) {
                imports.add(module);
            }
        }
    }

    private static String stripAlias(String value) {
        String item = value.trim();
        int asIndex = item.indexOf(" as ");
        if (asIndex >= 0) {
            item = item.substring(0, asIndex).trim();
        }
        return item;
    }

    private static String stripComment(String line) {
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (ch == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (ch == '#' && !inSingle && !inDouble) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static int countDelta(String text) {
        int delta = 0;
        boolean inSingle = false;
        boolean inDouble = false;
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (ch == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (!inSingle && !inDouble) {
                if (ch == '(') {
                    delta++;
                } else if (ch == ')') {
                    delta--;
                }
            }
        }
        return delta;
    }

    private static final class ImportResult {
        private final Set<String> imports;
        private final boolean dynamic;

        private ImportResult(Set<String> imports, boolean dynamic) {
            this.imports = imports;
            this.dynamic = dynamic;
        }
    }
}
