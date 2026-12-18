package quantum.topo;

import static java.lang.Math.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;
import java.util.stream.Collectors;
import utils.DisjointSet;
import utils.utils;

/** Per-worker physical state. A failed swap consumes both local link ends. */
public final class Topo {
  /** Immutable geometry shared between algorithms. Parallel channels are counted separately. */
  public record Geometry(List<Node> nodes, List<Span> spans) {
    public record Span(int u, int v, int channels) {}

    public static Geometry generate(int n, int degree, Random rng) {
      double spacing = sqrt(10000.0 / n);
      var points = new ArrayList<Node>();
      while (points.size() < n) {

        var p = new Node(100 * rng.nextDouble(), 100 * rng.nextDouble(), 0);
        if (points.stream().allMatch(t -> p.distance(t) > spacing / 1.2)) points.add(p);
      }
      points.sort(Comparator.comparingDouble(p -> p.x() + 1000000 * (int) (p.y() * 10 / 100)));
      var near = new ArrayList<Span>();
      for (int u = 0; u < n; u++)
        for (int v = u + 1; v < n; v++)
          if (points.get(u).distance(points.get(v)) < 2 * spacing) near.add(new Span(u, v, 0));
      var edges = new ArrayList<Span>();
      double beta = 10, step = 10;
      for (int trial = 0; trial <= 100; trial++) {
        edges.clear();
        for (var e : near) {
          double least = 1;
          for (int i = 0; i < 50; i++) least = min(least, rng.nextDouble());
          if (least < pow(E, -beta * points.get(e.u).distance(points.get(e.v)))) edges.add(e);
        }
        double avg = 2.0 * edges.size() / n;
        if (abs(avg - degree) < 0.2) break;
        step /= 2;
        beta += avg > degree ? step : -step;
      }
      var group = new DisjointSet(n);
      for (var e : edges) group.merge(e.u, e.v);
      var components = new LinkedHashMap<Integer, List<Integer>>();
      for (int i = 0; i < n; i++)
        components.computeIfAbsent(group.getRepresentative(i), x -> new ArrayList<>()).add(i);
      var ordered = new ArrayList<>(components.values());
      ordered.sort(Comparator.comparingInt((List<Integer> part) -> part.size()).reversed());
      var largest = ordered.getFirst();
      for (var part : ordered)
        if (part != largest) {
          Collections.shuffle(part, rng);
          for (int u : part.subList(0, min(3, part.size()))) {
            int v =
                Collections.min(
                    largest,
                    Comparator.comparingDouble(i -> points.get(u).distance(points.get(i))));
            edges.add(new Span(min(u, v), max(u, v), 0));
          }
        }
      var counts = new LinkedHashMap<Integer, Integer>();
      for (var e : edges) {
        counts.merge(e.u, 1, Integer::sum);
        counts.merge(e.v, 1, Integer::sum);
      }
      counts.forEach(
          (u, count) -> {
            var order = new ArrayList<Integer>();
            for (int i = 0; i < n; i++) if (i != u) order.add(i);
            order.sort(Comparator.comparingDouble(i -> points.get(u).distance(points.get(i))));
            for (int v : order.subList(0, max(0, min(n - 1, 5 - count / 2))))
              edges.add(new Span(min(u, v), max(u, v), 0));
          });
      points.replaceAll(p -> new Node(p.x(), p.y(), (int) (10 + 5 * rng.nextDouble())));
      edges.replaceAll(e -> new Span(e.u, e.v, (int) (3 + 5 * rng.nextDouble())));
      return new Geometry(List.copyOf(points), List.copyOf(edges));
    }

    public int channelCount() {
      return spans.stream().mapToInt(Span::channels).sum();
    }

    public double averageP(double alpha) {
      double sum = 0;
      int count = 0;
      for (var span : spans) {
        double p = pow(E, -alpha * nodes.get(span.u).distance(nodes.get(span.v)));
        for (int i = 0; i < span.channels; i++) {
          sum += p;
          count++;
        }
      }
      return sum / count;
    }

