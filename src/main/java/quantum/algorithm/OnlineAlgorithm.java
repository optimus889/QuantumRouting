package quantum.algorithm;

import static java.lang.Math.*;

import java.util.*;
import quantum.topo.*;

public class OnlineAlgorithm extends AlgorithmBase {
  final Map<Route, List<Route>> backups = new HashMap<>();

  public OnlineAlgorithm(Topo net, int k, boolean recovery) {
    super(net, k, recovery);
  }

  @Override
  void prepare() {
    super.prepare();
    backups.clear();
  }

  // P2 samples each assigned channel for visualization, then phase 3 resamples it.
  void assign(Route route) {
    for (var edge : net.pathEdges(route.nodes())) {
      var e = net.edge(edge.a, edge.b);
      for (int i = 0; i < route.width(); i++) {
        var c = e.find(link -> !link.reserved);
        c.assignQubits();
        c.tryEntanglement();
      }
    }
  }

  @Override
  void P4(List<Pair> requests) {
    Map<Route, List<Recovery>> logged = new HashMap<>();
    for (var r : major) {
      int before = net.established(r.start(), r.end());
      var alternatives = backups.get(r);
      var data = logged.computeIfAbsent(r, key -> new ArrayList<>());
      var remaining = new HashMap<List<Integer>, Integer>();
      for (var a : alternatives) {
        int good = Integer.MAX_VALUE;
        for (var e : net.pathEdges(a.nodes())) {
          int count = 0;
          for (var c : net.edge(e.a, e.b).links) if (c.ready) count++;
          good = min(good, count);
        }
        data.add(new Recovery(a.nodes(), good));
        remaining.put(a.nodes(), a.width());
      }
      for (int i = 0; i < r.width(); i++) {
        var repair = repair(r, alternatives, remaining);
        for (var path : repair.picked())
          for (var entry : data)
            if (entry.path.equals(path)) {
              entry.taken++;
              break;
            }
        swapAlong(repair.path(), 1, true);
      }
      int succ = 0;
      if (r.nodes().size() > 2) succ = net.established(r.start(), r.end()) - before;
      else
        for (var c : net.edge(r.start(), r.end()).links) {
          if (c.ready && c.next(r.start()) == null && !c.used) {
            c.used = true;
            if (++succ == r.width()) break;
          }
        }
      logPath(r, succ, "");
      // The reference logs the major width, not the assigned backup width.
      for (var a : data) logBackup(a.path, r.width(), a.good, a.taken);
    }
    log.append("\n");
  }

  static final class Recovery {
    final List<Integer> path;
    final int good;
    int taken;

    Recovery(List<Integer> path, int good) {
      this.path = path;
      this.good = good;
    }
  }

  /** Return feasible candidates in request order. Cost is the negative expected yield. */
  public List<Route> calCandidates(List<Pair> requests) {
    var candidates = new ArrayList<Route>();
    for (var pair : requests) {
      var route = widest(pair, true);
      if (route != null) candidates.add(route);
    }
    return candidates;
  }

  @Override
  void P2(List<Pair> requests) {
    while (true) {
      Route best = null;
      for (var r : calCandidates(requests)) {
        if (r.cost() < 0 && (best == null || r.cost() < best.cost())) best = r;
      }
      if (best == null) break;
      assign(best);
      major.add(best);
      backups.put(best, new ArrayList<>());
    }
    if (recovery) P2Extra();
  }

  void P2Extra() {
    for (var r : major) {
      var list = backups.get(r);
      var p = r.nodes();
      for (int len = 1; len <= k && len < p.size(); len++)
        for (int i = 0; i + len < p.size(); i++) {
          Route alt = widest(new Pair(p.get(i), p.get(i + len)), true);
          if (alt != null && alt.cost() < 0) {
            assign(alt);
            list.add(alt);
          }
        }

      list.sort(Comparator.comparingInt(a -> a.nodes().size() * 10000 + p.indexOf(a.start())));
    }
  }

  // List<Node> in the reference hashes node identities. Preserve that traversal
  // rule when several detours are folded into one route.
  private final class Detour {
    private final List<Integer> nodes;

    Detour(List<Integer> nodes) {
      this.nodes = nodes;
    }

    @Override
    public boolean equals(Object other) {
      return other instanceof Detour d && nodes.equals(d.nodes);
    }

    public int hashCode() {
      int hash = 1;
      for (int i : nodes) hash = 31 * hash + System.identityHashCode(net.topology.nodes().get(i));
      return hash;
    }
  }

  public record Repair(List<Integer> path, Set<List<Integer>> picked) {}

  public Repair repair(Route r, List<Route> alternatives, Map<List<Integer>, Integer> remaining) {
    var p = r.nodes();
    var broken = new ArrayList<Integer>();
    for (int i = 0; i < p.size() - 1; i++) {
      if (net.edge(p.get(i), p.get(i + 1)).find(c -> c.reserved && !c.swapped() && !c.ready)
          != null) broken.add(i);
    }
    var chosen = new HashSet<Detour>();
    var repaired = new HashSet<Integer>();
    for (int gap : broken) {
      if (repaired.contains(gap)) continue;
      int next = 0;
      boolean found = false;
      var candidates = new ArrayList<Route>();
      for (var a : alternatives)
        if (p.indexOf(a.start()) <= gap
            && gap < p.indexOf(a.end())
            && remaining.get(a.nodes()) > 0
            && !chosen.contains(new Detour(a.nodes()))) candidates.add(a);
      candidates.sort(
          Comparator.comparingInt(a -> p.indexOf(a.start()) * 10000 + p.indexOf(a.end())));
      for (var a : candidates) {
        int start = p.indexOf(a.start());
        if (start < next) continue;
        next = p.indexOf(a.end());
        var coverage = new HashSet<Integer>();
        for (int i : broken) if (i >= start && i < next) coverage.add(i);
        if (!Collections.disjoint(coverage, repaired)) continue;
        chosen = utils.CollectionUtils.hashSet(chosen);
        chosen.add(new Detour(a.nodes()));
        repaired.addAll(coverage);
        remaining.merge(a.nodes(), -1, Integer::sum);
        found = true;
        break;
      }
      if (!found) break;
    }
    var result = p;
    var picked = new LinkedHashSet<List<Integer>>();
    for (var detour : chosen) {
      var rp = detour.nodes;
      picked.add(rp);
      var edges = new LinkedHashSet<>(net.pathEdges(result));
      int from = result.indexOf(rp.getFirst()), to = result.lastIndexOf(rp.getLast());
      if (from >= 0 && to > from) edges.removeAll(net.pathEdges(result.subList(from, to + 1)));
      edges.addAll(net.pathEdges(rp));
      var shortest = shortest(new Pair(result.getFirst(), result.getLast()), edges, true);
      result = shortest == null ? List.of() : shortest.nodes();
    }
    return new Repair(result, picked);
  }
}
