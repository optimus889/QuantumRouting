package utils;

import java.math.BigInteger;
import java.util.*;
import java.util.function.*;

public final class utils {
  private utils() {}

  public static double dynSearch(
      double lo, double hi, double target, DoubleUnaryOperator f, double precision) {
    return dynSearch(lo, hi, target, f, false, precision);
  }

  public static double dynSearch(
      double lo,
      double hi,
      double target,
      DoubleUnaryOperator f,
      boolean increasing,
      double precision) {
    double x = (lo + hi) / 2, step = x;
    for (int i = 0; i <= 100; i++) {
      require(i < 100);
      step /= 2;
      double y = f.applyAsDouble(x);
      if (Math.abs(y - target) < Math.abs(precision)) break;
      x += ((y > target) ^ increasing) ? step : -step;
    }
    return x;
  }

  public static void require(boolean condition) {
    if (!condition) System.err.println("failed requirement");
  }

  public static void require(BooleanSupplier test, String message, int level) {
    if (level >= 0 && !test.getAsBoolean()) System.err.println(message);
  }

  public static String format(double x, int digits) {
    return format(x, digits, 0);
  }

  public static String format(double x, int digits, int pad) {
    return String.format(Locale.ROOT, "%" + (pad + digits + 1) + "." + digits + "f", x);
  }

  public static String padTo(int x, int digits) {
    return digits < 1 ? Integer.toString(x) : String.format(Locale.ROOT, "%0" + digits + "d", x);
  }

  public static int pow(int x, int n) {
    int v = 1;
    for (int i = 0; i < n; i++) v *= x;
    return v;
  }

  public static List<Integer> digits(int value, int base) {
    return digits(value, base, 0);
  }

  public static List<Integer> digits(int value, int base, int pad) {
    if (base < 2) throw new IllegalArgumentException("base must be at least two");
    var result = new ArrayList<Integer>();
    for (long n = Math.abs((long) value); n != 0 || result.size() < pad; n /= base)
      result.add((int) (n % base));
    return result;
  }

  public static BigInteger factorial(int n) {
    return factorial(n, 1);
  }

  public static BigInteger factorial(int n, int until) {
    BigInteger v = BigInteger.ONE;
    for (int i = until + 1; i <= n; i++) v = v.multiply(BigInteger.valueOf(i));
    return v;
  }

  public static BigInteger P(int n, int r) {
    return factorial(n, n - r);
  }

  public static BigInteger C(int n, int r) {
    return P(n, r).divide(factorial(r));
  }

  public static double factorial_(int n) {
    return factorial_(n, 1);
  }

  public static double factorial_(int n, int until) {
    double v = 1;
    for (int i = until + 1; i <= n; i++) v *= i;
    return v;
  }

  public static double P_(int n, int r) {
    return factorial_(n, n - r);
  }

  public static double C_(int n, int r) {
    return P_(n, r) / factorial_(r);
  }

  public static <T> T pop(Set<T> items) {
    var i = items.iterator();
    T item = i.next();
    i.remove();
    return item;
  }

  public static <T> T removeUntil(List<T> items, Predicate<T> match) {
    while (!items.isEmpty()) {
      T item = items.removeFirst();
      if (match.test(item)) return item;
    }
    return null;
  }
}
