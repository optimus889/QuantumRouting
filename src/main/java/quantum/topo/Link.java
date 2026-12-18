package quantum.topo;

public final class Link {
  public final int a, b, id;

  @Override
  public int hashCode() {
    return id;
  }

  public boolean swapped() {
    return atA != null || atB != null;
  }

  public boolean reserved, ready, used;
  public Link atA, atB;

  private final Topo net;
  private final Topo.Edge edge;

  public Link(int a, int b, int id) {
    this(a, b, id, null, null);
  }

  Link(int a, int b, int id, Topo net, Topo.Edge edge) {
    this.net = net;
    this.edge = edge;
    this.id = id;
    this.a = a;
    this.b = b;
  }

  public int other(int u) {
    if (!contains(u)) throw new IllegalArgumentException("No such node");
    return u == a ? b : a;
  }

  public Link next(int u) {
    return u == a ? atA : atB;
  }

  public void connect(int u, Link c) {
    if (next(u) != null || !ready) throw new IllegalStateException("Invalid swap");
    if (u == a) atA = c;
    else atB = c;
  }

  @Override
  public boolean equals(Object obj) {
    return obj instanceof Link c && id == c.id;
  }

  public boolean contains(int u) {
    return u == a || u == b;
  }

  public boolean swappedAt(int u) {
    return contains(u) && next(u) != null;
  }

  public boolean swappedAtTheOtherEndOf(int u) {
    return contains(u) && swappedAt(other(u));
  }

  public boolean notSwapped() {
    return !swapped();
  }

  public boolean assignable() {
    return !reserved && net.memory[a] > 0 && net.memory[b] > 0;
  }

  public void assignQubits() {
    if (reserved) return;
    if (!assignable()) throw new IllegalStateException("Insufficient qubits");
    reserved = true;
    edge.free--;
    net.memory[a]--;
    net.memory[b]--;
  }

  public void utilize() {
    used = true;
  }

  public boolean tryEntanglement() {
    ready = reserved && net.random.nextDouble() <= edge.p;
    return ready;
  }

  public void clearEntanglement() {
    if (reserved) {
      net.memory[a]++;
      net.memory[b]++;
      edge.free++;
    }
    reserved = ready = used = false;
  }

  @Override
  public String toString() {
    if (net == null) return "L#" + id;
    return "L#"
        + utils.utils.padTo(id, net.linkDigits())
        + (ready ? " ✓ " : " ✗ ")
        + (reserved ? "[" : "(")
        + utils.utils.padTo(a, net.nodeDigits())
        + ","
        + utils.utils.padTo(b, net.nodeDigits())
        + (reserved ? "] " : ") ")
        + utils.utils.format(edge.length, 2, net.distanceDigits())
        + "km";
  }
}
