package quantum.algorithm;

import static java.lang.Math.*;
import static utils.CollectionUtils.hashSet;

import java.util.*;
import quantum.topo.*;
import quantum.topo.Topo.Edge;
import utils.CollectionUtils.ReducibleLazyEvaluation;

abstract class OfflinePathBasedAlgorithm extends AlgorithmBase {
  private final ReducibleLazyEvaluation<Pair, List<Route>> cache =
      new ReducibleLazyEvaluation<>(
          this::enumerate,
          p -> p.src() > p.dst() ? new Pair(p.dst(), p.src()) : p,
          (p, routes) -> p.src() > p.dst() ? routes.reversed() : routes);
  private final ReducibleLazyEvaluation<Edge, Double> metrics =
      new ReducibleLazyEvaluation<>(this::metric);
  final ReducibleLazyEvaluation<Integer, List<Pair>> segmentsToTry =
      new ReducibleLazyEvaluation<>(
          length -> {
            var segments = new LinkedHashSet<Pair>();
            if (length > 1) {
              for (int step = Integer.highestOneBit(length - 1); step > 0; step /= 2) {
                for (int i = 0; i < length - 1; i += step)
                  segments.add(new Pair(i, min(i + step, length - 1)));
              }
            }
            return List.copyOf(segments);
          });

  @Override
  final double weight(Edge edge) {
    return metrics.get(edge);
  }

  double metric(Edge edge) {
    return super.weight(edge);
  }

