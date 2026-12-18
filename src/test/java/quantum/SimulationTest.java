package quantum;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import quantum.algorithm.AlgorithmBase;
import quantum.algorithm.AlgorithmBase.Pair;
import quantum.algorithm.OnlineAlgorithm;
import quantum.topo.Node;
import quantum.topo.Topo;

class SimulationTest {
  static Topo.Geometry chain() {
    return new Topo.Geometry(
        List.of(new Node(0, 0, 4), new Node(1, 0, 4), new Node(2, 0, 4)),
        List.of(new Topo.Geometry.Span(0, 1, 2), new Topo.Geometry.Span(1, 2, 2)));
  }

  @Test
  void physicalLimits() {
    for (String name : configs.KNOWN) {
      for (int q : new int[] {0, 1}) {
        boolean single = name.startsWith("SL");
        Topo net = new Topo(chain(), 0, q, single, new Random(10));
        AlgorithmBase solver = AlgorithmBase.create(net, name, 3);
        for (int i = 0; i < 2; i++) {
          var result = solver.work(List.of(new Pair(0, 2)));
          assertEquals(q * (single ? 1 : 2), result.entanglements(), name);
          assertEquals(q, result.pairs(), name);
          assertTrue(Arrays.stream(net.memory).allMatch(m -> m >= 0));
        }
      }
    }
  }

  @Test
  void pathScore() {
    Topo net = new Topo(chain(), Math.log(2), .9, false, new Random(3));
    var best = new OnlineAlgorithm(net, 3, true).widest(new Pair(0, 2), true);
    assertEquals(-.9 * (.75 * .75 + .25 * .25), best.cost(), 1e-12);
    net.reserve(best.nodes(), 2);
    assertThrows(IllegalArgumentException.class, () -> net.reserve(best.nodes(), 1));
    assertEquals(0, net.memory[1]);
  }

  @Test
  void paperPlan() throws Exception {
    var plan = configs.load(configs.DEFAULT);
    assertEquals(18000, plan.simpleSlots());
    assertEquals(242000, plan.formalSlots());
    assertEquals(260000, plan.simpleSlots() + plan.formalSlots());
    assertEquals(1000, plan.trials());
    assertEquals(27, plan.settings().size());
    var first = plan.settings().getFirst();
    assertEquals("100#1-0.9-3-0.6-6-1", first.id());
    assertEquals(14, plan.names(first).size());
    assertEquals(242, plan.settings().stream().mapToInt(s -> plan.names(s).size()).sum());
  }

  @Test
  void sampleAndResume(@TempDir Path root) throws Exception {
    var config =
        new configs(
            12,
            false,
            3,
            2,
            1,
            List.of(12),
            List.of(5),
            List.of(.6),
            List.of(.9),
            List.of(3),
            List.of(2),
            List.of("Online", "SL", "Greedy_H", "CR"),
            List.of());
    var output = new java.io.ByteArrayOutputStream();
    var terminal = new java.io.PrintStream(output);
    Simulation.run(config, root, false, terminal);
    assertEquals(
        12, output.toString().lines().filter(line -> line.contains("] Established: ")).count());
    String prefix = config.settings().getFirst().id() + "-";
    var first = Files.readString(root.resolve("dist/" + prefix + "Online.txt"));
    for (String name : config.algorithms()) {
      var txt = root.resolve("dist/" + prefix + name + ".txt");
      assertTrue(Simulation.complete(txt));
      try (var lines = Files.lines(txt)) {
        assertEquals(3, lines.filter(l -> l.contains("⟷")).count());
      }
    }
    output.reset();
    Simulation.run(config, root, false, terminal);
    assertEquals(4, output.toString().lines().filter(line -> line.startsWith("skip ")).count());
    assertFalse(output.toString().contains("] Established: "));
    assertEquals(first, Files.readString(root.resolve("dist/" + prefix + "Online.txt")));
  }

