package callgraph.dynamic;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Call paths with totals. A path that is called many times is stored once. The file format is one
 * line per node, depth first: {@code depth<TAB>calls<TAB>nanos<TAB>Class#method}, optionally
 * followed by {@code <TAB>count:text} entries (separated by 0x1f) for exceptions the call ended
 * with, and then, in one more field of the same form, the log events of the call (an empty
 * exception field when there are none).
 */
public final class AggregatedTree {
  private static final String THROWN_SEPARATOR = "\u001f";
  /** Distinct log messages kept per call path; the rest is counted under {@link #MORE_LOGS}. */
  private static final int MAX_LOGS = 30;
  public static final String MORE_LOGS = "(more distinct log messages not kept)";

  private AggregatedTree() {}

  private static void readThrown(String field, Node node) {
    for (String entry : field.split(THROWN_SEPARATOR)) {
      int colon = entry.indexOf(':');
      if (colon > 0) {
        node.thrown.merge(entry.substring(colon + 1), Long.parseLong(entry.substring(0, colon)),
            Long::sum);
      }
    }
  }

  private static void readLogs(String field, Node node) {
    for (String entry : field.split(THROWN_SEPARATOR)) {
      int colon = entry.indexOf(':');
      if (colon > 0) {
        node.addLog(entry.substring(colon + 1), Long.parseLong(entry.substring(0, colon)));
      }
    }
  }

  private static String entries(Map<String, Long> counted) {
    List<String> entries = new ArrayList<>();
    counted.forEach((text, count) -> entries.add(count + ":" + text));
    return String.join(THROWN_SEPARATOR, entries);
  }

  public static final class Node {
    public final String id;
    public long calls;
    public long nanos;
    public final Map<String, Node> children = new LinkedHashMap<>();
    /** Exceptions the call ended with, as "Type: message", with how often. */
    public final Map<String, Long> thrown = new LinkedHashMap<>();
    /** Log events of the call as "LEVEL logger: message", with how often; see MAX_LOGS. */
    public final Map<String, Long> logs = new LinkedHashMap<>();

    public Node(String id) {
      this.id = id;
    }

    public void addLog(String text, long count) {
      if (logs.containsKey(text) || logs.size() < MAX_LOGS) {
        logs.merge(text, count, Long::sum);
      } else {
        logs.merge(MORE_LOGS, count, Long::sum);
      }
    }

    public void merge(Node other) {
      calls += other.calls;
      nanos += other.nanos;
      other.thrown.forEach((text, count) -> thrown.merge(text, count, Long::sum));
      other.logs.forEach(this::addLog);
      for (Node child : other.children.values()) {
        addChild(child);
      }
    }

    /** Adds the child, or merges it into the existing child with the same id. */
    public void addChild(Node child) {
      children.merge(child.id, child, (existing, added) -> {
        existing.merge(added);
        return existing;
      });
    }
  }

  /** Turns "public static void a.B.c(int) throws X" into "a.B#c". */
  public static String simplify(String signature) {
    int paren = signature.indexOf('(');
    String head = (paren < 0 ? signature : signature.substring(0, paren)).trim();
    String name = head.substring(head.lastIndexOf(' ') + 1);
    int dot = name.lastIndexOf('.');
    return dot < 0 ? name : name.substring(0, dot) + "#" + name.substring(dot + 1);
  }

  public static String classOf(String id) {
    int hash = id.indexOf('#');
    return hash < 0 ? id : id.substring(0, hash);
  }

  public static String methodOf(String id) {
    int hash = id.indexOf('#');
    return hash < 0 ? id : id.substring(hash + 1);
  }

  public static void write(Path file, Map<String, Node> roots) throws IOException {
    Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
    try (BufferedWriter writer = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
      for (Node root : roots.values()) {
        writeNode(writer, root, 0);
      }
    }
    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
  }

  /** Reads a file and merges its entry points into {@code roots}. */
  public static void read(Path file, Map<String, Node> roots) throws IOException {
    Map<String, Node> fromFile = new LinkedHashMap<>();
    List<Node> path = new ArrayList<>();
    try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
      String line;
      while ((line = reader.readLine()) != null) {
        String[] parts = line.split("\t", 6);
        if (parts.length < 4) {
          continue;
        }
        int depth = Integer.parseInt(parts[0]);
        Node node = new Node(parts[3]);
        node.calls = Long.parseLong(parts[1]);
        node.nanos = Long.parseLong(parts[2]);
        if (parts.length >= 5 && !parts[4].isEmpty()) {
          readThrown(parts[4], node);
        }
        if (parts.length == 6) {
          readLogs(parts[5], node);
        }
        while (path.size() > depth) {
          path.remove(path.size() - 1);
        }
        if (depth == 0) {
          fromFile.put(node.id, node);
        } else {
          path.get(depth - 1).children.put(node.id, node);
        }
        path.add(node);
      }
    }
    for (Node root : fromFile.values()) {
      roots.merge(root.id, root, (existing, added) -> {
        existing.merge(added);
        return existing;
      });
    }
  }

  private static void writeNode(BufferedWriter writer, Node node, int depth) throws IOException {
    writer.write(depth + "\t" + node.calls + "\t" + node.nanos + "\t" + node.id);
    if (!node.thrown.isEmpty() || !node.logs.isEmpty()) {
      writer.write("\t" + entries(node.thrown));
    }
    if (!node.logs.isEmpty()) {
      writer.write("\t" + entries(node.logs));
    }
    writer.newLine();
    for (Node child : node.children.values()) {
      writeNode(writer, child, depth + 1);
    }
  }
}
