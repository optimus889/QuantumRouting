package quantum.algorithm;

import static java.lang.Math.*;
import static utils.CollectionUtils.hashSet;

import java.util.*;
import java.util.function.Predicate;
import quantum.topo.*;
import quantum.topo.Topo.Edge;

/** One solver owns the physical state and route cache for a single experiment. */
public abstract class AlgorithmBase {
  public record Pair(int src, int dst) {}

  public record Route(List<Integer> nodes, int width, double cost) {
    public int start() {
      return nodes.getFirst();
    }

    public int end() {
      return nodes.getLast();
    }
  }

  public record Outcome(int pairs, int entanglements) {}

  private java.io.PrintStream terminal;
  private String prefix, suffix;

  public void reportTo(java.io.PrintStream terminal, String settings, String name) {
    this.terminal = terminal;
    prefix = "[" + settings + "] Established: [";
    suffix = "] - " + name;
  }

  final StringBuilder log = new StringBuilder();

  public String trace() {
    return log.toString();
  }

  void logPath(Route r, int succ, String suffix) {
    log.append(" ")
        .append(r.nodes())
        .append(", ")
        .append(r.width())
        .append(" ")
        .append(succ)
        .append(suffix)
        .append("\n");
  }

  void logRecovery(Route r, int count) {
    log.append(" ").append(r.nodes()).append(", ").append(count).append(" // recovery\n");
  }

  void logBackup(List<Integer> path, int width, int good, int taken) {
    log.append("  ")
        .append(path)
        .append(", ")
        .append(width)
        .append(" ")
        .append(good)
        .append(" ")
        .append(taken)
        .append("\n");
  }

  public final Topo net;
  final boolean recovery;
  final int k;
  final List<Route> major = new ArrayList<>(), extra = new ArrayList<>();

  AlgorithmBase(Topo net, int k, boolean recovery) {
    this.net = net;
    this.k = k;
    net.k = k;
    this.recovery = recovery;
  }

  public List<Route> routes() {
    var routes = new ArrayList<>(major);
    routes.addAll(extra);
    return List.copyOf(routes);
  }

  public static AlgorithmBase create(Topo net, String name, int k) {
    boolean recovery = !name.endsWith("-R");
    return switch (name.replace("-R", "")) {
      case "Online" -> new OnlineAlgorithm(net, k, recovery);
      case "SL" -> new SingleLink(net, k, recovery);
      case "Greedy_G" -> new GreedyGeographicRouting(net, k);
      case "Greedy_H" -> new GreedyHopRouting(net, k);
      case "CR" -> new CreationRate(net, k, recovery);
      case "BotCap" -> new BotCap(net, k, recovery);
      case "SumDist" -> new SumDist(net, k, recovery);
      case "MultiMetric" -> new MultiMetric(net, k, recovery);
      case "MultiMetric_G" -> new GlobalLinkState(net, k, recovery);
      default -> throw new IllegalArgumentException(name);
    };
  }

  void prepare() {
    log.setLength(0);
    major.clear();
    extra.clear();
  }

  abstract void P2(List<Pair> requests);

  abstract void P4(List<Pair> requests);

  public final Outcome work(List<Pair> requests) {
    return work(requests, null);
  }

  public final Outcome work(
      List<Pair> requests, java.util.function.Consumer<List<Pair>> beforeReset) {
    utils.utils.require(net.isClean());
    prepare();
    log.append(String.join(", ", requests.stream().map(p -> p.src + "⟷" + p.dst).toList()))
        .append("\n");
    P2(requests);
    net.entangle();
    P4(requests);
    int successes = 0, total = 0;
    var established = terminal == null ? null : new StringJoiner(", ", prefix, suffix);
    for (var p : requests) {
      int count = net.established(p.src(), p.dst());
      if (established != null) established.add(p.src() + "⟷" + p.dst() + " × " + count);
      if (count > 0) successes++;
      total += count;
    }
    // Emit a whole slot in one call so concurrent tasks cannot interleave pairs.
    if (established != null) terminal.println(established);
    if (beforeReset != null) beforeReset.accept(requests);
    net.reset();
    return new Outcome(successes, total);
  }