    public double attenuation(double p) {
      return utils.dynSearch(1e-10, 1, p, this::averageP, .001);
    }
  }

  public static final class Edge {
    public final int a, b;
    public final double length, p;
    public final List<Link> links = new ArrayList<>();
    public int free;

    Edge(int a, int b, double length, double alpha) {
      this.a = a;
      this.b = b;
      this.length = length;
      p = pow(E, -alpha * length);
    }

    public boolean contains(int i) {
      return i == a || i == b;
    }

    public List<Integer> toList() {
      return List.of(a, b);
    }

    public int other(int i) {
      if (!contains(i)) throw new IllegalArgumentException("Neither endpoint");
      return i == a ? b : a;
    }

    public Link find(Predicate<Link> matches) {
      for (var c : links) if (matches.test(c)) return c;
      return null;
    }

    // Kotlin Edge equality is undirected; hash bucket order affects ties.
    @Override
    public int hashCode() {
      return a ^ b;
    }

    @Override
    public boolean equals(Object o) {
      return o instanceof Edge e && ((a == e.a && b == e.b) || (a == e.b && b == e.a));
    }

    public Edge oriented(int from) {
      return from == a ? this : new Edge(this);
    }

    private Edge(Edge reverse) {
      a = reverse.b;
      b = reverse.a;
      length = reverse.length;
      p = reverse.p;
    }
  }

  public static final int HOP_LIMIT = 15;
  public final Geometry topology;
  public int k = 3;
  private RouteStorage storage;
  private final Map<Long, Integer> hopCache = new HashMap<>();

  private record Spec(Geometry geometry, double alpha, double q, int k) {}

  private static Spec parse(String text) {
    var lines =
        text.lines()
            .map(line -> line.split("//", 2)[0].trim())
            .filter(line -> !line.isEmpty())
            .iterator();
    int n = Integer.parseInt(lines.next());
    double alpha = Double.parseDouble(lines.next()), q = Double.parseDouble(lines.next());
    int k = Integer.parseInt(lines.next());
    var nodes = new ArrayList<Node>();
    var spans = new ArrayList<Geometry.Span>();
    for (int i = 0; i < n; i++) {
      String[] f = lines.next().split("\\s+");
      nodes.add(
          new Node(
              Double.parseDouble(f[1]), Double.parseDouble(f[2]), (int) Double.parseDouble(f[0])));
    }
    while (lines.hasNext()) {
      String[] f = lines.next().split("\\s+");
      int a = Integer.parseInt(f[0]), b = Integer.parseInt(f[1]), width = Integer.parseInt(f[2]);
      if (a == b || min(a, b) < 0 || max(a, b) >= n || width < 0)
        throw new IllegalArgumentException("Invalid span");
      if (width > 0) spans.add(new Geometry.Span(min(a, b), max(a, b), width));
    }
    return new Spec(new Geometry(List.copyOf(nodes), List.copyOf(spans)), alpha, q, k);
  }

  public Topo(String text) {
    this(text, new Random(19900111L));
  }

  public Topo(String text, Random rng) {
    this(parse(text), rng);
  }

  private Topo(Spec spec, Random rng) {
    this(spec.geometry, spec.alpha, spec.q, false, rng);
    k = spec.k;
  }

  public Topo(Topo other) {
    this(other.toConfig(), other.random);
    storage = other.storage;
  }

  public static Topo generate(int n, double q, int k, double alpha, int degree, Random random) {
    var topo = new Topo(Geometry.generate(n, degree, random), alpha, q, false, random);
    topo.k = k;
    return topo;
  }

  public void useRoutes(RouteStorage storage) {
    this.storage = storage;
  }

  public String toConfig() {
    return config(k);
  }

  @Override
  public String toString() {
    return toConfig();
  }

