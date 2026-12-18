package quantum.algorithm;

import static java.lang.Math.*;

import java.util.*;
import quantum.topo.*;

public class GreedyHopRouting extends AlgorithmBase {
  public GreedyHopRouting(Topo net, int k) {
    super(net, k, false);
  }

  double score(int node, int dst) {
    return hops(node, dst);
  }

  @Override
  void P4(List<Pair> requests) {
    swapAllocated("");
  }

  @Override
  void P2(List<Pair> requests) {
    boolean changed;
    do {
      changed = false;
      for (var pair : requests) {
        var r = greedy(pair);
        if (r != null) {
          net.reserve(r.nodes(), r.width());
          major.add(r);
          changed = true;
          break;
        }
      }
    } while (changed);
  }

  Route greedy(Pair p) {
    var path = new ArrayList<Integer>();
    int u = p.src();
    path.add(u);
    while (u != p.dst()) {
      double best = Double.POSITIVE_INFINITY;
      int next = -1;
      for (var e : net.adj.get(u).values()) {
        int v = e.other(u);
        if (e.free == 0 || net.memory[v] <= (v == p.dst() ? 1 : 2)) continue;
        double score = score(v, p.dst());
        if (score < best) {
          best = score;
          next = v;
        }
      }
      if (next < 0 || path.contains(next)) return null;
      path.add(next);
      u = next;
    }
    int w = net.width(path);
    return w > 0 ? new Route(path, w, 0) : null;
  }
}