  @Test
  void simpleTestSampling(@TempDir Path root) throws Exception {
    var logs = Files.createDirectories(root.resolve("simulation/dist"));
    var output = new java.io.ByteArrayOutputStream();
    Simulation.simpleTest(new Random(19900111L), logs, 1, false, new java.io.PrintStream(output));
    assertEquals(
        18,
        output
            .toString()
            .lines()
            .filter(
                line -> line.startsWith("[Simple] Established: [") && line.endsWith("] - Online"))
            .count());
    var rows =
        configs.JSON.readTree(root.resolve("plot/last-plot-data.json").toFile()).get("children");
    assertEquals(4, rows.size());
    assertEquals("num-ebit-pairs-50-0.8-0.9", rows.get(0).get("name").asText());
    assertEquals("num-succ-pairs-50-0.5-0.9", rows.get(3).get("name").asText());
    assertEquals(9, rows.get(3).get("y").get(0).size());
    assertTrue(Simulation.complete(logs.resolve("test-Online.txt")));
    try (var files = Files.walk(root)) {
      assertFalse(files.anyMatch(f -> f.toString().endsWith(".csv")));
    }
  }

  @Test
  void distinguishDirectAndLoggedSuccess() {
    var solver = AlgorithmBase.create(new Topo(chain(), 0, 1, false, new Random(2)), "Greedy_H", 3);
    var output = new java.io.ByteArrayOutputStream();
    solver.reportTo(new java.io.PrintStream(output), "test", "Greedy_H");
    var result = solver.work(List.of(new Pair(0, 1)));
    assertEquals("[test] Established: [0⟷1 × 2] - Greedy_H", output.toString().strip());
    assertEquals(2, result.entanglements());
    assertEquals("0⟷1\n [0, 1], 2 0\n", solver.trace());
  }

  @Test
  void expectedThroughput() {
    var routing =
        AlgorithmBase.create(
            new Topo(chain(), Math.log(2), .9, false, new Random(19900111L)), "Online", 3);
    var requests = List.of(new Pair(0, 2));
    int total = 0;
    for (int i = 0; i < 5000; i++) total += routing.work(requests).entanglements();
    assertEquals(.5625, total / 5000.0, .03);
  }

  @Test
  void repairConsumesOneBackup() {
    var graph =
        new Topo.Geometry(
            List.of(new Node(0, 0, 4), new Node(1, 0, 4), new Node(2, 0, 4)),
            List.of(
                new Topo.Geometry.Span(0, 1, 1),
                new Topo.Geometry.Span(1, 2, 1),
                new Topo.Geometry.Span(0, 2, 1)));
    Topo net = new Topo(graph, 0, 1, false, new Random(1));
    var routing = new OnlineAlgorithm(net, 2, true);
    var primary = new AlgorithmBase.Route(List.of(0, 1, 2), 1, 0);
    var backup = new AlgorithmBase.Route(List.of(0, 2), 1, 0);
    net.reserve(primary.nodes(), 1);
    var remaining = new HashMap<>(Map.of(backup.nodes(), 1));
    assertEquals(backup.nodes(), routing.repair(primary, List.of(backup), remaining).path());
    assertEquals(primary.nodes(), routing.repair(primary, List.of(backup), remaining).path());
  }

  @Test
  void previewPaints() throws Exception {
    var net = new Topo(chain(), 0, 1, false, new Random(1));
    var view = new Visualizer(net);
    var solver = AlgorithmBase.create(net, "Online", 3);
    view.setSize(840, 800);
    var image =
        new java.awt.image.BufferedImage(840, 800, java.awt.image.BufferedImage.TYPE_INT_RGB);
    var g = image.createGraphics();
    try {
      solver.work(List.of(new Pair(0, 2)), view);
      assertTrue(net.links.stream().noneMatch(link -> link.ready));
      view.paint(g);
    } finally {
      g.dispose();
    }
    var colors =
        Arrays.stream(image.getRGB(0, 0, 840, 800, null, 0, 840))
            .boxed()
            .collect(java.util.stream.Collectors.toSet());
    for (var color : List.of(java.awt.Color.MAGENTA, java.awt.Color.BLUE, java.awt.Color.GREEN))
      assertTrue(colors.contains(color.getRGB()));
  }

