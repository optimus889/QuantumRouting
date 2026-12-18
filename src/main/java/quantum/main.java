package quantum;

import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.*;
import quantum.algorithm.AlgorithmBase;
import quantum.algorithm.AlgorithmBase.Pair;
import quantum.configs.Setting;
import quantum.topo.Topo;

final class Simulation {
  public static void main(String[] args) throws Exception {
    var options = List.of(args);
    if (options.contains("--help")) {
      System.out.println(
          "quantum.Main [config.json [output-directory] | node-count ...] [--headless] [--plan]");
      return;
    }
    var positional =
        options.stream()
            .filter(a -> !a.equals("--gui") && !a.equals("--headless") && !a.equals("--plan"))
            .toList();
    boolean numeric =
        !positional.isEmpty() && positional.stream().allMatch(s -> s.matches("[0-9]+"));
    if (!numeric && positional.size() > 2)
      throw new IllegalArgumentException("Use --help for usage");
    Path file =
        Path.of(
            numeric || positional.isEmpty() ? configs.DEFAULT.toString() : positional.getFirst());
    configs config = configs.load(file);
    if (numeric) config = config.withNodes(positional.stream().map(Integer::valueOf).toList());
    System.out.printf(
        "Plan: %,d initial slots + %,d formal slots = %,d total (%d workers)%n",
        config.simpleSlots(),
        config.formalSlots(),
        config.simpleSlots() + config.formalSlots(),
        config.parallelism());
    if (options.contains("--plan")) return;
    Path root =
        !numeric && positional.size() == 2
            ? Path.of(positional.getLast())
            : file.getFileName().toString().equals("demo.json")
                ? Path.of("results/demo-reference")
                : Path.of(".");
    boolean gui = config.simpleTest() && !options.contains("--headless");
    if (gui && java.awt.GraphicsEnvironment.isHeadless()) {
      confirmHeadless(System.in, System.out);
      gui = false;
    }
    if (config.simpleTest() && !gui) System.out.println("Running without network display.");
    run(config, root, gui, System.out);
  }

  static void confirmHeadless(InputStream input, PrintStream terminal) throws IOException {
    terminal.print(
        "WARNING: GUI not available. Ignore this? \n"
            + "(The final results are the same. Only difference: \n"
            + " you CANNOT see the network visualizer) [Y/N]");
    terminal.flush();
    String response = new BufferedReader(new InputStreamReader(input)).readLine();
    if (response == null || !response.strip().toLowerCase(Locale.ROOT).startsWith("y"))
      throw new IOException("No GUI available. Use --headless to run without the visualizer.");
  }

  static void run(configs config, Path root, boolean gui, PrintStream terminal) throws Exception {
    Path logs = root.resolve("dist");
    Files.createDirectories(logs);
    var storage = new Topo.RouteStorage(logs.resolve("route_storage.txt"));
    var rng = new Random(config.seed());
    int linkId = 0;
    if (config.simpleTest()) linkId = simpleTest(rng, logs, configs.SIMPLE_REPEAT, gui, terminal);
    var graphs = new LinkedHashMap<List<Integer>, Topo.Geometry>();
    for (int n : config.nodes())
      for (int d : config.degree()) {
        var graph = Topo.Geometry.generate(n, d, rng);
        graphs.put(List.of(n, d), graph);
        linkId += graph.channelCount();
      }
    record Calibration(int nodes, int degree, double p) {}
    var alphas = new HashMap<Calibration, Double>();
    int tasks = 0;
    for (int round = 1; round <= config.rounds(); round++) {
      var futures = new ArrayList<Future<?>>();
      try (var pool = Executors.newFixedThreadPool(config.parallelism())) {
        for (var s : config.settings()) {
          if (s.round() != round) continue;
          var graph = graphs.get(List.of(s.nodes(), s.degree()));
          double alpha =
              alphas.computeIfAbsent(
                  new Calibration(s.nodes(), s.degree(), s.p()),
                  ignored -> graph.attenuation(s.p()));
          var tests = new ArrayList<List<Pair>>(config.trials());
          for (int i = 0; i < config.trials(); i++) tests.add(requests(rng, s.nodes(), s.pairs()));
          var solvers = new LinkedHashMap<String, AlgorithmBase>();
          for (String name : config.names(s)) {
            var net = new Topo(graph, alpha, s.q(), false, rng, linkId);
            linkId += net.links.size();
            var solver = AlgorithmBase.create(net, name, s.k());
            solver.net.useRoutes(storage);
            if (solver.net != net) linkId += solver.net.links.size();
            solvers.put(name, solver);
          }
          for (var entry : solvers.entrySet()) {
            String name = entry.getKey(), stem = s.id() + "-" + name;
            Path log = logs.resolve(stem + ".txt");
            if (complete(log)) {
              terminal.println("skip " + stem);
              continue;
            }
            var solver = entry.getValue();
            solver.reportTo(terminal, stem, name);
            futures.add(
                pool.submit(
                    () -> {
                      terminal.println(solver.net.statistics());
                      simulate(s, solver, tests, log);
                      return null;
                    }));
          }
        }
        for (var future : futures) future.get();
      }
      tasks += futures.size();
    }
    terminal.printf("Completed %d new formal tasks in %s%n", tasks, logs);
  }

  static boolean complete(Path log) throws IOException {
    if (!Files.isRegularFile(log)) return false;
    try (var lines = Files.lines(log)) {
      return lines.skip(2).anyMatch(line -> line.startsWith("--"));
    }
  }