  OfflinePathBasedAlgorithm(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  Comparator<Route> comparator() {
    return Comparator.comparingDouble(Route::cost);
  }

  @Override
  void P4(List<Pair> requests) {
    swapAllocated(" // online");
    adaptive();
    log.append("\n");
  }

  // ReducibleLazyEvaluation looks up a canonical key but stores a miss under
  // the submitted key. Its post-transform reverses the route list, not the nodes.
  List<Route> alternatives(Pair pair) {
    return cache.get(pair);
  }

  private List<Route> enumerate(Pair pair) {
    var candidates = new PriorityQueue<Route>(Comparator.comparingDouble(Route::cost));
    var visited = new HashMap<HashSet<Edge>, Route>();
    var edges = hashSet(net.edges);
    var shortest = shortest(pair, edges, false);
    visited.put(hashSet(edges), shortest);
    if (shortest != null) candidates.add(shortest);
    // Check the 50-route threshold only between complete expansion rounds.
    for (int round = 0; round < 100 && candidates.size() < 50; round++) {
      for (var entry : new ArrayList<>(visited.entrySet())) {
        var graph = entry.getKey();
        var route = entry.getValue();
        if (route == null) break;
        for (var edge : new LinkedHashSet<>(net.pathEdges(route.nodes()))) {
          graph.remove(edge);
          if (!visited.containsKey(graph)) {
            var next = shortest(pair, graph, false);
            visited.put(hashSet(graph), next);
            if (next != null && !candidates.contains(next)) candidates.add(next);
          }
          graph.add(edge);
        }
      }
    }
    var result = new ArrayList<Route>();
    while (!candidates.isEmpty()) {
      var r = candidates.poll();
      result.add(new Route(r.nodes(), net.width(r.nodes()), r.cost()));
    }
    return result;
  }

  void fill(List<Pair> requests) {
    boolean changed;
    do {
      changed = false;
      for (var p : requests) {
        Route r = widest(p, false);
        if (r != null) {
          net.reserve(r.nodes(), r.width());
          extra.add(r);
          changed = true;
          break;
        }
      }
    } while (changed);
  }

  @Override
  void P2(List<Pair> requests) {
    var queue = new PriorityQueue<Route>(comparator());
    for (var request : requests) queue.addAll(alternatives(request));
    for (int i = 0; i < 100 * requests.size() && !queue.isEmpty(); i++) {
      var r = queue.remove();
      int width = net.width(r.nodes());
      if (width == 0) {
        queue.add(r);
        break;
      }
      if (width < r.width()) {
        queue.add(new Route(r.nodes(), width, r.cost()));
        continue;
      }
      major.add(r);
      net.reserve(r.nodes(), width);
    }
    fill(requests);
    if (recovery) {
      var secondary = new ArrayList<>(major);
      secondary.addAll(queue);
      for (var r : secondary) {
        int count = 0;
        for (int i = 1; i < r.nodes().size(); i++) {
          var e = net.edge(r.nodes().get(i - 1), r.nodes().get(i));
          // P2Recovery logs every available channel before qubit constraints.
          count += e.free;
          net.reserve(e, min(e.free, min(net.memory[e.a], net.memory[e.b])));
        }
        if (count > 0) logRecovery(r, count);
      }
    }
  }

  void adaptive() {
    Set<Link> visited = new HashSet<>();
    for (var c : net.links) if (c.swapped()) visited.add(c);
    for (var r : major) {
      int before = net.established(r.start(), r.end());
      var inbound = new HashMap<Integer, Set<Link>>();
      var outbound = new HashMap<Integer, Set<Link>>();
      for (int u : r.nodes()) {
        inbound.put(u, new HashSet<>());
        outbound.put(u, new HashSet<>());
      }
      for (int w = 0; w < r.width(); w++) {
        var segments = new ArrayDeque<Pair>();
        segments.add(new Pair(0, r.nodes().size() - 1));
        while (!segments.isEmpty()) {
          var indices = segments.remove();
          int s = r.nodes().get(indices.src()), d = r.nodes().get(indices.dst());
          var pair = new Pair(s, d);
          var local = net.neighborhood(s, k);
          var other = net.neighborhood(d, k);
          var links = local.stream().filter(c -> other.contains(c) && c.reserved).toList();
          if (shortest(pair, edgesOf(links), false) == null) {
            int mid = (indices.src() + indices.dst()) / 2;
            if (mid != indices.src()) segments.add(new Pair(indices.src(), mid));
            if (mid != indices.dst()) segments.add(new Pair(mid, indices.dst()));
            continue;
          }
          while (true) {
            var free = links.stream().filter(c -> c.ready && !visited.contains(c)).toList();
            var rp = shortest(pair, edgesOf(free), false);
            if (rp == null) break;
            var path = rp.nodes();
            for (int i = 1; i < path.size() - 1; i++) {
              int a = path.get(i - 1), u = path.get(i), b = path.get(i + 1);
              Link left =
                  net.edge(a, u)
                      .find(
                          c ->
                              c.ready
                                  && c.next(u) == null
                                  && !inbound.getOrDefault(a, Set.of()).contains(c));
              Link right =
                  net.edge(b, u)
                      .find(
                          c ->
                              c.ready
                                  && c.next(u) == null
                                  && !outbound.getOrDefault(b, Set.of()).contains(c));
              if (left == null || right == null) continue;
              visited.add(left);
              visited.add(right);
              if (a == s && left.next(a) == null) join(a, left, inbound, outbound);
              if (b == d && right.next(b) == null) join(b, right, outbound, inbound);
              net.swap(u, left, right);
            }
            if (path.size() == 2) {
              Link direct =
                  net.edge(s, d)
                      .find(
                          c ->
                              c.ready
                                  && !(c.atA != null && c.atB != null)
                                  && !inbound.get(s).contains(c)
                                  && !outbound.get(d).contains(c)
                                  && !visited.contains(c));
              if (direct != null) {
                visited.add(direct);
                join(s, direct, inbound, outbound);
                join(d, direct, outbound, inbound);
              }
            }
          }
        }
      }
      logPath(r, net.established(r.start(), r.end()) - before, " // offline");
    }
  }

  Set<Edge> edgesOf(Collection<Link> links) {
    var edges = new LinkedHashSet<Edge>();
    for (var c : links) edges.add(net.edge(c.a, c.b));
    return edges;
  }

  void join(int u, Link c, Map<Integer, Set<Link>> in, Map<Integer, Set<Link>> out) {
    Link pending =
        in.get(u).stream()
            .filter(link -> link.next(u) == null)
            .min(Comparator.comparingInt(link -> link.id))
            .orElse(null);
    if (pending != null && c.next(u) == null) net.swap(u, pending, c);
    else out.get(u).add(c);
  }
}

class CreationRate extends OfflinePathBasedAlgorithm {
  CreationRate(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  @Override
  double metric(Edge e) {
    return pow(E, net.alpha * e.length);
  }
}

class SumDist extends OfflinePathBasedAlgorithm {
  SumDist(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }
}

class BotCap extends OfflinePathBasedAlgorithm {
  BotCap(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  @Override
  Comparator<Route> comparator() {
    return Comparator.comparingInt(Route::width).reversed().thenComparingDouble(Route::cost);
  }
}

class MultiMetric extends OfflinePathBasedAlgorithm {
  MultiMetric(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  @Override
  Comparator<Route> comparator() {
    return Comparator.comparingDouble(
        r -> log(r.cost()) / log(2) - r.width() + (r.width() == 1 ? 10000 : 0));
  }
}

class GlobalLinkState extends MultiMetric {
  GlobalLinkState(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  @Override
  void P4(List<Pair> requests) {

    var free = hashSet(net.links.stream().filter(c -> c.ready).toList());
    while (true) {
      var edges = hashSet(edgesOf(free));
      Route best = null;
      for (var request : requests) {
        var r = shortest(request, edges, true);
        if (r != null && (best == null || r.cost() < best.cost())) best = r;
      }
      if (best == null) return;
      var path = best.nodes();
      int width = net.widthPhase4(path);
      if (path.size() == 2)
        for (var c : net.edge(best.start(), best.end()).links)
          if (c.ready && !c.swapped()) free.remove(c);
      for (int i = 1; i < path.size() - 1; i++) {
        int u = path.get(i);
        for (int j = 0; j < width; j++) {
          var left = net.edge(path.get(i - 1), u).find(c -> c.ready && c.next(u) == null);
          var right = net.edge(path.get(i + 1), u).find(c -> c.ready && c.next(u) == null);
          if (left == null || right == null) break;
          net.swap(u, left, right);
          free.remove(left);
          free.remove(right);
        }
      }
    }
  }
}