  // Reference commit c27e970. Digest the first complete path journal and its
  // physical outcome, including all recovery entries and phase labels.
  @Test
  void referenceTraces() throws Exception {
    Map<String, String> expected =
        Map.ofEntries(
            Map.entry("BotCap", "ddaf734526c203d8f27a40c43805bd62914327126cad51e38e8af0832516ba03"),
            Map.entry(
                "BotCap-R", "3d198b747f1fc77c59389a0749f72112349960b9d807484daa36fa02a7167b4c"),
            Map.entry("CR", "03c24036800e8bd072dcc8eda82acf46f399cbaebb6d6b7c0c0f4415d7ecd68c"),
            Map.entry("CR-R", "f220d47c9deac87872f54140e4518b7035689533de2991eda6d00f57e48ee02e"),
            Map.entry(
                "Greedy_G", "25b302f01b095e8fdad01a16c2201e62a45788faecfd62c822e09de2c6dc5f70"),
            Map.entry(
                "Greedy_H", "867398e1f1328cd68cc4c889d06bf78b32e17a9b20d3319dd2470d3e0d820c26"),
            Map.entry(
                "MultiMetric", "ddaf734526c203d8f27a40c43805bd62914327126cad51e38e8af0832516ba03"),
            Map.entry(
                "MultiMetric-R",
                "3d198b747f1fc77c59389a0749f72112349960b9d807484daa36fa02a7167b4c"),
            Map.entry(
                "MultiMetric_G",
                "c284205a8867ce9276f6baccf7a4f458468de841f15d4fa7f3914f8be2bb9647"),
            Map.entry("Online", "8d8867e47d88cfa0bd4bce3c4a3a3c0051a40e2b7bea3cb1b1c2df5f22847f5e"),
            Map.entry(
                "Online-R", "3b0ebacdef0d6a0f952e6fcfee1763e16e02419cec2ed39963a9851a34c92279"),
            Map.entry("SL", "f1236593deb90443330911bb1c1c0493989ed6a521ce52d22ae0be6550e7e854"),
            Map.entry("SL-R", "a61180d3375261eb9ea2c50c317b2e034e04eb50152a7e49dee79fbf8404981e"),
            Map.entry(
                "SumDist", "108dfd692a2db8925acec3cebd0ddafd2f2dfbfc4d8abef67f5c758d9213daaf"),
            Map.entry(
                "SumDist-R", "f220d47c9deac87872f54140e4518b7035689533de2991eda6d00f57e48ee02e"));
    assertEquals(configs.KNOWN, expected.keySet());
    var geometry = Topo.Geometry.generate(50, 6, new Random(19900111L));
    for (var name : expected.keySet()) {
      var net = new Topo(geometry, .031, .9, false, new Random(90210));
      var solver = AlgorithmBase.create(net, name, 3);
      var outcome = solver.work(Simulation.requests(new Random(1234), 50, 1));
      String text =
          solver.trace() + "RESULT " + outcome.pairs() + " " + outcome.entanglements() + "\n";
      byte[] bytes = text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
      var digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
      assertEquals(expected.get(name), HexFormat.of().formatHex(digest), name);
    }
  }

  @Test
  void originalGeometries() throws Exception {
    var reference =
        Map.of(
            1,
            "da25bedc75e5c4dff5098269dd76bc53265b5a2326c9ce2c2dd1b0990ce57c09",
            3,
            "4b6cb1eaa9ad10f2a852ec11afea55c5cbb6d9b7bf1bc7258962944c0220ad4d",
            6,
            "b9df1005a14ceef45c0fe9a921ca18f5d8a6335144f38fa341b0bcdb3fbcbb5f");
    for (var entry : reference.entrySet()) {
      var t = Topo.generate(50, .9, 3, .031, entry.getKey(), new Random(19900111L));
      var digest =
          java.security.MessageDigest.getInstance("SHA-256")
              .digest(t.toConfig().getBytes(java.nio.charset.StandardCharsets.UTF_8));
      assertEquals(entry.getValue(), HexFormat.of().formatHex(digest), "degree " + entry.getKey());
      assertEquals(t.toConfig(), new Topo(t.toConfig()).toConfig());
    }
  }

