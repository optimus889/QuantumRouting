package quantum;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.*;

public record configs(
    long seed,
    boolean simpleTest,
    int trials,
    int workers,
    int rounds,
    List<Integer> nodes,
    List<Integer> degree,
    List<Double> p,
    List<Double> q,
    List<Integer> k,
    List<Integer> pairs,
    List<String> algorithms,
    List<String> extraAlgorithms) {
  static final ObjectMapper JSON = new ObjectMapper();
  static final Set<String> KNOWN =
      Set.of(
          "Online",
          "Online-R",
          "SL",
          "SL-R",
          "Greedy_G",
          "Greedy_H",
          "CR",
          "CR-R",
          "MultiMetric",
          "MultiMetric-R",
          "SumDist",
          "SumDist-R",
          "BotCap",
          "BotCap-R",
          "MultiMetric_G");

  record Setting(int nodes, int degree, double p, double q, int k, int pairs, int round) {
    String id() {
      return nodes + "#" + round + "-" + q + "-" + k + "-" + p + "-" + degree + "-" + pairs;
    }
  }

  static final Path DEFAULT = Path.of("src/main/resources/config/paper.json");
  static final List<Double> SIMPLE_P = List.of(.8, .5);
  static final int SIMPLE_REPEAT = 1000;
  static final int MAX_PAIRS = 10;

  int parallelism() {
    return workers == 0 ? Runtime.getRuntime().availableProcessors() : workers;
  }

  long simpleSlots() {
    return simpleTest ? (long) SIMPLE_P.size() * (MAX_PAIRS - 1) * SIMPLE_REPEAT : 0;
  }

  long formalSlots() {
    return settings().stream().mapToLong(s -> (long) names(s).size() * trials).sum();
  }

  static configs load(Path file) throws java.io.IOException {
    var config = JSON.readValue(file.toFile(), configs.class);
    config.validate();
    return config;
  }

  configs withNodes(List<Integer> sizes) {
    var result =
        new configs(
            seed,
            simpleTest,
            trials,
            workers,
            rounds,
            List.copyOf(sizes),
            degree,
            p,
            q,
            k,
            pairs,
            algorithms,
            extraAlgorithms);
    result.validate();
    return result;
  }

  void validate() {
    for (var list : List.of(nodes, degree, p, q, k, pairs, algorithms)) {
      if (list.isEmpty() || new HashSet<>(list).size() != list.size())
        throw new IllegalArgumentException("Expected distinct, nonempty settings");
    }
    if (trials < 1
        || workers < 0
        || rounds < 1
        || Collections.min(nodes) < 6
        || Collections.min(degree) < 1
        || Collections.max(degree) >= Collections.min(nodes)
        || Collections.min(k) < 0
        || Collections.min(pairs) < 1
        || Collections.max(pairs) > Collections.min(nodes) / 2
        || p.stream().anyMatch(x -> !(x > 0 && x < 1))
        || q.stream().anyMatch(x -> !(x > 0 && x <= 1)))
      throw new IllegalArgumentException("Invalid experiment parameters");
    if (!KNOWN.containsAll(algorithms)
        || !KNOWN.containsAll(extraAlgorithms)
        || !Collections.disjoint(algorithms, extraAlgorithms)
        || new HashSet<>(extraAlgorithms).size() != extraAlgorithms.size())
      throw new IllegalArgumentException("Unknown or duplicate algorithm");
  }

  // One factor at a time. The first element of each axis is its reference value.
  List<Setting> settings() {
    var result = new ArrayList<Setting>();
    for (int r = 1; r <= rounds; r++)
      for (int d : degree)
        for (double a : p)
          for (int n : nodes)
            for (double b : q)
              for (int h : k)
                for (int count : pairs.stream().sorted().toList()) {
                  int changes =
                      (n == nodes.getFirst() ? 0 : 1)
                          + (d == degree.getFirst() ? 0 : 1)
                          + (a == p.getFirst() ? 0 : 1)
                          + (b == q.getFirst() ? 0 : 1)
                          + (h == k.getFirst() ? 0 : 1)
                          + (count == pairs.getFirst() ? 0 : 1);
                  if (changes <= 1) result.add(new Setting(n, d, a, b, h, count, r));
                }
    return result;
  }

  List<String> names(Setting s) {
    var result = new ArrayList<>(algorithms);
    if (s.nodes == nodes.getFirst()
        && s.degree == degree.getFirst()
        && s.p == p.getFirst()
        && s.q == q.getFirst()
        && s.k == k.getFirst()) result.addAll(extraAlgorithms);
    return result;
  }
}
