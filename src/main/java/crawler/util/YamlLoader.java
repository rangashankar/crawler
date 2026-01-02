package crawler.util;

import org.yaml.snakeyaml.Yaml;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.Map;

public final class YamlLoader {
    private YamlLoader() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> load(Path path) {
        if (path == null || !Files.exists(path)) {
            return Collections.emptyMap();
        }
        Yaml yaml = new Yaml();
        try (InputStream in = Files.newInputStream(path)) {
            Object data = yaml.load(in);
            if (data instanceof Map) {
                return (Map<String, Object>) data;
            }
        } catch (IOException exc) {
            return Collections.emptyMap();
        }
        return Collections.emptyMap();
    }
}