  void swapAllocated(String suffix) {
    for (var list : List.of(major, extra))
      for (var r : list) {
        int before = net.established(r.start(), r.end());
        swapAlong(r.nodes(), r.width(), false);
        logPath(r, net.established(r.start(), r.end()) - before, suffix);
      }
  }

  void swapAlong(List<Integer> p, int width, boolean exclusive) {
    for (int i = 1; i < p.size() - 1; i++) {
      int u = p.get(i);
      Predicate<Link> available = c -> c.ready && c.next(u) == null && (!exclusive || !c.used);
      for (int j = 0; j < width; j++) {
        var left = net.edge(u, p.get(i - 1)).find(available);
        var right = net.edge(u, p.get(i + 1)).find(available);
        if (left == null || right == null) break;
        net.swap(u, left, right);
        if (exclusive) {
          left.used = true;
          if (i == p.size() - 2) right.used = true;
        }
      }
    }
  }

  int hops(int from, int to) {
    return net.hopsAway(from, to);
  }

  double weight(Edge e) {
    return e.length + (net.q == 1 ? 0 : log(1 / net.q) / net.alpha);
  }

  private static List<Integer> path(int last, int[] previous) {
    var result = new LinkedList<Integer>();
    for (int v = last; v != -1; v = previous[v]) result.addFirst(v);
    return List.copyOf(result);
  }

  Route shortest(Pair pair, Collection<Edge> edges, boolean unit) {
    var route = net.shortestPath(edges, pair.src, pair.dst, unit ? e -> 1 : this::weight);
    return route.nodes().isEmpty() ? null : new Route(route.nodes(), 0, route.cost());
  }

  // The queue stores (vertex, predecessor); the comparator reads the live score.
  // The original two algorithms insert reverse edges in different orders.
  private Route search(Pair pair, Collection<Edge> edges, int w) {
    int n = net.memory.length;
    List<List<Edge>> adj = new ArrayList<>(n);
    for (int i = 0; i < n; i++) adj.add(new ArrayList<>());
    for (var e : edges) {
      adj.get(e.a).add(e);
      adj.get(e.b).add(e);
    }

    if (adj.get(pair.src).isEmpty() || adj.get(pair.dst).isEmpty()) return null;
    int[] previous = new int[n];
    Arrays.fill(previous, -2);
    double[] score = new double[n];
    Arrays.fill(score, Double.POSITIVE_INFINITY);
    double[][] distribution = new double[n][];
    PriorityQueue<Pair> queue = new PriorityQueue<>(Comparator.comparingDouble(a -> score[a.src]));
    score[pair.src] = Double.NEGATIVE_INFINITY;
    distribution[pair.src] = new double[w + 1];
    queue.offer(new Pair(pair.src, -1));
    while (!queue.isEmpty()) {
      var entry = queue.poll();
      int u = entry.src;
      if (previous[u] != -2) continue;
      previous[u] = entry.dst;
      if (u == pair.dst) return new Route(path(u, previous), w, score[u]);
      int hops = path(u, previous).size();
      for (var e : adj.get(u)) {
        int v = e.other(u);
        double[] next = distribution[u].clone();
        double cost = -net.expectedYield(next, e.p, hops);
        if (cost < score[v]) {
          score[v] = cost;
          distribution[v] = next;
          queue.add(new Pair(v, u));
        }
      }
    }
    return null;
  }

  public Route widest(Pair pair, boolean expected) {
    for (int w = min(net.memory[pair.src], net.memory[pair.dst]); w > 0; w--) {
      var available = new ArrayList<Edge>();
      for (var e : net.edges) {
        if (e.free < w) continue;
        if (e.a != pair.src && e.a != pair.dst && net.memory[e.a] < 2 * w) continue;
        if (e.b != pair.src && e.b != pair.dst && net.memory[e.b] < 2 * w) continue;
        available.add(e);
      }
      var edges = hashSet(available);
      Route candidate = expected ? search(pair, edges, w) : shortest(pair, edges, false);
      if (candidate != null && !expected) return new Route(candidate.nodes(), w, candidate.cost());
      if (candidate != null) return candidate;
    }
    return null;
  }
}
