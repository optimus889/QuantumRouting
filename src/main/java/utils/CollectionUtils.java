package utils;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import java.util.stream.*;

public final class CollectionUtils {
  private CollectionUtils() {}

  public static List<Integer> shuffledIndices(int n, Random rng) {
    var indices = IntStream.range(0, n).boxed().collect(Collectors.toCollection(ArrayList::new));
    Collections.shuffle(indices, rng);
    return indices;
  }

  /** Kotlin toHashSet sizes its backing map from the collection size. */
  public static <T> HashSet<T> hashSet(Collection<T> items) {
    int n = items.size();
    var set = new HashSet<T>(n < 3 ? n + 1 : (int) (n / .75f + 1));
    set.addAll(items);
    return set;
  }

  public static <T, R> List<R> pmap(List<T> values, Function<T, R> function) {
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var tasks =
          values.stream()
              .map(v -> CompletableFuture.supplyAsync(() -> function.apply(v), pool))
              .toList();
      return tasks.stream().map(CompletableFuture::join).toList();
    }
  }

  public static boolean isRange(List<Integer> items) {
    for (int i = 1; i < items.size(); i++) if (items.get(i) != items.get(i - 1) + 1) return false;
    return true;
  }

  public static <T> Tuple2<T, T> toPair(List<T> values) {
    return new Tuple2<>(values.get(0), values.get(1));
  }

  public static <A, B> List<Tuple2<A, B>> times(List<A> a, List<B> b) {
    var out = new ArrayList<Tuple2<A, B>>();
    for (A x : a) for (B y : b) out.add(new Tuple2<>(x, y));
    return out;
  }

  public static <T> T otherThan(Tuple2<T, T> pair, T value) {
    if (Objects.equals(pair.first, value)) return pair.second;
    if (Objects.equals(pair.second, value)) return pair.first;
    throw new IllegalArgumentException("Neither");
  }

  public static final class ReducibleLazyEvaluation<K, V> {
    private final Map<K, V> cache = new HashMap<>();
    private final Function<K, V> initializer;
    private final UnaryOperator<K> pre;
    private final BiFunction<K, V, V> post;

    public ReducibleLazyEvaluation(Function<K, V> initializer) {
      this(initializer, k -> k, (k, v) -> v);
    }

    public ReducibleLazyEvaluation(
        Function<K, V> initializer, UnaryOperator<K> pre, BiFunction<K, V, V> post) {
      this.initializer = initializer;
      this.pre = pre;
      this.post = post;
    }

    public V get(K key) {
      V value = cache.get(pre.apply(key));
      if (value != null) return value;
      value = initializer.apply(key);
      cache.put(key, value);
      return post.apply(key, value);
    }

    public void clear() {
      cache.clear();
    }
  }

  public static <T> List<List<T>> combinations(Collection<T> values) {
    return combinations(values, 2);
  }

  public static <T> List<List<T>> combinations(Collection<T> values, int size) {
    var result = new ArrayList<List<T>>();
    if (size >= 0 && size <= values.size())
      combine(new ArrayList<>(values), 0, size, new ArrayList<>(), result);
    return result;
  }

  private static <T> void combine(
      List<T> values, int from, int remaining, List<T> prefix, List<List<T>> out) {
    if (remaining == 0) {
      out.add(new ArrayList<>(prefix));
      return;
    }
    for (int i = from; i <= values.size() - remaining; i++) {
      prefix.add(values.get(i));
      combine(values, i + 1, remaining - 1, prefix, out);
      prefix.removeLast();
    }
  }

  public static <T> List<List<T>> permutations(List<T> values) {
    var out = new ArrayList<List<T>>();
    permute(new ArrayList<>(values), 0, out);
    return out;
  }

  private static <T> void permute(List<T> values, int from, List<List<T>> out) {
    if (from == values.size() - 1) {
      out.add(new ArrayList<>(values));
      return;
    }
    for (int i = from; i < values.size(); i++) {
      Collections.swap(values, from, i);
      permute(values, from + 1, out);
      Collections.swap(values, from, i);
    }
  }

  public static <T> List<List<T>> arrangements(List<T> values) {
    return arrangements(values, 2);
  }

  public static <T> List<List<T>> arrangements(List<T> values, int size) {
    return combinations(values, size).stream().flatMap(v -> permutations(v).stream()).toList();
  }

  public record Tuple1<A>(A first) {}

  public record Tuple2<A, B>(A first, B second) {
    public boolean contains(Object v) {
      return Objects.equals(first, v) || Objects.equals(second, v);
    }

    public <C> Tuple3<A, B, C> also(C c) {
      return new Tuple3<>(first, second, c);
    }
  }

  public record Tuple3<A, B, C>(A first, B second, C third) {}

  public record Tuple4<A, B, C, D>(A first, B second, C third, D fourth) {}

  public record Tuple5<A, B, C, D, E>(A first, B second, C third, D fourth, E fifth) {}

  public record Tuple6<A, B, C, D, E, F>(A first, B second, C third, D fourth, E fifth, F sixth) {}

  public record Tuple7<A, B, C, D, E, F, G>(
      A first, B second, C third, D fourth, E fifth, F sixth, G seventh) {}
}
