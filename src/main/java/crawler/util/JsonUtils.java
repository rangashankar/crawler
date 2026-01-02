package crawler.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

public final class JsonUtils {
    private static final ObjectMapper MAPPER = new ObjectMapper()
        .enable(SerializationFeature.INDENT_OUTPUT);

    private JsonUtils() {
    }

    public static List<Map<String, Object>> readList(Path path) {
        if (path == null || !Files.exists(path)) {
            return new ArrayList<>();
        }
        try {
            List<Map<String, Object>> value = MAPPER.readValue(path.toFile(), new TypeReference<List<Map<String, Object>>>() {});
            return new ArrayList<>(value);
        } catch (IOException exc) {
            return new ArrayList<>();
        }
    }

    public static Map<String, Object> readMap(Path path) {
        if (path == null || !Files.exists(path)) {
            return Collections.emptyMap();
        }
        try {
            return MAPPER.readValue(path.toFile(), new TypeReference<Map<String, Object>>() {});
        } catch (IOException exc) {
            return Collections.emptyMap();
        }
    }

    public static void write(Path path, Object payload) throws IOException {
        MAPPER.writeValue(path.toFile(), payload);
    }

    public static String toJson(Object payload) throws JsonProcessingException {
        return MAPPER.writeValueAsString(payload);
    }

    public static <T> T readValue(String json, TypeReference<T> type) throws IOException {
        return MAPPER.readValue(json, type);
    }
}