  public String toFullString() {
    var text = new StringJoiner("\n");
    text.add("" + memory.length).add("" + alpha).add("" + q).add("" + k);
    for (int i = 0; i < memory.length; i++) {
      var n = topology.nodes.get(i);
      text.add(memory[i] + "/" + n.memory() + " " + n.x() + " " + n.y());
    }
    for (var e : edges)
      text.add(e.a + " " + e.b + " " + (e.links.size() - e.free) + "/" + e.links.size());
    return text.toString();
  }

  public int nodeDigits() {
    return (int) ceil(log10(memory.length));
  }

  public int linkDigits() {
    return (int) ceil(log10(links.size()));
  }

  public int distanceDigits() {
    double largest = 0;
    for (var n : topology.nodes) largest = max(largest, max(abs(n.x()), abs(n.y())));
    for (var e : edges) largest = max(largest, e.length);
    return (int) ceil(log10(max(1, largest)));
  }

  public double internalLength() {
    return log(1 / q) / alpha;
  }

  public Set<Integer> neighbors(int node) {
    return Collections.unmodifiableSet(adj.get(node).keySet());
  }

  public List<Link> linksBetween(int a, int b) {
    var e = edge(a, b);
    return e == null ? List.of() : Collections.unmodifiableList(e.links);
  }

  public List<Link> linksBetween(Edge e) {
    return linksBetween(e.a, e.b);
  }

  public void clearOnlyPhase4() {
    for (var c : links) c.atA = c.atB = null;
  }

  public boolean isClean() {
    for (var c : links) if (c.ready || c.reserved || c.swapped()) return false;
    for (int i = 0; i < memory.length; i++)
      if (memory[i] != topology.nodes.get(i).memory()) return false;
    return true;
  }

  public int widthPhase4(List<Integer> path) {
    int width = Integer.MAX_VALUE;
    for (int i = 1; i < path.size(); i++) {
      int available = 0;
      for (var c : linksBetween(path.get(i - 1), path.get(i)))
        if (c.ready && !c.swapped()) available++;
      width = min(width, available);
    }
    return width;
  }

  public final double q, alpha;
  public final Random random;
  public final List<Map<Integer, Edge>> adj = new ArrayList<>();
  public final List<Edge> edges = new ArrayList<>();
  public final int[] memory;

  public final List<Link> links = new ArrayList<>();

  public Topo(Geometry t, double alpha, double q, boolean single, Random random) {
    this(t, alpha, q, single, random, 0);
  }

  public Topo(Geometry t, double alpha, double q, boolean single, Random random, int firstId) {
    this.topology = t;
    this.alpha = alpha;
    this.q = q;
    this.random = random;
    memory = new int[t.nodes().size()];
    for (int i = 0; i < memory.length; i++) adj.add(new LinkedHashMap<>());
    for (var s : t.spans()) {
      int u = s.u(), v = s.v();
      var e = adj.get(u).get(v);
      if (e == null) {
        e = new Edge(u, v, distance(u, v), alpha);
        edges.add(e);
        adj.get(u).put(v, e);
        adj.get(v).put(u, e);
      }
      e.free = single ? 1 : e.free + s.channels();
    }
    // Topo.toConfig groups repeated parallel spans before the solver takes a copy.
    for (var edge : edges) {
      int count = edge.free;
      for (int i = 0; i < count; i++) {
        var c = new Link(edge.a, edge.b, firstId + links.size(), this, edge);
        edge.links.add(c);
        links.add(c);
      }
    }
    reset();
  }

  public void reset() {
    for (int i = 0; i < memory.length; i++) memory[i] = topology.nodes().get(i).memory();
    for (var e : edges) {
      e.free = e.links.size();
      for (var c : e.links) {
        c.reserved = c.ready = c.used = false;
        c.atA = c.atB = null;
      }
    }
  }

  public double distance(int a, int b) {
    return topology.nodes().get(a).distance(topology.nodes().get(b));
  }

  public Edge edge(int u, int v) {
    return adj.get(u).get(v);
  }

