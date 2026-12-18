"""Shared build, simulation and plotting steps for the platform launchers."""

from contextlib import contextmanager
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import sys
from tempfile import TemporaryDirectory
import time


def run(*args):
    subprocess.run(args, check=True)


def plotting_environment():
    if sys.version_info[:2] != (3, 12):
        raise SystemExit("Python 3.12 is required.")
    env = Path(".venv")
    python = env / ("Scripts/python.exe" if os.name == "nt" else "bin/python")
    if not env.exists():
        print("Creating .venv with Python 3.12", flush=True)
        try:
            run(sys.executable, "-m", "venv", env)
        except subprocess.CalledProcessError:
            raise SystemExit(
                "Could not create .venv. Check write access and Python venv support "
                "(python3.12-venv on Debian/Ubuntu). Rename any incomplete .venv before retrying."
            ) from None

    # Check the interpreter before using pip, even if .venv already existed.
    if not python.is_file() or not (env / "pyvenv.cfg").is_file():
        raise SystemExit("Invalid .venv. Rename it and rerun the launcher.")
    run(
        python,
        "-c",
        "import sys; sys.exit(0 if sys.prefix != sys.base_prefix and "
        "sys.version_info[:2] == (3, 12) else 'Expected a Python 3.12 virtual environment')",
    )
    print("Checking plotting dependencies in .venv", flush=True)
    run(
        python,
        "-m",
        "pip",
        "--disable-pip-version-check",
        "--no-input",
        "install",
        "-q",
        "-r",
        "src/main/python/requirements.txt",
    )
    run(python, "-c", "import matplotlib.pyplot, pandas")
    return python


def wait_for(watcher, marker, timeout=600):
    deadline = time.monotonic() + timeout
    while not marker.is_file():
        if watcher.poll() is not None:
            raise SystemExit(f"Plot watcher exited early (code {watcher.returncode}).")
        if time.monotonic() >= deadline:
            raise SystemExit(f"Timed out waiting for the plot watcher ({marker.name}).")
        time.sleep(0.2)


@contextmanager
def plot_watcher(python, output):
    # Isolate acknowledgments from earlier runs and user-started watchers.
    with TemporaryDirectory(prefix="quantum-plots-") as directory:
        sync = Path(directory)
        cmd = [
            python,
            "-m",
            "src.main.python.plot",
            "--watch",
            "--output",
            output,
            "--sync-dir",
            sync,
        ]
        watcher = subprocess.Popen(cmd, stdin=subprocess.DEVNULL)
        try:
            wait_for(watcher, sync / "ready")
            yield watcher, sync
        finally:
            if watcher.poll() is None:
                watcher.terminate()
            try:
                watcher.wait(timeout=5)
            except subprocess.TimeoutExpired:
                watcher.kill()
                watcher.wait()


def workflow(maven, python, mode):
    # Plot.java starts a separate interpreter. Keep the venv path, not the
    # resolved symlink to the base Python installation.
    os.environ["PYTHON"] = str(python.absolute())
    demo = mode == "demo"
    output = Path("results/demo-reference/plot/dist" if demo else "../plot/dist")
    data = output.parent / "last-plot-data.json"
    demo_config = "src/main/resources/config/demo.json"

    with plot_watcher(python, output) as (watcher, sync):

        def execute(name, arguments=""):
            command = [maven, "exec:java", f"-Dexec.mainClass=quantum.{name}"]
            if arguments:
                command.append(f"-Dexec.args={arguments}")
            if watcher.poll() is not None:
                raise SystemExit("Plot watcher stopped before " + name)
            print("Running", *command, flush=True)
            run(*command)
            if demo and name == "Main":
                return  # The demo deliberately skips the initial Online tests.
            if not data.is_file():
                raise SystemExit(f"{name} did not publish {data}")
            digest = hashlib.sha256(data.read_bytes()).hexdigest()
            wait_for(watcher, sync / digest)

        run(maven, "compile")
        execute("Main", demo_config if demo else "")
        execute("AnalyticalPlot", f"--output {output.as_posix()}" if demo else "")
        execute(
            "Plot",
            (
                f"--input results/demo-reference --config {demo_config} "
                f"--output {output.as_posix()}"
                if demo
                else ""
            ),
        )

    print(f"Figures in {output.absolute()}")
    for file in sorted(output.iterdir()):
        if file.suffix.lower() in {".png", ".pdf"}:
            print(file.name)


def main():
    if len(sys.argv) != 2 or sys.argv[1] not in ("demo", "paper"):
        raise SystemExit("Use run.sh, run.bat or run.ps1 to select a mode.")
    mode = sys.argv[1]
    os.chdir(Path(__file__).resolve().parent)
    python = plotting_environment()
    maven = shutil.which("mvn.cmd" if os.name == "nt" else "mvn")
    if not maven:
        raise SystemExit("Maven missing from PATH.")
    workflow(maven, python, mode)


if __name__ == "__main__":
    try:
        main()
    except subprocess.CalledProcessError as error:
        sys.exit(error.returncode)
    except OSError as error:
        sys.exit(str(error))
    except KeyboardInterrupt:
        sys.exit(130)
