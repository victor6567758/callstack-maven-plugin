package callgraph;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import callgraph.report.MarkdownRenderer;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Deque;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Queries the recorded dynamic calls of one module, across all threads.
 *
 * <pre>
 *   stacks PATTERN   call paths that reach a method, outermost frame first
 *   tree   PATTERN   what a method called, as a tree
 *   logs   PATTERN   the log events recorded with the calls at and below a method
 *   options: [--raw DIR | --module-dir DIR] [--depth N] [--max N] [--only PREFIXES]
 *            [--expand-leaves true] [--thrown-only true] [--level LEVEL] [--grep REGEX]
 * </pre>
 *
 * PATTERN is a regex matched against ids like {@code com.example.Foo#bar}. {@code --only} takes
 * comma separated id prefixes (for example {@code com.dremio}); other frames are hidden.
 */
public final class DynamicQuery {
  private static final List<String> LOG_LEVELS = List.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");

  private final PrintStream out;
  private final Map<String, String> libraries;
  private final List<String> only;
  private final boolean expandLeaves;
  /** Keeps the branches of a tree that lead to something wanted; null keeps all. */
  private final Predicate<Node> branchFilter;
  private final Predicate<String> logFilter;
  private final Set<String> artifactsShown = new TreeSet<>();

  private DynamicQuery(PrintStream out, Map<String, String> libraries, List<String> only,
      boolean expandLeaves, Predicate<Node> branchFilter, Predicate<String> logFilter) {
    this.out = out;
    this.libraries = libraries;
    this.only = only;
    this.expandLeaves = expandLeaves;
    this.branchFilter = branchFilter;
    this.logFilter = logFilter;
  }

  public static void main(String[] argv) throws IOException {
    run(argv, System.out);
  }

  static void run(String[] argv, PrintStream out) throws IOException {
    if (argv.length == 0) {
      out.println("usage: stacks|tree PATTERN [--raw DIR | --module-dir DIR] [--depth N]"
          + " [--max N] [--only PREFIXES] [--expand-leaves true]");
      return;
    }
    Args args = Args.parse(Arrays.copyOfRange(argv, 1, argv.length));
    Path raw = Path.of(args.get("raw",
        Path.of(args.get("module-dir", ".")).resolve("target/callgraph/dynamic/raw").toString()));
    Map<String, Node> roots = DynamicReport.readRoots(raw);
    if (roots.isEmpty()) {
      out.println("no recorded calls in " + raw);
      return;
    }
    Predicate<String> logFilter = logFilter(args.get("level", "TRACE"), args.get("grep", ""));
    Predicate<Node> branchFilter = branchFilter(argv[0], logFilter,
        Boolean.parseBoolean(args.get("thrown-only", "false")));
    DynamicQuery query = new DynamicQuery(out, Libraries.read(raw), prefixes(args.get("only", "")),
        Boolean.parseBoolean(args.get("expand-leaves", "false")), branchFilter, logFilter);
    List<Hit> hits = find(roots, Pattern.compile(args.positional(0)));
    boolean treeLike = argv[0].equals("tree") || argv[0].equals("logs");
    if (branchFilter != null && treeLike) {
      hits = hits.stream().filter(hit -> branchFilter.test(hit.target())).toList();
    }
    if (hits.isEmpty()) {
      out.println("no recorded call matches " + args.positional(0)
          + (branchFilter == null || !treeLike ? ""
              : argv[0].equals("logs") ? " with a log event at or below it"
              : " with an exception below it"));
      return;
    }
    int max = args.getInt("max", 10);
    switch (argv[0]) {
      case "stacks" -> query.stacks(hits, args.positional(0), max);
      case "tree" -> query.trees(hits, args.positional(0), max, args.getInt("depth", 6));
      case "logs" -> query.logs(hits, args.positional(0), max, args.getInt("depth", 6));
      default -> throw new IllegalArgumentException("unknown command " + argv[0]);
    }
    query.printLibraries();
  }

  private void stacks(List<Hit> hits, String pattern, int max) {
    out.println("Dynamic call stacks reaching `" + pattern + "`: " + hits.size()
        + " distinct path(s), showing " + Math.min(max, hits.size()) + " (most called first)");
    int number = 0;
    for (Hit hit : hits.subList(0, Math.min(max, hits.size()))) {
      out.println();
      out.println("stack " + (++number) + " (" + hit.path().size() + " frames, outermost first):");
      int hidden = 0;
      int frame = 0;
      for (int i = 0; i < hit.path().size(); i++) {
        Node node = hit.path().get(i);
        if (i < hit.path().size() - 1 && !passes(node.id)) {
          hidden++;
          continue;
        }
        if (hidden > 0) {
          out.println("     ... " + hidden + " frame(s) hidden by --only");
          hidden = 0;
        }
        out.println("  " + (++frame) + ". " + describe(node));
        printLogs(node, "     ");
      }
    }
  }

  private void trees(List<Hit> hits, String pattern, int max, int depth) {
    out.println("Dynamic call trees below `" + pattern + "`: " + hits.size()
        + " distinct path(s), showing " + Math.min(max, hits.size()) + " (most called first)");
    int number = 0;
    for (Hit hit : hits.subList(0, Math.min(max, hits.size()))) {
      out.println();
      out.println("tree " + (++number) + ", reached through " + (hit.path().size() - 1)
          + " frame(s):");
      Node target = hit.target();
      out.println("  " + describe(target));
      printLogs(target, "    ");
      printChildren(visible(target.children.values()), 2, depth);
    }
  }

  private void logs(List<Hit> hits, String pattern, int max, int depth) {
    out.println("Log events at and below `" + pattern + "`: " + hits.size()
        + " distinct path(s), showing " + Math.min(max, hits.size()) + " (most called first)");
    int number = 0;
    for (Hit hit : hits.subList(0, Math.min(max, hits.size()))) {
      out.println();
      out.println("path " + (++number) + ", reached through " + (hit.path().size() - 1)
          + " frame(s):");
      Node target = hit.target();
      out.println("  " + describe(target));
      printLogs(target, "    ");
      printChildren(visible(target.children.values()), 2, depth);
    }
  }

  /** The log events of the node that pass --level and --grep, one line each. */
  private void printLogs(Node node, String indent) {
    node.logs.forEach((text, count) -> {
      if (logFilter.test(text)) {
        out.println(indent + ">> log " + text + (count > 1 ? "  x" + count : ""));
      }
    });
  }

  private void printChildren(List<Node> children, int level, int maxDepth) {
    String indent = "  ".repeat(level);
    StringJoiner leaves = null;
    for (Node child : children) {
      if (branchFilter != null && !branchFilter.test(child)) {
        continue;
      }
      boolean leaf = child.children.isEmpty() && child.thrown.isEmpty() && child.logs.isEmpty();
      if (leaf && !expandLeaves) {
        leaves = leaves == null ? new StringJoiner(", ") : leaves;
        leaves.add(simpleId(child.id) + (child.calls > 1 ? " x" + child.calls : ""));
        continue;
      }
      leaves = flushLeaves(leaves, indent);
      out.println(indent + describe(child));
      printLogs(child, indent + "  ");
      List<Node> below = visible(child.children.values());
      if (below.isEmpty()) {
        continue;
      }
      if (level - 1 >= maxDepth) {
        out.println(indent + "  ...");
      } else {
        printChildren(below, level + 1, maxDepth);
      }
    }
    flushLeaves(leaves, indent);
  }

  private StringJoiner flushLeaves(StringJoiner leaves, String indent) {
    if (leaves != null) {
      out.println(indent + "leaves: " + leaves);
    }
    return null;
  }

  private void printLibraries() {
    if (artifactsShown.isEmpty()) {
      return;
    }
    out.println();
    out.println("Libraries in this output ({name} on a frame):");
    artifactsShown.forEach(artifact -> out.println("  " + artifact));
  }

  private String describe(Node node) {
    StringBuilder sb = new StringBuilder(node.id);
    if (node.calls > 1) {
      sb.append("  x").append(node.calls);
    }
    sb.append("  [").append(MarkdownRenderer.duration(node.nanos)).append(']');
    String artifact = libraries.get(AggregatedTree.classOf(node.id));
    if (artifact != null) {
      artifactsShown.add(artifact);
      sb.append("  {").append(MarkdownRenderer.libraryName(artifact)).append('}');
    }
    node.thrown.forEach((text, count) -> sb.append("  !! threw ")
        .append(ThrownText.format(text, count, node.calls)));
    return sb.toString();
  }

  /** Children that pass {@code --only}; hidden frames are skipped and their children moved up. */
  private List<Node> visible(Collection<Node> nodes) {
    if (only.isEmpty()) {
      return new ArrayList<>(nodes);
    }
    Map<String, Node> merged = new LinkedHashMap<>();
    collectVisible(nodes, merged);
    return new ArrayList<>(merged.values());
  }

  /** The same method reached through several hidden frames becomes one node. */
  private void collectVisible(Collection<Node> nodes, Map<String, Node> merged) {
    for (Node node : nodes) {
      if (!passes(node.id)) {
        collectVisible(node.children.values(), merged);
        continue;
      }
      Node existing = merged.get(node.id);
      merged.put(node.id, existing == null ? node : mergedCopy(existing, node));
    }
  }

  private static Node mergedCopy(Node first, Node second) {
    Node copy = new Node(first.id);
    copy.merge(deepCopy(first));
    copy.merge(deepCopy(second));
    return copy;
  }

  private static Node deepCopy(Node node) {
    Node copy = new Node(node.id);
    copy.calls = node.calls;
    copy.nanos = node.nanos;
    copy.thrown.putAll(node.thrown);
    node.children.values().forEach(child -> copy.children.put(child.id, deepCopy(child)));
    return copy;
  }

  private boolean passes(String id) {
    return only.isEmpty() || only.stream().anyMatch(id::startsWith);
  }

  private static String simpleId(String id) {
    String className = AggregatedTree.classOf(id);
    return className.substring(className.lastIndexOf('.') + 1) + "#" + AggregatedTree.methodOf(id);
  }

  private static List<String> prefixes(String csv) {
    return csv.isBlank() ? List.of() : Arrays.stream(csv.split(",")).map(String::trim).toList();
  }

  /** Which branches a command keeps: those with a log event (logs), or an exception (thrown-only). */
  private static Predicate<Node> branchFilter(String command, Predicate<String> logFilter,
      boolean thrownOnly) {
    if (command.equals("logs")) {
      return node -> logsBelow(node, logFilter);
    }
    return thrownOnly ? DynamicQuery::throwsBelow : null;
  }

  /** Whether the node or anything below it ended with an exception. */
  private static boolean throwsBelow(Node node) {
    return !node.thrown.isEmpty()
        || node.children.values().stream().anyMatch(DynamicQuery::throwsBelow);
  }

  private static boolean logsBelow(Node node, Predicate<String> logFilter) {
    return node.logs.keySet().stream().anyMatch(logFilter)
        || node.children.values().stream().anyMatch(child -> logsBelow(child, logFilter));
  }

  /** Events of at least this level whose text matches the expression (empty matches all). */
  private static Predicate<String> logFilter(String level, String grep) {
    int minimum = LOG_LEVELS.indexOf(level.trim().toUpperCase(Locale.ROOT));
    if (minimum < 0) {
      throw new IllegalArgumentException("unknown level " + level + ", use " + LOG_LEVELS);
    }
    Pattern text = Pattern.compile(grep.isEmpty() ? ".*" : grep, Pattern.DOTALL);
    return entry -> {
      int space = entry.indexOf(' ');
      int rank = space < 0 ? -1 : LOG_LEVELS.indexOf(entry.substring(0, space));
      return (rank >= minimum || rank < 0) && text.matcher(entry).find();
    };
  }

  private static List<Hit> find(Map<String, Node> roots, Pattern pattern) {
    List<Hit> hits = new ArrayList<>();
    Deque<Node> path = new ArrayDeque<>();
    roots.values().forEach(root -> collect(root, path, pattern, hits));
    hits.sort(Comparator.comparingLong((Hit hit) -> -hit.target().calls)
        .thenComparingInt(hit -> hit.path().size()));
    return hits;
  }

  private static void collect(Node node, Deque<Node> path, Pattern pattern, List<Hit> hits) {
    path.addLast(node);
    if (pattern.matcher(node.id).find()) {
      hits.add(new Hit(new ArrayList<>(path)));
    }
    node.children.values().forEach(child -> collect(child, path, pattern, hits));
    path.removeLast();
  }

  private record Hit(List<Node> path) {
    Node target() {
      return path.get(path.size() - 1);
    }
  }
}
