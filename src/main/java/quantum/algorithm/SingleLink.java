package quantum.algorithm;

import quantum.topo.Topo;

/** SLMP allocates at most one physical channel per undirected edge. */
public final class SingleLink extends OnlineAlgorithm {
  public SingleLink(Topo net, int k, boolean recovery) {
    super(net.singleLink(), k, recovery);
  }
}
