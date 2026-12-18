package quantum.topo;

import utils.Vectors;

public record Node(double x, double y, int memory) {
  public double distance(Node b) {
    return Vectors.distance(x, y, b.x, b.y);
  }

  public String label(Topo net, int id) {
    return "N#" + utils.utils.padTo(id, net.nodeDigits());
  }

  public String toFullString(Topo net, int id) {
    int d = net.distanceDigits();
    return label(net, id)
        + " ["
        + net.memory[id]
        + "/"
        + memory
        + "] @ ("
        + utils.utils.format(x, 2, d)
        + ", "
        + utils.utils.format(y, 2, d)
        + ")";
  }
}
