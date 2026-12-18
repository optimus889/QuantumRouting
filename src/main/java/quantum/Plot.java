package quantum;

import java.nio.file.*;
import java.util.*;

/** Command-line bridge to the Python plotting implementation. */
public final class Plot {
  private Plot() {}

  public static void main(String[] args) throws Exception {
    String python = System.getenv("PYTHON");
    if (python == null || python.isBlank())
      python = Files.isExecutable(Path.of(".venv/bin/python")) ? ".venv/bin/python" : "python3.12";
    var command = new ArrayList<>(List.of(python, "-m", "src.main.python.plot", "--data-only"));
    command.addAll(List.of(args));
    int code = new ProcessBuilder(command).inheritIO().start().waitFor();
    if (code != 0) throw new IllegalStateException("Python plotter exited with status " + code);
  }
}