  static int simpleTest(Random rng, Path logs, int repeat, boolean gui, PrintStream terminal)
      throws IOException {
    Files.writeString(logs.resolve("test-gui.txt"), "");
    var probe = Topo.generate(50, .9, 5, .1, 6, rng);
    int linkId = probe.links.size();
    if (gui) {
      try (var window = Visualizer.open(probe)) {
        window.accept(List.of());
      } catch (java.awt.AWTError | IllegalStateException failure) {
        terminal.println(failure.getMessage());
        confirmHeadless(System.in, terminal);
        gui = false;
      }
    }
    var graph = Topo.Geometry.generate(50, 6, rng);
    linkId += graph.channelCount();
    var alphas = new ArrayList<Double>();
    for (double p : configs.SIMPLE_P) {
      double alpha = .1, step = .1;
      boolean lastAdd = true;
      while (true) {
        // simpleTest reconstructs a grouped copy for every calibration probe.
        var copy = new Topo(graph, alpha, .9, false, rng, linkId);
        linkId += copy.links.size();
        double sum = 0;
        for (var edge : copy.edges) for (var link : edge.links) sum += edge.p;
        double average = sum / copy.links.size();
        if (Math.abs(average - p) / p < .001) break;
        boolean add = average > p;
        if (add != lastAdd) step /= 2;
        alpha += add ? step : -step;
        lastAdd = add;
      }
      alphas.add(alpha);
    }
    var candidates =
        utils.CollectionUtils.combinations(IntStream.range(0, 50).boxed().toList()).stream()
            .map(pair -> new Pair(pair.getFirst(), pair.getLast()))
            .toList();
    var batches = new ArrayList<List<List<Pair>>>();
    for (int size = 1; size <= configs.MAX_PAIRS; size++) {
      var batch = new ArrayList<List<Pair>>();
      for (int trial = 0; trial < repeat; trial++) {
        var shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, rng);
        batch.add(List.copyOf(shuffled.subList(0, size)));
      }
      batches.add(batch);
    }
    var children = new ArrayList<Map<String, Object>>();
    var plot = new LinkedHashMap<String, Object>();
    plot.put("type", "line");
    plot.put("figWidth", 600);
    plot.put("figHeight", 350);
    plot.put("usetex", true);
    plot.put("legendLoc", "best");
    plot.put("legendColumn", 1);
    plot.put("markerSize", 8);
    plot.put("lineWidth", 1);
    plot.put("xLog", false);
    plot.put("yLog", false);
    plot.put("xGrid", true);
    plot.put("yGrid", true);
    plot.put("xFontSize", 16);
    plot.put("xTickRotate", false);
    plot.put("yFontSize", 16);
    plot.put("legendFontSize", 14);
    plot.put("output", true);
    plot.put("children", children);
    var directory = logs.toAbsolutePath().normalize().getParent().resolve("../plot").normalize();
    Files.createDirectories(directory);
    for (int mode = 0; mode < alphas.size(); mode++) {
      double p = configs.SIMPLE_P.get(mode);
      linkId += graph.channelCount();
      var net = new Topo(graph, alphas.get(mode), .9, false, rng, linkId);
      linkId += net.links.size();
      var solver = AlgorithmBase.create(net, "Online", 5);
      terminal.println(net.statistics());
      solver.reportTo(terminal, "Simple", "Online");
      var success = new ArrayList<Double>();
      var entanglements = new ArrayList<Double>();
      try (var log = Files.newBufferedWriter(logs.resolve("test-Online.txt"));
          var view = gui ? Visualizer.open(net) : null) {
        // drop(1) skips the one-pair batch only after all batches have been shuffled.
        for (int index = 1; index < batches.size(); index++) {
          long pairs = 0, throughput = 0;
          for (var requests : batches.get(index)) {
            var result = solver.work(requests, view);
            pairs += result.pairs();
            throughput += result.entanglements();
            log.write(solver.trace());
          }
          success.add(pairs / (double) repeat);
          entanglements.add(throughput / (double) repeat);
        }
        footer(log, net, 5);
      }
      children.add(initialCurve("num-ebit-pairs", p, "\\# success pairs", success));
      children.add(initialCurve("num-succ-pairs", p, "\\# entanglements", entanglements));
      var tmp = Files.createTempFile(directory, "initial-", ".tmp");
      configs.JSON.writeValue(tmp.toFile(), plot);
      Files.move(
          tmp,
          directory.resolve("last-plot-data.json"),
          StandardCopyOption.ATOMIC_MOVE,
          StandardCopyOption.REPLACE_EXISTING);
    }
    return linkId;
  }

  static void footer(BufferedWriter log, Topo net, int k) throws IOException {
    log.write("-----------\n" + net.config(k) + "\n" + net.statistics() + "\n");
  }

  static List<Pair> requests(Random random, int n, int count) {
    var nodes = utils.CollectionUtils.shuffledIndices(n, random);
    var pairs = new ArrayList<Pair>();
    for (int i = 0; i < count; i++) pairs.add(new Pair(nodes.get(2 * i), nodes.get(2 * i + 1)));
    return pairs;
  }

  static Map<String, Object> initialCurve(
      String name, double p, String label, List<Double> values) {
    return Map.of(
        "name",
        name + "-50-" + p + "-0.9",
        "solutionList",
        List.of("Online"),
        "xTitle",
        "\\# src-dst pairs in one time slot",
        "yTitle",
        label,
        "x",
        IntStream.rangeClosed(1, values.size()).boxed().toList(),
        "y",
        List.of(values));
  }

  static void simulate(Setting s, AlgorithmBase solver, List<List<Pair>> tests, Path logfile)
      throws IOException {
    try (var log = Files.newBufferedWriter(logfile)) {
      for (var requests : tests) {
        solver.work(requests);
        log.write(solver.trace());
      }
      footer(log, solver.net, s.k());
    }
  }
}
