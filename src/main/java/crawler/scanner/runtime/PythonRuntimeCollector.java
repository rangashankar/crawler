package crawler.scanner.runtime;

import com.fasterxml.jackson.core.type.TypeReference;
import crawler.util.JsonUtils;
import crawler.util.TypeUtils;
import crawler.util.YamlLoader;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class PythonRuntimeCollector {
    private PythonRuntimeCollector() {
    }

    public static void main(String[] args) throws Exception {
        Args parsed = Args.parse(args);
        parsed.applyConfigDefaults();
        String killSwitchEnv = parsed.killSwitchEnv;
        String killSwitch = System.getenv(killSwitchEnv);
        if (killSwitch != null) {
            String val = killSwitch.trim().toLowerCase(Locale.ROOT);
            if (val.equals("1") || val.equals("true") || val.equals("yes")) {
                System.err.println("Runtime collection disabled via kill switch");
                System.exit(1);
            }
        }

        if (!parsed.command.isEmpty()) {
            if (parsed.samplingRate < 1.0) {
                String seed = String.join(" ", parsed.command);
                double bucket = shaBucket(seed);
                if (bucket > parsed.samplingRate) {
                    System.err.println("Sampling skipped this run");
                    return;
                }
            }
            int code = runWithCoverage(parsed.command, parsed.coverageFile, parsed.pythonCmd);
            if (code != 0) {
                System.exit(code);
            }
        }

        Map<String, Object> payload = loadCoverageData(parsed.coverageFile, parsed.pythonCmd);
        if (payload == null) {
            System.err.println("Failed to read coverage data: coverage module not installed or unreadable data");
            System.exit(2);
        }
        if (parsed.output.getParent() != null) {
            Files.createDirectories(parsed.output.getParent());
        }
        JsonUtils.write(parsed.output, payload);
    }

    private static int runWithCoverage(List<String> command, String coverageFile, String pythonCmd)
        throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(pythonCmd);
        cmd.add("-m");
        cmd.add("coverage");
        cmd.add("run");
        cmd.addAll(command);
        ProcessBuilder builder = new ProcessBuilder(cmd);
        builder.environment().put("COVERAGE_FILE", coverageFile);
        builder.inheritIO();
        Process process = builder.start();
        return process.waitFor();
    }

    private static Map<String, Object> loadCoverageData(String coverageFile, String pythonCmd)
        throws IOException, InterruptedException {
        String script = "import json, os\n"
            + "try:\n"
            + "    import coverage\n"
            + "except ImportError:\n"
            + "    raise SystemExit(1)\n"
            + "cov = coverage.Coverage(data_file=r'" + coverageFile.replace("'", "\\'") + "')\n"
            + "try:\n"
            + "    cov.load()\n"
            + "except Exception as exc:\n"
            + "    raise SystemExit(1)\n"
            + "data = cov.get_data()\n"
            + "results = []\n"
            + "for filename in data.measured_files():\n"
            + "    try:\n"
            + "        executed = data.lines(filename) or []\n"
            + "    except Exception:\n"
            + "        executed = []\n"
            + "    module = filename.replace(os.sep, '.')\n"
            + "    if module.endswith('.py'):\n"
            + "        module = module[:-3]\n"
            + "    results.append({'module': module, 'runtime_hits': len(executed), 'executed': len(executed) > 0, 'env': 'test'})\n"
            + "print(json.dumps({'files': results}))\n";
        ProcessBuilder builder = new ProcessBuilder(pythonCmd, "-c", script);
        Process process = builder.start();
        StreamCollector stdout = new StreamCollector(process.getInputStream());
        StreamCollector stderr = new StreamCollector(process.getErrorStream());
        stdout.start();
        stderr.start();
        int code = process.waitFor();
        stdout.join();
        stderr.join();
        if (code != 0) {
            return null;
        }
        String output = stdout.getResult().trim();
        if (output.isEmpty()) {
            return null;
        }
        return JsonUtils.readValue(output, new TypeReference<Map<String, Object>>() {});
    }

    private static double shaBucket(String seed) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-1");
        byte[] bytes = digest.digest(seed.getBytes(StandardCharsets.UTF_8));
        long value = 0;
        for (int i = 0; i < 4; i++) {
            value = (value << 8) | (bytes[i] & 0xff);
        }
        return value / (double) 0xFFFFFFFFL;
    }

    private static final class StreamCollector extends Thread {
        private final InputStream stream;
        private final StringBuilder builder = new StringBuilder();

        private StreamCollector(InputStream stream) {
            this.stream = stream;
        }

        @Override
        public void run() {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    builder.append(line);
                }
            } catch (IOException exc) {
                // Ignore read failures; caller checks output.
            }
        }

        private String getResult() {
            return builder.toString();
        }
    }

    private static final class Args {
        private String coverageFile = ".coverage";
        private Path output;
        private List<String> command = new ArrayList<>();
        private double samplingRate = 1.0;
        private String killSwitchEnv = "CRAWLER_RUNTIME_DISABLE";
        private String pythonCmd = "python";
        private String configPath = "";
        private boolean coverageFileProvided = false;
        private boolean commandProvided = false;
        private boolean samplingRateProvided = false;
        private boolean killSwitchEnvProvided = false;
        private boolean pythonCmdProvided = false;

        private static Args parse(String[] args) {
            Args parsed = new Args();
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                switch (arg) {
                    case "--config":
                        parsed.configPath = nextValue(args, ++i, arg);
                        break;
                    case "--coverage-file":
                        parsed.coverageFile = nextValue(args, ++i, arg);
                        parsed.coverageFileProvided = true;
                        break;
                    case "--out":
                        parsed.output = Path.of(nextValue(args, ++i, arg));
                        break;
                    case "--command":
                        parsed.command = new ArrayList<>();
                        for (int j = i + 1; j < args.length; j++) {
                            parsed.command.add(args[j]);
                        }
                        i = args.length;
                        parsed.commandProvided = true;
                        break;
                    case "--sampling-rate":
                        parsed.samplingRate = Double.parseDouble(nextValue(args, ++i, arg));
                        parsed.samplingRateProvided = true;
                        break;
                    case "--kill-switch-env":
                        parsed.killSwitchEnv = nextValue(args, ++i, arg);
                        parsed.killSwitchEnvProvided = true;
                        break;
                    case "--python-cmd":
                        parsed.pythonCmd = nextValue(args, ++i, arg);
                        parsed.pythonCmdProvided = true;
                        break;
                    default:
                        break;
                }
            }
            if (parsed.output == null) {
                throw new IllegalArgumentException("--out is required");
            }
            return parsed;
        }

        private static String nextValue(String[] args, int index, String arg) {
            if (index >= args.length) {
                throw new IllegalArgumentException(arg + " requires a value");
            }
            return args[index];
        }

        private void applyConfigDefaults() throws IOException {
            if (configPath == null || configPath.isEmpty()) {
                return;
            }
            Map<String, Object> config = YamlLoader.load(Path.of(configPath));
            Map<String, Object> runtime = asMap(config.get("runtime"));
            Map<String, Object> python = asMap(runtime.get("python"));
            if (!samplingRateProvided) {
                samplingRate = TypeUtils.getDouble(runtime, "sampling_rate", samplingRate);
            }
            if (!killSwitchEnvProvided) {
                killSwitchEnv = TypeUtils.getString(runtime, "kill_switch_env", killSwitchEnv);
            }
            if (!pythonCmdProvided) {
                pythonCmd = TypeUtils.getString(python, "python_cmd", pythonCmd);
            }
            if (!coverageFileProvided) {
                coverageFile = TypeUtils.getString(python, "coverage_file", coverageFile);
            }
            if (!commandProvided) {
                List<String> configCommand = TypeUtils.toStringList(python.get("command"));
                if (!configCommand.isEmpty()) {
                    command = configCommand;
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        if (value instanceof Map) {
            return (Map<String, Object>) value;
        }
        return new HashMap<>();
    }
}
