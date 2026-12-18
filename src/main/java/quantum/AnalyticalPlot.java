package quantum;

import java.util.*;

public final class AnalyticalPlot {
  private AnalyticalPlot() {}

  public static void main(String[] args) throws Exception {
    var options = new ArrayList<>(List.of("--theory-only"));
    options.addAll(List.of(args));
    Plot.main(options.toArray(String[]::new));
  }
}
