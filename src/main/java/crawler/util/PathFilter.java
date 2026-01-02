package crawler.util;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;

public final class PathFilter {
    private final List<PathMatcher> includes;
    private final List<PathMatcher> excludes;

    public PathFilter(List<String> includeGlobs, List<String> excludeGlobs) {
        this.includes = buildMatchers(includeGlobs);
        this.excludes = buildMatchers(excludeGlobs);
    }

    public boolean shouldInclude(Path root, Path path) {
        Path relPath = root.relativize(path);
        boolean included = includes.isEmpty() || matchesAny(includes, relPath);
        if (!included) {
            return false;
        }
        return !matchesAny(excludes, relPath);
    }

    private static List<PathMatcher> buildMatchers(List<String> globs) {
        List<PathMatcher> matchers = new ArrayList<>();
        if (globs == null) {
            return matchers;
        }
        for (String glob : globs) {
            if (glob == null || glob.isBlank()) {
                continue;
            }
            matchers.add(FileSystems.getDefault().getPathMatcher("glob:" + glob));
        }
        return matchers;
    }

    private static boolean matchesAny(List<PathMatcher> matchers, Path path) {
        for (PathMatcher matcher : matchers) {
            if (matcher.matches(path)) {
                return true;
            }
        }
        return false;
    }
}
