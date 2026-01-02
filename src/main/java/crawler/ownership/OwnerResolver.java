package crawler.ownership;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class OwnerResolver {
    private OwnerResolver() {
    }

    public static Map<String, Object> resolveOwner(String path, Path repoRoot, Map<String, Object> config) {
        String relPath = repoRoot.relativize(Path.of(path)).toString().replace("\\", "/");
        Map<String, Object> mapping = asMap(config.get("mapping"));
        List<String> prefixes = new ArrayList<>(mapping.keySet());
        prefixes.remove("");
        prefixes.sort((a, b) -> {
            int len = Integer.compare(b.length(), a.length());
            if (len != 0) {
                return len;
            }
            return a.compareTo(b);
        });
        for (String prefix : prefixes) {
            if (!prefix.isEmpty() && relPath.startsWith(prefix)) {
                Object owner = mapping.get(prefix);
                if (owner instanceof Map) {
                    return new HashMap<>((Map<String, Object>) owner);
                }
                Map<String, Object> result = new HashMap<>();
                result.put("owner", owner);
                return result;
            }
        }

        List<String> codeownersPaths = asStringList(config.get("codeowners_paths"));
        for (String coPath : codeownersPaths) {
            Path absPath = repoRoot.resolve(coPath);
            if (!Files.exists(absPath)) {
                continue;
            }
            List<OwnerEntry> entries = loadCodeowners(absPath);
            for (OwnerEntry entry : entries) {
                if (entry.matches(relPath)) {
                    Map<String, Object> result = new HashMap<>();
                    result.put("owner", entry.owner);
                    return result;
                }
            }
        }

        Object fallback = mapping.getOrDefault("", "unknown@company.com");
        if (fallback instanceof Map) {
            return new HashMap<>((Map<String, Object>) fallback);
        }
        Map<String, Object> result = new HashMap<>();
        result.put("owner", fallback);
        return result;
    }

    private static List<OwnerEntry> loadCodeowners(Path path) {
        List<OwnerEntry> owners = new ArrayList<>();
        try (BufferedReader reader = Files.newBufferedReader(path)) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                String[] parts = trimmed.split("\\s+");
                if (parts.length < 2) {
                    continue;
                }
                owners.add(new OwnerEntry(parts[0], parts[1]));
            }
        } catch (IOException exc) {
            return List.of();
        }
        return owners;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return new HashMap<>();
    }

    private static List<String> asStringList(Object value) {
        if (value instanceof List) {
            List<String> out = new ArrayList<>();
            for (Object item : (List<?>) value) {
                out.add(String.valueOf(item));
            }
            return out;
        }
        return List.of();
    }

    private static final class OwnerEntry {
        private final Pattern pattern;
        private final String owner;

        private OwnerEntry(String glob, String owner) {
            this.pattern = Pattern.compile(globToRegex(glob));
            this.owner = owner;
        }

        private boolean matches(String path) {
            return pattern.matcher(path).matches();
        }

        private static String globToRegex(String glob) {
            String sanitized = glob.startsWith("/") ? glob.substring(1) : glob;
            StringBuilder builder = new StringBuilder("^");
            for (int i = 0; i < sanitized.length(); i++) {
                char ch = sanitized.charAt(i);
                switch (ch) {
                    case '*':
                        builder.append(".*");
                        break;
                    case '?':
                        builder.append('.');
                        break;
                    case '.':
                    case '(':
                    case ')':
                    case '+':
                    case '|':
                    case '^':
                    case '$':
                    case '@':
                    case '%':
                    case '{':
                    case '}':
                    case '[':
                    case ']':
                    case '\\':
                        builder.append('\\').append(ch);
                        break;
                    default:
                        builder.append(ch);
                }
            }
            builder.append('$');
            return builder.toString();
        }
    }
}
