package utils;

/*
 * Copyright 2010-2017 JetBrains s.r.o.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import java.util.*;

public final class Vectors {
  private Vectors() {}

  public static double distance(double x1, double y1, double x2, double y2) {
    return Math.sqrt((x1 - x2) * (x1 - x2) + (y1 - y2) * (y1 - y2));
  }

  public static double dot(List<Double> x, List<Double> y) {
    double sum = 0;
    for (int i = Math.min(x.size(), y.size()) - 1; i >= 0; i--) sum += x.get(i) * y.get(i);
    return sum;
  }

  public static double times(double[] x, double[] y) {
    double sum = 0;
    for (int i = 0; i < Math.min(x.length, y.length); i++) sum += x[i] * y[i];
    return sum;
  }

  public static double[] times(double scale, double[] x) {
    return times(x, scale);
  }

  public static double[] times(double[] x, double scale) {
    var r = x.clone();
    for (int i = 0; i < r.length; i++) r[i] *= scale;
    return r;
  }

  public static double[] div(double[] x, double scale) {
    return times(x, 1 / scale);
  }

  public static double[] plus(double[] x, double[] y) {
    var r = Arrays.copyOf(x, Math.min(x.length, y.length));
    plusAssign(r, y);
    return r;
  }

  public static void plusAssign(double[] x, double[] y) {
    for (int i = 0; i < x.length; i++) x[i] += y[i];
  }

  public static double[] unaryMinus(double[] x) {
    return times(x, -1);
  }

  public static double[] minus(double[] x, double[] y) {
    return plus(x, unaryMinus(y));
  }

  public static double unaryPlus(double[] x) {
    return Math.sqrt(times(x, x));
  }

  public static double[] normalize(double[] x) {
    return div(x, unaryPlus(x));
  }

  public static double cos(double[] x, double[] y) {
    return times(x, y) / (unaryPlus(x) * unaryPlus(y));
  }

  public static boolean outOf(double[] x, double[] bounds) {
    for (int i = 0; i < x.length; i++)
      if (x[i] < bounds[2 * i] || x[i] > bounds[2 * i + 1]) return true;
    return false;
  }

  public static double[] crossProduct(double[] a, double[] b) {
    return new double[] {
      a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]
    };
  }

  public static double[] rotate(double[] x, double angle, double[] axis) {
    return rotate(
        x, angle, new double[] {axis[0], axis[1], 1}, new double[] {axis[0], axis[1], x[2]});
  }

  public static double[] rotate(double[] x, double angle, double[] axis, double[] base) {
    var a = minus(x, base);
    var b = normalize(axis);
    var normal = times(b, times(a, b));
    var rotated =
        plus(times(minus(a, normal), Math.cos(angle)), times(crossProduct(b, a), Math.sin(angle)));
    var result = plus(plus(base, normal), rotated);
    System.arraycopy(result, 0, x, 0, x.length);
    return x;
  }

  public record Vector2(double x, double y) {
    public void copyCoordinatesTo(List<Double> out) {
      out.add(x);
      out.add(y);
    }

    public static final Vector2 Zero = new Vector2(0, 0);

    public double length() {
      return Math.sqrt(x * x + y * y);
    }

    public Vector2 normalized() {
      return div(length());
    }

    public Vector2 plus(Vector2 a) {
      return new Vector2(x + a.x, y + a.y);
    }

    public Vector2 minus(Vector2 a) {
      return new Vector2(x - a.x, y - a.y);
    }

    public Vector2 times(double a) {
      return new Vector2(x * a, y * a);
    }

    public Vector2 div(double a) {
      return new Vector2(x / a, y / a);
    }
  }

  public record Vector3(double x, double y, double z) {
    public void copyCoordinatesTo(List<Double> out) {
      out.add(x);
      out.add(y);
      out.add(z);
    }

    public Vector3(Vector2 a, double z) {
      this(a.x, a.y, z);
    }

    public double length() {
      return Math.sqrt(x * x + y * y + z * z);
    }

    public Vector3 normalized() {
      return div(length());
    }

    public Vector3 plus(Vector3 a) {
      return new Vector3(x + a.x, y + a.y, z + a.z);
    }

    public Vector3 minus(Vector3 a) {
      return new Vector3(x - a.x, y - a.y, z - a.z);
    }

    public Vector3 times(double a) {
      return new Vector3(x * a, y * a, z * a);
    }

    public Vector3 div(double a) {
      return new Vector3(x / a, y / a, z / a);
    }

    public double dotProduct(Vector3 b) {
      return x * b.x + y * b.y + z * b.z;
    }

    public Vector3 crossProduct(Vector3 b) {
      return new Vector3(y * b.z - z * b.y, z * b.x - x * b.z, x * b.y - y * b.x);
    }

    public Vector3 rotate(Vector3 axis, double angle) {
      var b = axis.normalized();
      var parallel = b.times(dotProduct(b));
      var radial = minus(parallel);
      return parallel.plus(
          radial.times(Math.cos(angle)).plus(b.crossProduct(radial).times(Math.sin(angle))));
    }
  }

  public record Matrix3(Vector3 col1, Vector3 col2, Vector3 col3) {
    public Vector3 times(Vector3 b) {
      return new Vector3(
          col1.x * b.x + col2.x * b.y + col3.x * b.z,
          col1.y * b.x + col2.y * b.y + col3.y * b.z,
          col1.z * b.x + col2.z * b.y + col3.z * b.z);
    }

    public Matrix3 times(Matrix3 b) {
      return new Matrix3(times(b.col1), times(b.col2), times(b.col3));
    }
  }

  public record Vector4(double x, double y, double z, double w) {
    public void copyCoordinatesTo(List<Double> out) {
      out.add(x);
      out.add(y);
      out.add(z);
      out.add(w);
    }

    public Vector4(Vector3 a, double w) {
      this(a.x, a.y, a.z, w);
    }
  }

  public record Matrix4(Vector4 col1, Vector4 col2, Vector4 col3, Vector4 col4) {
    public Vector4 times(Vector4 b) {
      return new Vector4(
          col1.x * b.x + col2.x * b.y + col3.x * b.z + col4.x * b.w,
          col1.y * b.x + col2.y * b.y + col3.y * b.z + col4.y * b.w,
          col1.z * b.x + col2.z * b.y + col3.z * b.z + col4.z * b.w,
          col1.w * b.x + col2.w * b.y + col3.w * b.z + col4.w * b.w);
    }

    public Matrix4 times(Matrix4 b) {
      return new Matrix4(times(b.col1), times(b.col2), times(b.col3), times(b.col4));
    }

    public Matrix4(Matrix3 m) {
      this(m, new Vector4(0, 0, 0, 1));
    }

    public Matrix4(Matrix3 m, Vector4 column) {
      this(new Vector4(m.col1, 0), new Vector4(m.col2, 0), new Vector4(m.col3, 0), column);
    }

    public double[] flatten() {
      var out = new ArrayList<Double>(16);
      for (var col : List.of(col1, col2, col3, col4)) col.copyCoordinatesTo(out);
      return out.stream().mapToDouble(Double::doubleValue).toArray();
    }
  }

  public static Matrix3 diagonalMatrix(double a, double b, double c) {
    return new Matrix3(new Vector3(a, 0, 0), new Vector3(0, b, 0), new Vector3(0, 0, c));
  }

  public static Matrix3 rotationMatrix(Vector3 axis, double angle) {
    var id = diagonalMatrix(1, 1, 1);
    return new Matrix3(
        id.col1.rotate(axis, angle), id.col2.rotate(axis, angle), id.col3.rotate(axis, angle));
  }

  public static Matrix4 translationMatrix(double x, double y, double z) {
    return new Matrix4(diagonalMatrix(1, 1, 1), new Vector4(x, y, z, 1));
  }

  public static Matrix4 orthographicProjectionMatrix(
      double left, double right, double bottom, double top, double near, double far) {
    return new Matrix4(
        diagonalMatrix(2 / (right - left), 2 / (top - bottom), -2 / (far - near)),
        new Vector4(
            -(right + left) / (right - left),
            -(top + bottom) / (top - bottom),
            -(far + near) / (far - near),
            1));
  }
}
