package crawler.util;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class TypeUtils {
    private TypeUtils() {
    }

    public static String getString(Map<String, Object> map, String key, String fallback) {
        if (map == null) {
            return fallback;
        }
        Object value = map.get(key);
        if (value == null) {
            return fallback;
        }
        return String.valueOf(value);
    }

    public static int getInt(Map<String, Object> map, String key, int fallback) {
        if (map == null) {
            return fallback;
        }
        Object value = map.get(key);
        return toInt(value, fallback);
    }

    public static double getDouble(Map<String, Object> map, String key, double fallback) {
        if (map == null) {
            return fallback;
        }
        Object value = map.get(key);
        return toDouble(value, fallback);
    }

    public static boolean getBoolean(Map<String, Object> map, String key, boolean fallback) {
        if (map == null) {
            return fallback;
        }
        Object value = map.get(key);
        if (value == null) {
            return fallback;
        }
        if (value instanceof Boolean) {
            return (Boolean) value;
        }
        String text = String.valueOf(value).trim().toLowerCase();
        if (text.isEmpty()) {
            return fallback;
        }
        return text.equals("true") || text.equals("1") || text.equals("yes");
    }

    public static List<String> toStringList(Object value) {
        if (value == null) {
            return new ArrayList<>();
        }
        List<String> result = new ArrayList<>();
        if (value instanceof List) {
            for (Object item : (List<?>) value) {
                if (item != null) {
                    result.add(String.valueOf(item));
                }
            }
            return result;
        }
        result.add(String.valueOf(value));
        return result;
    }

    public static int toInt(Object value, int fallback) {
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number) {
            return ((Number) value).intValue();
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException exc) {
            return fallback;
        }
    }

    public static double toDouble(Object value, double fallback) {
        if (value == null) {
            return fallback;
        }
        if (value instanceof Number) {
            return ((Number) value).doubleValue();
        }
        try {
            return Double.parseDouble(String.valueOf(value).trim());
        } catch (NumberFormatException exc) {
            return fallback;
        }
    }
}
