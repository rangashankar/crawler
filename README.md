# Test Intelligence Crawler

“A unified static + runtime test intelligence system that surfaces real, high-risk untested code paths with explainable, actionable insights.”

## 5-minute onboarding

1) From the repo root, run static analysis (no runtime, no coverage needed):

```bash
./run.sh --repo-root . --mode static --output ./crawler/output
```

2) Open the report:

```bash
open crawler/output/report.html
```

3) Optional: add coverage inputs and re-run:

```bash
./run.sh --repo-root . --mode static --jacoco-xml path/to/jacoco.xml --python-coverage-xml path/to/coverage.xml --output ./crawler/output
```

Or let the crawler try to generate JaCoCo XML automatically (Gradle/Maven):

```bash
./run.sh --repo-root . --mode static --auto-coverage --output ./crawler/output
```

## Static-only quick start

Static mode works out-of-the-box and is deterministic.

```bash
./run.sh --repo-root . --mode static --output ./crawler/output
```

## Runtime enablement (opt-in, safe)

## Prerequisites

- Python runtime collection requires `coverage` installed in the Python environment used by `runtime.python.python_cmd`.
- Java auto-coverage requires a valid coverage command configured in `runtime.java.coverage_command` (or the repo's default build includes a JaCoCo XML task).

Example `config/crawler.yaml` runtime section:

```yaml
runtime:
  sampling_rate: 0.1
  java:
    coverage_command:
      - "./gradlew"
      - "test"
      - "jacocoTestReport"
  python:
    command:
      - "-m"
      - "pytest"
    python_cmd: "python3"
    coverage_file: ".coverage"
```

### Java

1) Build the agent jar:

```bash
javac crawler/scanner/runtime/java_agent/usage_agent.java
jar cfm usage-agent.jar crawler/scanner/runtime/java_agent/MANIFEST.MF -C crawler/scanner/runtime/java_agent usage_agent.class
```

2) Run tests with the agent attached:

```bash
mvn test -DargLine="-javaagent:/path/to/usage-agent.jar=out=./crawler/output/java-runtime.json,sample=0.1"
```

Note: the bundled agent records executed classes. Method-level tracing can be added by extending the transformer with bytecode instrumentation (e.g., ASM) if needed.

3) Re-run the crawler with runtime signal input:

```bash
./run.sh --repo-root . --mode static,runtime --runtime-java ./crawler/output/java-runtime.json --output ./crawler/output
```

### Python

1) Run tests under coverage (runtime collection reads the coverage database):

```bash
MAIN_CLASS=crawler.scanner.runtime.PythonRuntimeCollector ./run.sh --command -m pytest --out ./crawler/output/python-runtime.json
```

You can also supply defaults in `config/crawler.yaml` and just pass `--config`:

```bash
MAIN_CLASS=crawler.scanner.runtime.PythonRuntimeCollector ./run.sh --config config/crawler.yaml --out ./crawler/output/python-runtime.json
```

2) Re-run the crawler with runtime signal input:

```bash
./run.sh --repo-root . --mode static,runtime --runtime-python ./crawler/output/python-runtime.json --output ./crawler/output
```

## Runner wrapper

`./run.sh` is a thin wrapper around Gradle. It forwards all arguments to the Java main class, and supports overriding the entry point with `MAIN_CLASS`:

```bash
# Default runner
./run.sh --repo-root . --mode static --output ./crawler/output

# Override the main class
MAIN_CLASS=crawler.scanner.runtime.PythonRuntimeCollector ./run.sh --command -m pytest --out ./crawler/output/python-runtime.json
```

## CI integration example

```bash
./run.sh --repo-root . --mode static --jacoco-xml target/site/jacoco/jacoco.xml --python-coverage-xml coverage.xml --output ./crawler/output
```

Store `crawler/output/report.html` and `crawler/output/signals.json` as artifacts.

## Safety guarantees

- Read-only analysis and no source code changes required.
- Runtime collection is opt-in, sampled, and kill-switch enabled.
- No payload or argument logging; only module identifiers and counts.
- Static mode runs without network access or external dependencies.

## Configuration

Edit `crawler/config/crawler.yaml` to tune defaults, ownership mapping, and runtime safety.

### Advanced options

- `report.baseline_path`: path to a previous `signals.json` to flag new/changed risks.
- `scanner.include_globs` / `scanner.exclude_globs`: glob filters for source files (relative to each service root).
- `scanner.python.use_ast`: use Python AST parsing for imports (requires Python installed).
- `scanner.python.python_cmd`: Python executable to run for AST parsing (default `python`).
- `scanner.java.use_parser`: enable JavaParser for richer static signals.
- `runtime.java.coverage_command`: command array to run when `--auto-coverage` is set (overrides auto-detection).
- `runtime.python.command`: command array passed to coverage (e.g. `["-m", "pytest"]`).
- `runtime.python.python_cmd`: python executable used for runtime collection (default `python`).
- `runtime.python.coverage_file`: coverage database file for runtime collection (default `.coverage`).
- `services`: override service discovery with explicit entries:

```yaml
services:
  - service: my-service
    language: java
    source_root: /path/to/src/main/java
    test_root: /path/to/src/test/java
```

You can also pass a baseline on the CLI:

```bash
./run.sh --repo-root . --mode static --baseline ./crawler/output/signals.json --output ./crawler/output
```

## Output

- `crawler/output/report.html`: single static HTML report
- `crawler/output/signals.json`: merged signal records
- `crawler/output/history.json`: coverage/runtime trend snapshots
- `crawler/output/summary.json`: summary counts (risk totals, baseline deltas)