  public int width(List<Integer> path) {
    int w = min(memory[path.getFirst()], memory[path.getLast()]);
    for (int i = 1; i < path.size(); i++) {
      w = min(w, edge(path.get(i - 1), path.get(i)).free);
      if (i < path.size() - 1) w = min(w, memory[path.get(i)] / 2);
    }
    return w;
  }

  public void reserve(Edge e, int count) {
    if (count < 0 || count > min(e.free, min(memory[e.a], memory[e.b])))
      throw new IllegalStateException("Insufficient qubits");
    for (var link : e.links) {
      if (count == 0) break;
      if (!link.reserved) {
        link.assignQubits();
        count--;
      }
    }
  }

  public void reserve(List<Integer> path, int width) {
    if (width <= 0 || width > width(path)) throw new IllegalArgumentException("Invalid width");
    for (int i = 1; i < path.size(); i++) reserve(edge(path.get(i - 1), path.get(i)), width);
  }

  public void entangle() {
    for (var e : edges) for (var c : e.links) c.tryEntanglement();
  }

  public boolean swap(int u, Link left, Link right) {
    boolean ok = random.nextDouble() <= q;
    // Self-reference marks a failed Bell measurement.
    left.connect(u, ok ? right : left);
    right.connect(u, ok ? left : right);
    return ok;
  }

  public List<List<Integer>> getEstablishedEntanglements(int src, int dst) {
    var results = new ArrayList<List<Integer>>();
    trace(src, dst, results);
    Collections.reverse(results); // Kotlin expands outgoing links with a stack.
    return results;
  }

  public int established(int src, int dst) {
    return trace(src, dst, null);
  }

  private int trace(int src, int dst, List<List<Integer>> results) {
    int count = 0;
    for (var edge : adj.get(src).values())
      for (var first : edge.links) {
        if (!first.ready || first.next(src) != null) continue;
        List<Integer> path = results == null ? null : new ArrayList<>();
        if (path != null) path.add(src);
        int u = src;
        Link c = first;
        while (true) {
          u = c.other(u);
          if (path != null) path.add(u);
          var next = c.next(u);
          if (u == dst) {
            if (path != null) results.add(path);
            count++;
            break;
          }
          if (next == null) {
            break;
          }
          if (next == c) break;
          c = next;
        }
      }
    return count;
  }

  public List<Edge> pathEdges(List<Integer> path) {
    var result = new ArrayList<Edge>();
    for (int i = 1; i < path.size(); i++)
      result.add(edge(path.get(i - 1), path.get(i)).oriented(path.get(i - 1)));
    return result;
  }

  public Set<Integer> kHopNeighbors(int root) {
    return kHopNeighbors(root, k);
  }

  public Set<Integer> kHopNeighbors(int root, int radius) {
    boolean[] seen = new boolean[memory.length];
    if (radius > k) Arrays.fill(seen, true);
    else {
      seen[root] = true;
      visit(root, radius + 1, seen, null);
    }
    var nodes = new HashSet<Integer>();
    for (int i = 0; i < seen.length; i++) if (seen[i]) nodes.add(i);
    return nodes;
  }

  public Set<Link> kHopNeighborLinks(int root) {
    return neighborhood(root, k);
  }

  public Set<Link> neighborhood(int root, int k) {
    var result = new HashSet<Link>();
    boolean[] seen = new boolean[memory.length];
    seen[root] = true;
    visit(root, k + 1, seen, result);
    return result;
  }

  // Snapshot the unregistered neighbors before descending, as in kHopNeighborLinks.
  private void visit(int u, int remaining, boolean[] seen, Set<Link> result) {
    var children = new ArrayList<Integer>();
    for (var e : adj.get(u).values()) {
      if (result != null) result.addAll(e.links);
      int v = e.other(u);
      if (remaining > 0 && !seen[v]) children.add(v);
    }
    for (int v : children) {
      seen[v] = true;
      visit(v, remaining - 1, seen, result);
    }
  }

