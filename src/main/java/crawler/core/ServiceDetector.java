package crawler.core;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ServiceDetector {
    private ServiceDetector() {
    }

    public static List<Map<String, String>> detectServices(Path repoRoot) {
        List<Map<String, String>> services = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        try {
            Files.walkFileTree(repoRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                    if (dir.endsWith("src/main/java")) {
                        Path serviceRoot = dir.getParent().getParent().getParent();
                        String service = serviceRoot.getFileName().toString();
                        Path testRoot = serviceRoot.resolve("src/test/java");
                        String key = serviceRoot.toString() + "::java";
                        if (!seen.contains(key)) {
                            Map<String, String> entry = new HashMap<>();
                            entry.put("service", service);
                            entry.put("language", "java");
                            entry.put("source_root", dir.toString());
                            entry.put("test_root", Files.isDirectory(testRoot) ? testRoot.toString() : "");
                            services.add(entry);
                            seen.add(key);
                        }
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exc) {
            // Ignore.
        }

        try {
            Files.walkFileTree(repoRoot, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                    boolean isTestsDir = dir.getFileName().toString().equals("tests")
                        || dir.getFileName().toString().equals("test");
                    boolean hasTestFiles = false;
                    if (!isTestsDir) {
                        try (var stream = Files.list(dir)) {
                            hasTestFiles = stream.anyMatch(path -> {
                                String name = path.getFileName().toString();
                                return name.startsWith("test_") || name.endsWith("_test.py");
                            });
                        }
                    }
                    if (!(isTestsDir || hasTestFiles)) {
                        return FileVisitResult.CONTINUE;
                    }
                    Path serviceRoot = isTestsDir ? dir.getParent() : dir;
                    Path sourceRoot = serviceRoot;
                    Path srcDir = serviceRoot.resolve("src");
                    if (Files.isDirectory(srcDir)) {
                        sourceRoot = srcDir;
                    }
                    String service = serviceRoot.getFileName().toString();
                    String key = serviceRoot.toString() + "::python";
                    if (!seen.contains(key)) {
                        Map<String, String> entry = new HashMap<>();
                        entry.put("service", service);
                        entry.put("language", "python");
                        entry.put("source_root", sourceRoot.toString());
                        entry.put("test_root", isTestsDir ? dir.toString() : serviceRoot.toString());
                        services.add(entry);
                        seen.add(key);
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException exc) {
            // Ignore.
        }
        return services;
    }
}
