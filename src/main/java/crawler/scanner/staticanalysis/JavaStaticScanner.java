package crawler.scanner.staticanalysis;

import crawler.util.PathFilter;
import crawler.util.TypeUtils;

import com.github.javaparser.JavaParser;
import com.github.javaparser.ParserConfiguration;
import com.github.javaparser.ast.CompilationUnit;
import com.github.javaparser.ast.ImportDeclaration;
import com.github.javaparser.ast.body.MethodDeclaration;
import com.github.javaparser.ast.expr.AnnotationExpr;

import java.io.IOException;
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

public final class JavaStaticScanner {
    private static final Pattern PACKAGE_RE = Pattern.compile("^\\s*package\\s+([\\w\\.]+)\\s*;", Pattern.MULTILINE);
    private static final Pattern IMPORT_RE = Pattern.compile("^\\s*import\\s+([\\w\\.\\*]+)\\s*;", Pattern.MULTILINE);

    private JavaStaticScanner() {
    }

    public static List<Map<String, Object>> scan(String sourceRoot,
                                                 String testRoot,
                                                 boolean useParser,
                                                 List<String> includeGlobs,
                                                 List<String> excludeGlobs) {
        Map<String, Map<String, Object>> modules = new HashMap<>();
        Map<String, Set<String>> moduleImports = new HashMap<>();
        List<Path> sourceFiles = new ArrayList<>();
        Path root = Paths.get(sourceRoot);
        if (!Files.exists(root)) {
            return List.of();
        }
        PathFilter filter = new PathFilter(includeGlobs, excludeGlobs);
        try {
            Files.walk(root)
                .filter(path -> path.toString().endsWith(".java"))
                .filter(path -> filter.shouldInclude(root, path))
                .forEach(sourceFiles::add);
        } catch (IOException exc) {
            return List.of();
        }

        for (Path path : sourceFiles) {
            JavaParseResult parsed = useParser ? parseWithParser(path) : null;
            String module = parsed != null && parsed.module != null ? parsed.module : javaModuleName(path, root);
            Map<String, Object> entry = new HashMap<>();
            entry.put("module", module);
            entry.put("source_path", path.toString());
            if (parsed != null) {
                entry.put("static_method_count", parsed.methodCount);
                entry.put("static_annotations", new ArrayList<>(parsed.annotations));
            }
            modules.put(module, entry);
            moduleImports.put(module, parsed != null ? parsed.imports : parseImports(path));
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
                        .filter(path -> path.toString().endsWith(".java"))
                        .filter(path -> filter.shouldInclude(testPath, path))
                        .forEach(path -> testImports.put(path.toString(), useParser ? parseWithParser(path).imports : parseImports(path)));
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
            entry.put("source_path", modules.get(module).get("source_path"));
            if (modules.get(module).containsKey("static_method_count")) {
                entry.put("static_method_count", modules.get(module).get("static_method_count"));
            }
            if (modules.get(module).containsKey("static_annotations")) {
                entry.put("static_annotations", modules.get(module).get("static_annotations"));
            }
            results.add(entry);
        }
        return results;
    }

    private static String javaModuleName(Path filePath, Path sourceRoot) {
        Path relPath = sourceRoot.relativize(filePath);
        String className = filePath.getFileName().toString();
        if (className.endsWith(".java")) {
            className = className.substring(0, className.length() - 5);
        }
        String pkg = null;
        try {
            String text = Files.readString(filePath);
            Matcher matcher = PACKAGE_RE.matcher(text);
            if (matcher.find()) {
                pkg = matcher.group(1);
            }
        } catch (IOException exc) {
            // Fall through.
        }
        if (pkg != null && !pkg.isEmpty()) {
            return pkg + "." + className;
        }
        return className;
    }

    private static Set<String> parseImports(Path filePath) {
        Set<String> imports = new HashSet<>();
        try {
            String text = Files.readString(filePath);
            Matcher matcher = IMPORT_RE.matcher(text);
            while (matcher.find()) {
                String imp = matcher.group(1);
                if (imp.endsWith(".*")) {
                    imp = imp.substring(0, imp.length() - 2);
                }
                imports.add(imp);
            }
        } catch (IOException exc) {
            return Set.of();
        }
        return imports;
    }

    private static JavaParseResult parseWithParser(Path filePath) {
        ParserConfiguration config = new ParserConfiguration();
        JavaParser parser = new JavaParser(config);
        try {
            CompilationUnit cu = parser.parse(filePath).getResult().orElse(null);
            if (cu == null) {
                return null;
            }
            String pkg = cu.getPackageDeclaration().map(pd -> pd.getName().toString()).orElse("");
            String className = cu.getPrimaryTypeName().orElseGet(() -> {
                String name = filePath.getFileName().toString();
                return name.endsWith(".java") ? name.substring(0, name.length() - 5) : name;
            });
            String module = pkg.isEmpty() ? className : pkg + "." + className;
            Set<String> imports = new HashSet<>();
            for (ImportDeclaration imp : cu.getImports()) {
                String name = imp.getNameAsString();
                if (imp.isAsterisk()) {
                    name = name.replaceAll("\\.\\*$", "");
                }
                imports.add(name);
            }
            int methodCount = (int) cu.findAll(MethodDeclaration.class).size();
            Set<String> annotations = new HashSet<>();
            for (AnnotationExpr annotation : cu.findAll(AnnotationExpr.class)) {
                annotations.add(annotation.getNameAsString());
            }
            return new JavaParseResult(module, imports, methodCount, annotations);
        } catch (Exception exc) {
            return null;
        }
    }

    private static final class JavaParseResult {
        private final String module;
        private final Set<String> imports;
        private final int methodCount;
        private final Set<String> annotations;

        private JavaParseResult(String module, Set<String> imports, int methodCount, Set<String> annotations) {
            this.module = module;
            this.imports = imports;
            this.methodCount = methodCount;
            this.annotations = annotations;
        }
    }
}
