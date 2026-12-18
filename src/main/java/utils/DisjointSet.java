package utils;

import java.util.stream.IntStream;

public final class DisjointSet {
  private final int[] parent;

  public DisjointSet(int size) {
    parent = IntStream.range(0, size).toArray();
  }

  public int getRepresentative(int i) {
    int root = i;
    while (parent[root] != root) root = parent[root];
    while (i != root) {
      int next = parent[i];
      parent[i] = root;
      i = next;
    }
    return root;
  }

  public boolean sameDivision(int i, int j) {
    return getRepresentative(i) == getRepresentative(j);
  }

  public void merge(int i, int j) {
    if (!sameDivision(i, j)) parent[getRepresentative(j)] = getRepresentative(i);
  }
}
