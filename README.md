**English** | [简体中文](README.zh-CN.md)

# QuantumRouting

A Java 21 simulator and Python 3.12 analysis pipeline based on Shouqian Shi and Chen Qian’s [SIGCOMM 2020 paper](https://users.soe.ucsc.edu/~qian/papers/QuantumRouting.pdf) and [original simulator](https://github.com/sshi27/QuantumRouting). The model includes finite qubit budgets, parallel channels, probabilistic entanglement generation, swaps and recovery.

## One-command launch

**A fresh full run uses 260,000 slots.** From the repository root, start with `--plan` to check the size or `demo` for a short end-to-end test. On Windows, double-clicking [run.bat](run.bat) starts the full run.

| Platform | Preview only | Short demo | Full experiment and plots |
| --- | --- | --- | --- |
| macOS / Linux | `./run.sh --plan` | `./run.sh demo` | `./run.sh` |
| Windows Command Prompt | `run.bat --plan` | `run.bat demo` | `run.bat` |
| Windows PowerShell | `.\run.ps1 --plan` | `.\run.ps1 demo` | `.\run.ps1` |

Omitting the argument selects `paper`. Use `sh run.sh` if the executable bit was lost. If PowerShell blocks scripts, use `.\run.bat demo` or `.\run.bat` in the same terminal.

### Prerequisites and automatic setup

- Install **JDK 21**, **Apache Maven** (3.9 or later recommended) and **Python 3.12** with `venv` and pip. The launchers check these tools and print setup errors. Only the plotting dependencies are installed automatically.
- The scripts look for JDK 21 in `JAVA_HOME`, on `PATH` and in common installation directories. macOS also checks `java_home`. Make `mvn` available on `PATH`. The preview runs `mvn compile` and passes `--plan` to `quantum.Main` via Maven. It skips Python setup, the watcher, simulation and plotting.
- For `demo` and `paper`, the launchers reuse a compatible `.venv`. On first use they select Python 3.12 (including `py -3.12` on Windows), create `.venv` and install [plotting requirements](src/main/python/requirements.txt) there. Set `PYTHON` to the interpreter path before first use to override detection. Rename an incompatible or incomplete `.venv` before retrying. On Debian/Ubuntu, install `python3.12-venv` if venv support is missing.
- First use may need internet access for Maven and pip. Keep [run.py](run.py) beside the launchers. It checks the plotting dependencies and starts the watcher before compilation. Allow time and disk space for the detailed [full experiment](src/main/resources/config/paper.json) logs.

- Initial Online test on 50 nodes with p of 0.8 and 0.5 and 2–10 request pairs gives 2 × 9 × 1,000 = 18,000 slots.
- One formal round varies node count, degree, p, q, k or request count individually. Six algorithms run on 27 settings and eight more run on the 10 request counts. This gives (27 × 6 + 10 × 8) × 1,000 = 242,000 slots.

The `demo` argument selects the [30-node demo](src/main/resources/config/demo.json) with 4 algorithms × 4 request counts × 20 slots = 320 slots and no initial test. Its output goes to `results/demo-reference`.

### What the launcher runs

The shell, batch and PowerShell launchers share one workflow. In full mode, the script starts a background Python watcher for `../plot/last-plot-data.json`, waits for it to be ready and runs these commands in order. You only need one terminal.

```text
mvn compile
mvn exec:java -Dexec.mainClass=quantum.Main
mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
mvn exec:java -Dexec.mainClass=quantum.Plot
```

The watcher renders initial figures while Main runs. Each stage reuses the same JSON file, so the launcher waits for the matching PNG and PDF files to finish before advancing. After the last render it closes its own watcher and lists the figures in `../plot/dist/`. A failure or Ctrl+C also closes that watcher. Avoid running a second watcher against the same directory. The launcher waits up to 10 minutes for watcher startup and for each batch acknowledgment. This timeout does not limit simulation time.

The demo uses the same Maven entry points with its own configuration and output paths. It skips the initial tests and writes 7 theoretical and 4 demo figures to `results/demo-reference/plot/dist/`.

## Live network and TXT journals

During the two initial Online tests the desktop window displays the actual 50-node network. Drag to pan, scroll to zoom and press `r` to reset. Magenta circles mark sources, blue circles mark destinations. Each node shows remaining and total qubits. Green links have an established entanglement. Red links have none. Labels show successful, assigned and total channels. Closing the window lets the simulation continue. Formal tasks and the short demo run without a window. A brief window at startup checks display support. If the display is unavailable, answer `Y` to continue or `N` to stop. Pass `--headless` to Java for unattended runs. Docker passes it by default.

The default log directory is `dist/`. Both initial tests use `test-Online.txt`, so the second replaces the first. Both sets of initial curves are included in the plotting file. Each formal task writes one TXT journal with requests, paths, a separator and topology statistics. As in the original, a separator after the first two lines marks a completed task. Use a fresh directory when changing settings. Existing `results/paper/dist` logs can be plotted separately. CSV files are neither written nor required.

The original shared random stream and default worker count are retained. Thread scheduling can change individual results. To reduce CPU usage for one run, use `JAVA_TOOL_OPTIONS=-XX:ActiveProcessorCount=4 ./run.sh`. This leaves the number of slots unchanged.

## Launch options and diagnostics

- After `mvn compile`, use `mvn exec:java "-Dexec.mainClass=quantum.Main" "-Dexec.args=50 100 --plan"` to preview a list of node counts. The first is the baseline. Omit `--plan` to run. The default remains `100 50 200 400 800`.
- The terminal prints one `Established` line per slot. For example, `12⟷35 × 2` means two entangled pairs between nodes 12 and 35. Completed tasks print `skip` on resume.
- `dist/route_storage.txt` holds cached route and cycle queries. Normal runs load the cache. Exhaustive queries through `Topo.getAllRoutes` and `Topo.getAllElementCycles` are separate and can be expensive on large networks.
- Use Python's `src.main.python.records.parse_log(path)` for detailed request, main path, online/offline and recovery records. Plots use the configured rounds and ignore unrelated files.

## Optional manual workflow

For manual control, first run `./run.sh demo` on macOS or Linux to set up Python, then start the Python 3.12 watcher in one terminal from the repository root.

```bash
.venv/bin/python -m src.main.python.plot --watch
```

In another terminal with JDK 21, run each command separately. Wait for rendering to finish before advancing. Each stage replaces `../plot/last-plot-data.json`. The watcher writes PNG and PDF files to `../plot/dist/`. Stop the watcher with Ctrl+C.

```bash
MAVEN_SKIP_RC=true mvn compile
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.Main
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.AnalyticalPlot
MAVEN_SKIP_RC=true mvn exec:java -Dexec.mainClass=quantum.Plot
ls ../plot/dist
```

To replot previous TXT journals without a watcher or a simulation, run the following from the project root. Omit `--input results/paper` for the default `dist/` directory.

```bash
.venv/bin/python -m src.main.python.plot --input results/paper
```

### Manual steps in Windows PowerShell

After `.\run.bat demo`, run the watcher in one terminal. In a second terminal with JDK 21 selected, set `PYTHON` for the Maven plotting entry points. Wait for the watcher to finish each batch before running the next command. The Main command starts the full simulation.

```powershell
.\.venv\Scripts\python.exe -m src.main.python.plot --watch
```

```powershell
$env:PYTHON = (Resolve-Path .\.venv\Scripts\python.exe).Path
mvn compile
mvn exec:java "-Dexec.mainClass=quantum.Main"
mvn exec:java "-Dexec.mainClass=quantum.AnalyticalPlot"
mvn exec:java "-Dexec.mainClass=quantum.Plot"
Get-ChildItem ..\plot\dist
```

## Docker

Build from local sources. The simulator runs the complete experiment without a display. Run the three plotting steps in order.

```bash
mkdir -p dist ../plot
docker build -t qr-sim .
docker build --target plot -t qr-plot .
docker run --rm qr-sim --plan
docker run --rm -v "$PWD/dist:/app/dist" -v "$PWD/../plot:/plot" qr-sim
docker run --rm -v "$PWD/../plot:/plot" qr-plot --render
docker run --rm -v "$PWD/../plot:/plot" qr-plot --theory-only
docker run --rm -v "$PWD/dist:/app/dist:ro" -v "$PWD/../plot:/plot" qr-plot
```
