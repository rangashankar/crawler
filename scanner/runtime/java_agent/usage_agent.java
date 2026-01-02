import java.io.FileWriter;
import java.io.IOException;
import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class usage_agent {
    private static final Map<String, Integer> CLASS_HITS = new ConcurrentHashMap<>();
    private static volatile boolean disabled = false;
    private static double samplingRate = 1.0;
    private static String outputPath = "crawler-runtime-java.json";

    public static void premain(String agentArgs, Instrumentation inst) {
        parseArgs(agentArgs);
        String killSwitch = System.getenv("CRAWLER_RUNTIME_DISABLE");
        if (killSwitch != null && ("1".equals(killSwitch) || "true".equalsIgnoreCase(killSwitch))) {
            disabled = true;
        }
        if (disabled) {
            return;
        }
        inst.addTransformer(new ClassFileTransformer() {
            @Override
            public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                                    ProtectionDomain protectionDomain, byte[] classfileBuffer) {
                if (className == null) {
                    return null;
                }
                if (!sampleClass(className)) {
                    return null;
                }
                String name = className.replace('/', '.');
                CLASS_HITS.merge(name, 1, Integer::sum);
                return null;
            }
        }, false);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                writeOutput(outputPath);
            } catch (IOException e) {
                // Best-effort; do not fail the JVM on output errors.
            }
        }));
    }

    private static boolean sampleClass(String className) {
        if (samplingRate >= 1.0) {
            return true;
        }
        int bucket = Math.abs(className.hashCode() % 10000);
        int threshold = (int) Math.round(samplingRate * 10000);
        return bucket < threshold;
    }

    private static void parseArgs(String agentArgs) {
        if (agentArgs == null || agentArgs.trim().isEmpty()) {
            return;
        }
        String[] parts = agentArgs.split(",");
        for (String part : parts) {
            String[] kv = part.split("=", 2);
            if (kv.length != 2) {
                continue;
            }
            String key = kv[0].trim();
            String value = kv[1].trim();
            if ("out".equals(key)) {
                outputPath = value;
            } else if ("sample".equals(key)) {
                try {
                    samplingRate = Double.parseDouble(value);
                } catch (NumberFormatException ignored) {
                }
            } else if ("disable".equals(key)) {
                disabled = "true".equalsIgnoreCase(value);
            }
        }
    }

    private static void writeOutput(String path) throws IOException {
        Map<String, Integer> snapshot = new HashMap<>(CLASS_HITS);
        try (FileWriter writer = new FileWriter(path)) {
            writer.write("{\"classes\":[");
            boolean first = true;
            for (Map.Entry<String, Integer> entry : snapshot.entrySet()) {
                if (!first) {
                    writer.write(",");
                }
                first = false;
                writer.write("{\"module\":\"");
                writer.write(escape(entry.getKey()));
                writer.write("\",\"runtime_hits\":");
                writer.write(Integer.toString(entry.getValue()));
                writer.write(",\"executed\":true}");
            }
            writer.write("]}");
        }
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