  public String config(int k) {
    var text = new StringJoiner("\n");
    text.add("" + memory.length).add("" + alpha).add("" + q).add("" + k);
    for (var n : topology.nodes()) text.add(n.memory() + " " + n.x() + " " + n.y());
    for (var e : edges) text.add(e.a + " " + e.b + " " + e.links.size());
    return text.toString();
  }

  private static String range(String label, double[] values, boolean integer) {
    Arrays.sort(values);
    double sum = 0;
    for (double v : values) sum += v;
    String hi =
        integer
            ? Integer.toString((int) values[values.length - 1])
            : String.format(Locale.ROOT, "%.2f", values[values.length - 1]);
    String lo =
        integer ? Integer.toString((int) values[0]) : String.format(Locale.ROOT, "%.2f", values[0]);
    return String.format(
        Locale.ROOT,
        "%-35s(Max, Avg, Min): %s\t%.2f\t%s%n",
        label,
        integer ? hi + "   " : hi,
        sum / values.length,
        lo);
  }

  public String statistics() {
    return "Topology:\n"
        + memory.length
        + " nodes, "
        + links.size()
        + " links         alpha: "
        + alpha
        + "  q: "
        + q
        + "\n"
        + range(
            "#links     per node",
            adj.stream()
                .mapToDouble(m -> m.values().stream().mapToInt(e -> e.links.size()).sum())
                .toArray(),
            true)
        + range(
            "#qubits    per node",
            topology.nodes.stream().mapToDouble(Node::memory).toArray(),
            true)
        + range("#neighbors per node", adj.stream().mapToDouble(Map::size).toArray(), true)
        + range(
            "length of links       (km)",
            links.stream().mapToDouble(c -> edge(c.a, c.b).length).toArray(),
            false)
        + range(
            "P(entanglement succeed for a link)",
            links.stream().mapToDouble(c -> edge(c.a, c.b).p).toArray(),
            false);
  }

  public Topo singleLink() {
    var copy =
        new Topo(topology, alpha, q, true, random, links.isEmpty() ? 0 : links.getLast().id + 1);
    copy.k = k;
    copy.storage = storage;
    return copy;
  }

  // Preserve the binomial recurrence and summation order of Topo.e.
  public double expectedYield(double[] old, double p, int hops) {
    int w = old.length - 1;
    double[] mass = new double[w + 1];
    double total = 0;
    for (int i = 0; i <= w; i++) {
      mass[i] = utils.C_(w, i) * pow(p, i) * pow(1 - p, w - i);
      total += old[i];
    }
    if (total == 0) System.arraycopy(mass, 0, old, 0, mass.length);
    else
      for (int i = 0; i <= w; i++) {
        double tail = 0, oldTail = 0;
        for (int j = i + 1; j <= w; j++) {
          tail += mass[j];
          oldTail += old[j];
        }
        old[i] = old[i] * (tail + mass[i]) + mass[i] * oldTail;
      }
    double sum = 0;
    double probability = old[0];
    for (int i = 1; i <= w; i++) {
      sum += i * old[i];
      probability += old[i];
    }
    utils.require(abs(probability - 1) < .0001);
    return sum * pow(q, hops - 1);
  }

  public double e(List<Integer> path, int width, double[] previous) {
    if (previous.length != width + 1)
      throw new IllegalArgumentException("Expected width + 1 probabilities");
    int start = Arrays.stream(previous).allMatch(x -> x == 0) ? 1 : path.size() - 1;
    double result = 0;
    for (int i = start; i < path.size(); i++)
      result = expectedYield(previous, pow(E, -alpha * distance(path.get(i - 1), path.get(i))), i);
    return result;
  }