  @Test
  void routesAndCycles(@TempDir Path dir) throws Exception {
    var net =
        new Topo(
            """
            4 // nodes
            0.02
            0.9
            3
            4 0 0
            4 0 1
            4 1 1
            4 1 0
            0 1 2
            1 2 2
            2 3 2
            3 0 2
            """);
    var file = dir.resolve("dist/route_storage.txt");
    net.useRoutes(new Topo.RouteStorage(file));
    assertEquals(2, net.getAllElementCycles().size());
    assertTrue(Files.readString(file).startsWith("/XHlXKOhPbtb3CpRD0IpTMxAav6cPTJ9SOR6+ELkJ6E= "));
    assertEquals(List.of(0, 3, 2), net.applyCycle(List.of(0, 1, 2), List.of(0, 1, 2, 3)));
    assertEquals(2, net.getAllRoutes(0, 2).size());
    net.buildAllRoutes();
    var copy = new Topo(net);
    copy.useRoutes(new Topo.RouteStorage(file));
    assertEquals(net.getAllRoutes(0, 2), copy.getAllRoutes(2, 0));
    assertEquals("N#0 [4/4] @ (0.00, 0.00)", net.topology.nodes().getFirst().toFullString(net, 0));
    assertEquals("L#0 ✗ (0,1) 1.00km", net.links.getFirst().toString());
    assertEquals(2, net.hopsAway(0, 2));
    assertEquals(Set.of(0, 1, 3), net.kHopNeighbors(0, 0));
  }

  @Test
  void phaseFourAndDiagnostics() {
    var net = new Topo(chain(), 0, 1, false, new Random(42));
    var path = List.of(0, 1, 2);
    net.reserve(path, 2);
    net.entangle();
    assertTrue(net.toFullString().contains("0/4 1.0 0.0"));
    assertEquals(2, net.widthPhase4(path));
    assertTrue(net.swap(1, net.links.get(0), net.links.get(2)));
    assertEquals(1, net.widthPhase4(path));
    assertEquals(List.of(path), net.getEstablishedEntanglements(0, 2));
    net.clearOnlyPhase4();
    assertEquals(0, net.established(0, 2));
    assertEquals(2, net.widthPhase4(path));
    assertFalse(net.isClean());
    net.reset();
    assertTrue(net.isClean());
    double[] state = new double[3];
    assertEquals(2., net.e(path, 2, state));
    assertEquals(2., net.inferredE(path, 2, 2, state));
  }

  @Test
  void launchOptions() throws Exception {
    var config = configs.load(configs.DEFAULT).withNodes(List.of(50, 100));
    assertEquals(24, config.settings().size());
    var bytes = new java.io.ByteArrayOutputStream();
    var terminal = new java.io.PrintStream(bytes);
    Simulation.confirmHeadless(new java.io.ByteArrayInputStream("Y\n".getBytes()), terminal);
    assertThrows(
        java.io.IOException.class,
        () ->
            Simulation.confirmHeadless(
                new java.io.ByteArrayInputStream("N\n".getBytes()), terminal));
    assertTrue(bytes.toString().contains("[Y/N]"));
  }

  @Test
  void utilityParity() {
    assertEquals(10, utils.utils.C(5, 2).intValue());
    assertEquals(List.of(1, 0, 1, 0), utils.utils.digits(5, 2, 4));
    assertEquals(6, utils.CollectionUtils.arrangements(List.of(1, 2, 3)).size());
    assertEquals(List.of(4, 1), utils.CollectionUtils.pmap(List.of(2, 1), v -> v * v));
    var axis = new utils.Vectors.Vector3(0, 0, 1);
    var rotated =
        utils.Vectors.rotationMatrix(axis, Math.PI / 2).times(new utils.Vectors.Vector3(1, 0, 0));
    assertEquals(1., rotated.y(), 1e-12);
    assertEquals(
        new utils.Vectors.Vector4(1, 2, 3, 1),
        utils.Vectors.translationMatrix(1, 2, 3).times(new utils.Vectors.Vector4(0, 0, 0, 1)));
  }
}
