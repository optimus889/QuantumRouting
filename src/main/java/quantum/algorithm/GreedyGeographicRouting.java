package quantum.algorithm;

import quantum.topo.Topo;

public final class GreedyGeographicRouting extends GreedyHopRouting {
  public GreedyGeographicRouting(Topo net, int k) {
    super(net, k);
  }

  @Override
  double score(int node, int dst) {
    return net.distance(node, dst);
  }
}