  public double inferredE(List<Integer> path, int width, int dst, double[] probabilities) {
    if (probabilities.length != width + 1)
      throw new IllegalArgumentException("Expected width + 1 probabilities");
    double[] state = probabilities.clone();
    if (Arrays.stream(state).allMatch(v -> v == 0)) return 0;
    int hops = path.size() - 1;
    double p = pow(E, -alpha * distance(path.getLast(), dst) / (HOP_LIMIT - hops));
    for (int i = hops; i < HOP_LIMIT; i++) expectedYield(state, p, i + 1);
    double total = 0;
    for (int i = 1; i <= width; i++) total += i * state[i];
    return total * pow(q, HOP_LIMIT - 1);
  }

  public record PathResult(double cost, List<Integer> nodes) {}

  public PathResult shortestPath(Collection<Edge> edges, int src, int dst) {
    return shortestPath(edges, src, dst, edge -> edge.length + internalLength());
  }

  // Preserve the original insertion order: all forward edges, then all reverse edges.
  public PathResult shortestPath(
      Collection<Edge> edges, int src, int dst, ToDoubleFunction<Edge> metric) {
    var neighbors = new ArrayList<List<Edge>>();
    for (int i = 0; i < memory.length; i++) neighbors.add(new ArrayList<>());
    for (var e : edges) neighbors.get(e.a).add(e);
    for (var e : edges) neighbors.get(e.b).add(e);
    var previous = new int[memory.length];
    Arrays.fill(previous, -2);
    var distance = new double[memory.length];
    Arrays.fill(distance, Double.POSITIVE_INFINITY);
    record Step(int node, int parent) {}
    var queue = new PriorityQueue<Step>(Comparator.comparingDouble(s -> distance[s.node]));
    distance[src] = 0;
    queue.add(new Step(src, -1));
    while (!queue.isEmpty()) {
      var step = queue.remove();
      int u = step.node;
      if (previous[u] != -2) continue;
      previous[u] = step.parent;
      if (u == dst) {
        var path = new LinkedList<Integer>();
        for (int i = u; i != -1; i = previous[i]) path.addFirst(i);
        return new PathResult(distance[u], List.copyOf(path));
      }
      for (var e : neighbors.get(u)) {
        int v = e.other(u);
        double cost = distance[u] + metric.applyAsDouble(e);
        if (cost < distance[v]) {
          distance[v] = cost;
          queue.add(new Step(v, u));
        }
      }
    }
    return new PathResult(Double.MAX_VALUE, List.of());
  }

  public int hopsAway(int from, int to) {
    long key = ((long) min(from, to) << 32) | max(from, to);
    return hopCache.computeIfAbsent(
        key, ignore -> shortestPath(edges, from, to, e -> 1).nodes.size() - 1);
  }

  public List<Integer> applyCycle(List<Integer> path, List<Integer> cycle) {
    var loop = new ArrayList<>(cycle);
    loop.add(cycle.getFirst());
    var graph = new LinkedHashSet<>(pathEdges(path));
    for (var e : new LinkedHashSet<>(pathEdges(loop))) if (!graph.remove(e)) graph.add(e);
    return shortestPath(graph, path.getFirst(), path.getLast(), e -> 1).nodes();
  }

  /** Optional exhaustive route and cycle queries share the original on-disk cache. */
  public static final class RouteStorage {
    private final Path file;
    private final Map<String, List<List<Integer>>> entries = new LinkedHashMap<>();

    public RouteStorage(Path file) throws IOException {
      this.file = file;
      Files.createDirectories(file.toAbsolutePath().getParent());
      if (Files.notExists(file)) Files.createFile(file);
      try (var input = Files.newBufferedReader(file)) {
        for (String line; (line = input.readLine()) != null; ) {
          if (line.isBlank()) continue;
          var parts = line.trim().split("\\s+");
          entries
              .computeIfAbsent(parts[0], x -> new ArrayList<>())
              .add(Arrays.stream(parts).skip(1).map(Integer::valueOf).toList());
        }
      }
    }

    public synchronized void save() throws IOException {
      var temp = Files.createTempFile(file.toAbsolutePath().getParent(), "routes-", ".tmp");
      try (var out = Files.newBufferedWriter(temp)) {
        for (var entry : entries.entrySet())
          for (var path : entry.getValue()) {
            out.write(entry.getKey());
            for (int i : path) out.write(" " + i);
            out.newLine();
          }
      }
      Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
    }
  }

