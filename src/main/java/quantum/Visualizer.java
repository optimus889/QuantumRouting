package quantum;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.Line2D;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.*;
import quantum.algorithm.AlgorithmBase.Pair;
import quantum.topo.Topo;

/** Only the simulation thread reads live qubits and links. Swing paints a completed snapshot. */
final class Visualizer extends JPanel implements Consumer<List<Pair>>, AutoCloseable {
  private record Snapshot(int[] memory, Color[] color, int[] ready, int[] assigned) {}

  private final Topo net;
  private volatile Snapshot current;
  private volatile boolean closed;
  private boolean clicked = true;

  synchronized void requireClick() throws InterruptedException {
    if (SwingUtilities.isEventDispatchThread())
      throw new IllegalStateException("Wait on the simulation thread");
    clicked = false;
    while (!clicked && !closed) wait();
  }

  private synchronized void resume() {
    clicked = true;
    notifyAll();
  }

  private long nextFrame;
  private JFrame window;
  private double zoom = 1;
  private int dx, dy, startX, startY;

  Visualizer(Topo net) {
    this.net = net;
    setPreferredSize(new Dimension(640, 640));
    setBackground(Color.WHITE);
    var mouse =
        new MouseAdapter() {
          public void mouseClicked(MouseEvent e) {
            if (e.getClickCount() == 2) resume();
          }

          public void mousePressed(MouseEvent e) {
            startX = e.getX() - dx;
            startY = e.getY() - dy;
          }

          public void mouseDragged(MouseEvent e) {
            dx = e.getX() - startX;
            dy = e.getY() - startY;
            repaint();
          }

          public void mouseWheelMoved(MouseWheelEvent e) {
            zoom = Math.clamp(zoom * (e.getWheelRotation() < 0 ? 1.1 : 1 / 1.1), .1, 10);
            repaint();
          }
        };
    addMouseListener(mouse);
    addMouseMotionListener(mouse);
    addMouseWheelListener(mouse);
    getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke('r'), "reset");
    getActionMap()
        .put(
            "reset",
            new AbstractAction() {
              public void actionPerformed(ActionEvent e) {
                zoom = 1;
                dx = dy = 0;
                repaint();
              }
            });
  }

  static Visualizer open(Topo net) {
    var task =
        new java.util.concurrent.FutureTask<Visualizer>(
            () -> {
              var panel = new Visualizer(net);
              var frame = new JFrame("Routing Quantum Entanglement - Online");
              panel.window = frame;
              frame.add(panel);
              frame.setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
              frame.addWindowListener(
                  new WindowAdapter() {
                    public void windowClosed(WindowEvent e) {
                      panel.closed = true;
                      panel.resume();
                    }
                  });
              frame.pack();
              frame.setLocationRelativeTo(null);
              frame.setVisible(true);
              return panel;
            });
    SwingUtilities.invokeLater(task);
    try {
      return task.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    } catch (java.util.concurrent.ExecutionException e) {
      throw new IllegalStateException(e.getCause());
    }
  }

  @Override
  public void accept(List<Pair> pairs) {
    long now = System.nanoTime();
    if (closed || (current != null && now - nextFrame < 0)) return;
    nextFrame = now + 50_000_000L;
    Color[] color = new Color[net.memory.length];
    java.util.Arrays.fill(color, Color.BLACK);
    for (var pair : pairs) color[pair.dst()] = Color.BLUE;
    for (var pair : pairs) color[pair.src()] = Color.MAGENTA;
    int[] ready = new int[net.edges.size()], assigned = new int[ready.length];
    for (int i = 0; i < ready.length; i++) {
      for (var link : net.edges.get(i).links) {
        if (link.ready) ready[i]++;
        if (link.reserved) assigned[i]++;
      }
    }
    current = new Snapshot(net.memory.clone(), color, ready, assigned);
    repaint();
  }

  @Override
  protected void paintComponent(Graphics graphics) {
    super.paintComponent(graphics);
    Snapshot state = current;
    if (state == null) return;
    Graphics2D g = (Graphics2D) graphics.create();
    try {
      g.translate(dx, dy);
      g.scale(zoom, zoom);
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setFont(new Font(Font.SERIF, Font.PLAIN, 10));
      var nodes = net.topology.nodes();
      var bounds =
          new java.awt.geom.Rectangle2D.Double(nodes.getFirst().x(), nodes.getFirst().y(), 0, 0);
      for (var node : nodes) bounds.add(node.x(), node.y());
      double scale =
          Math.min(
              (getWidth() - 40) / Math.max(1e-9, bounds.width),
              (getHeight() - 40) / Math.max(1e-9, bounds.height));
      int[] x = new int[nodes.size()], y = new int[nodes.size()];
      for (int i = 0; i < nodes.size(); i++) {
        var node = nodes.get(i);
        x[i] = 20 + (int) ((node.x() - bounds.x) * scale);
        y[i] = 20 + (int) ((node.y() - bounds.y) * scale);
        g.setColor(Color.BLACK);
        g.drawString(state.memory[i] + "/" + node.memory(), x[i] - 10, y[i] - 10);
        g.drawString(String.format("%03d", i), x[i] - 9, y[i] + 3);
        g.setColor(state.color[i]);
        g.drawOval(x[i] - 10, y[i] - 10, 20, 20);
        if (state.color[i] != Color.BLACK) g.drawOval(x[i] - 12, y[i] - 12, 24, 24);
      }
      for (int i = 0; i < net.edges.size(); i++) {
        var edge = net.edges.get(i);
        int a = edge.a, b = edge.b;
        double angle = Math.atan2(y[b] - y[a], x[b] - x[a]);
        double u = 10 * Math.cos(angle), v = 10 * Math.sin(angle);
        g.setColor(state.ready[i] > 0 ? Color.GREEN : Color.RED);
        g.draw(new Line2D.Double(x[a] + u, y[a] + v, x[b] - u, y[b] - v));
        if (state.assigned[i] > 0) {
          g.setColor(Color.BLACK);
          g.drawString(
              "[" + state.ready[i] + "/" + state.assigned[i] + "/" + edge.links.size() + "]",
              (x[a] + x[b]) / 2,
              (y[a] + y[b]) / 2);
        }
      }
    } finally {
      g.dispose();
    }
  }

  @Override
  public void close() {
    closed = true;
    resume();
    if (window != null) SwingUtilities.invokeLater(window::dispose);
  }
}