  private RouteStorage storage() throws IOException {
    if (storage == null) storage = new RouteStorage(Path.of("dist", "route_storage.txt"));
    return storage;
  }

  private String cacheId() {
    String description =
        edges.stream()
            .map(
                e ->
                    "Edge(n1="
                        + topology.nodes.get(e.a).label(this, e.a)
                        + ", n2="
                        + topology.nodes.get(e.b).label(this, e.b)
                        + ")")
            .collect(Collectors.joining("\n"));
    try {
      return Base64.getEncoder()
          .encodeToString(
              MessageDigest.getInstance("SHA-256")
                  .digest(description.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException impossible) {
      throw new AssertionError(impossible);
    }
  }

  public List<List<Integer>> getAllRoutes(int a, int b) throws IOException {
    int src = min(a, b), dst = max(a, b);
    var cache = storage();
    synchronized (cache) {
      String key = cacheId() + "-" + src + "-" + dst;
      var routes = cache.entries.computeIfAbsent(key, x -> new ArrayList<>());
      if (routes.isEmpty()) {
        int radius = (HOP_LIMIT + 1) / 2;
        var range = kHopNeighbors(src, radius);
        range.addAll(kHopNeighbors(dst, radius));
        var remaining = new HashSet<>(neighbors(dst));
        remaining.remove(src);
        collectPaths(new ArrayList<>(List.of(src)), dst, range, remaining, routes);
        routes.sort(
            Comparator.comparingDouble(
                    (List<Integer> p) -> {
                      int w = width(p);
                      return e(p, w, new double[w + 1]);
                    })
                .reversed());
      }
      return List.copyOf(routes);
    }
  }

  private void collectPaths(
      List<Integer> path,
      int dst,
      Set<Integer> range,
      Set<Integer> remaining,
      List<List<Integer>> routes) {
    if (path.getLast() == dst) {
      routes.add(List.copyOf(path));
      return;
    }
    if (path.size() > HOP_LIMIT || remaining.isEmpty()) return;
    for (int v : neighbors(path.getLast()))
      if (range.contains(v) && !path.contains(v)) {
        path.add(v);
        boolean removed = remaining.remove(v);
        collectPaths(path, dst, range, remaining, routes);
        if (removed) remaining.add(v);
        path.removeLast();
      }
  }

  public void buildAllRoutes() throws IOException {
    for (int i = 0; i < memory.length; i++)
      for (int j = i + 1; j < memory.length; j++) getAllRoutes(i, j);
    saveRoutes();
  }

  public void saveRoutes() throws IOException {
    storage().save();
  }

  public List<List<Integer>> getAllElementCycles() throws IOException {
    var cache = storage();
    synchronized (cache) {
      var result = cache.entries.computeIfAbsent(cacheId(), x -> new ArrayList<>());
      if (result.isEmpty()) {
        var cycles = new HashSet<List<Integer>>();
        for (int i = 0; i < memory.length; i++) collectCycles(new ArrayList<>(List.of(i)), cycles);
        result.addAll(cycles);
        cache.save();
      }
      return List.copyOf(result);
    }
  }

  private void collectCycles(List<Integer> path, Set<List<Integer>> result) {
    int first = path.getFirst(), last = path.getLast();
    var adjacent = neighbors(last);
    if (path.size() >= 3) {
      for (int i = 1; i < path.size() - 2; i++) if (adjacent.contains(path.get(i))) return;
      if (adjacent.contains(first)) {
        result.add(List.copyOf(path));
        return;
      }
    }
    if (path.size() == 10) return;
    // Start at the minimum vertex, keeping both traversal directions.
    for (int v : adjacent)
      if (v > first && !path.contains(v)) {
        path.add(v);
        collectCycles(path, result);
        path.removeLast();
      }
  }
}
