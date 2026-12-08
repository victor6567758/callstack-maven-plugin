package callgraph;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.ClassReport;
import callgraph.model.EdgeSummary;
import callgraph.model.Kind;
import callgraph.model.MethodSummary;
import callgraph.report.MarkdownRenderer;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Builds the dynamic report of one module from the files written by the aggregating Kieker writer.
 *
 * <pre>
 *   --root DIR --module-dir DIR [--raw DIR] [--out DIR] [--hide REGEX] [--max-depth N]
 *   [--include-other true]
 * </pre>
 */
public final class DynamicReport {
  private static final Logger LOG = LoggerFactory.getLogger(DynamicReport.class);

  private static final Pattern TEST_CLASS =
      Pattern.compile("(^Test|^IT|Test$|Tests$|IT$|ITCase$)");
  private static final String DEFAULT_HIDE =
      "<clinit>$|\\$values$|#values$|#valueOf$|#access\\$\\d+$"
          + "|Protos?\\$|#forNumber$|#getNumber$|#getDefaultInstance$|#getUnknownFields$";
  private static final String UNATTACHED_LOG = "UNATTACHED.log";
  private static final int MOST_CALLED_ROWS = 15;
  private static final int TOP_EDGES = 25;
  private static final int OTHER_ENTRY_ROWS = 30;
  private static final int DEFAULT_MAX_LINES = 300;
  private static final int HOT_ROWS = 40;
  private static final int MIN_CALLS_FOR_HOT = 5;

  private final Pattern hide;
  private final MarkdownRenderer renderer;
  private Map<String, String> libraries = Map.of();

  private DynamicReport(Pattern hide, int maxDepth, int maxLines) {
    this.hide = hide;
    this.renderer = new MarkdownRenderer(maxDepth, maxLines);
  }

  public static void main(String[] argv) throws IOException {
    run(argv);
  }

  /** Builds the report and returns the number of class reports written. */
  public static int run(String[] argv) throws IOException {
    Args args = Args.parse(argv);
    Path root = Path.of(args.get("root", ".")).toAbsolutePath().normalize();
    Path moduleDir = Path.of(args.get("module-dir", ".")).toAbsolutePath().normalize();
    String module = moduleDir.equals(root) ? "_root" : root.relativize(moduleDir).toString();
    Path base = moduleDir.resolve("target/callgraph/dynamic");
    Path raw = Path.of(args.get("raw", base.resolve("raw").toString()));
    Path out = Path.of(args.get("out", base.resolve("report").toString()));
    DynamicReport report = new DynamicReport(
        Pattern.compile(args.get("hide", DEFAULT_HIDE)), args.getInt("max-depth", 12),
        args.getInt("max-lines", DEFAULT_MAX_LINES));
    int written = report.write(raw, out, module,
        Boolean.parseBoolean(args.get("include-other", "false")));
    LOG.info("callgraph: wrote {} report(s) under {}", written, out);
    return written;
  }

  private int write(Path raw, Path out, String module, boolean includeOther) throws IOException {
    Map<String, Node> roots = readRoots(raw);
    if (roots.isEmpty()) {
      LOG.info("callgraph: nothing to process in {}", raw);
      return 0;
    }
    libraries = Libraries.read(raw);
    if (out.getFileName().toString().equals("report")) {
      deleteTree(out);
    }
    Map<String, List<Node>> entriesByClass = new TreeMap<>();
    roots.values().forEach(node -> entriesByClass
        .computeIfAbsent(AggregatedTree.classOf(node.id), k -> new ArrayList<>()).add(node));

    List<String[]> index = new ArrayList<>();
    List<String[]> otherEntries = new ArrayList<>();
    List<Node> otherRoots = new ArrayList<>();
    Map<String, Path> reportFiles = new LinkedHashMap<>();
    for (Map.Entry<String, List<Node>> entry : entriesByClass.entrySet()) {
      String className = entry.getKey();
      String simple = className.substring(className.lastIndexOf('.') + 1);
      Path packagePath = Path.of(className.contains(".")
          ? className.substring(0, className.lastIndexOf('.')).replace('.', '/') : "");
      if (!TEST_CLASS.matcher(simple).find()) {
        otherEntries.add(new String[] {className,
            String.valueOf(entry.getValue().stream().mapToLong(DynamicReport::countNodeCalls).sum())});
        otherRoots.addAll(entry.getValue());
        if (!includeOther) {
          continue;
        }
        packagePath = Path.of("_other").resolve(packagePath);
      }
      ClassReport report = classReport(className, module, entry.getValue());
      Path file = out.resolve(packagePath).resolve(simple + ".md");
      Files.createDirectories(file.getParent());
      Files.writeString(file, renderer.render(report));
      reportFiles.put(className, file);
      long calls = report.trees().stream().mapToLong(tree -> countCalls(tree.children())).sum();
      index.add(new String[] {className, String.valueOf(calls), out.relativize(file).toString()});
    }
    Map<String, Path> logFiles = new LinkedHashMap<>();
    reportFiles.forEach((name, file) -> logFiles.put(name,
        file.resolveSibling(file.getFileName().toString().replaceAll("\\.md$", ".log"))));
    LogReports.Result logs = writeLogs(raw, out, reportFiles, logFiles);
    writeThreads(out, module, otherEntries, otherRoots);
    writeIndex(out, module, index, otherEntries, libraries, logs, logFiles);
    return index.size();
  }

  /** One log file next to each class report, with a link in the report; see {@link LogReports}. */
  private LogReports.Result writeLogs(Path raw, Path out, Map<String, Path> reportFiles,
      Map<String, Path> logFiles) throws IOException {
    LogReports.Result result = LogReports.write(raw, logFiles, out.resolve(UNATTACHED_LOG));
    if (result.truncated()) {
      LOG.warn("callgraph: the log events stopped being recorded at the limit; raise"
          + " -Dcallgraph.logs.level to keep fewer");
    }
    for (Map.Entry<String, Long> entry : result.eventsByClass().entrySet()) {
      Path markdown = reportFiles.get(entry.getKey());
      String log = logFiles.get(entry.getKey()).getFileName().toString();
      Files.writeString(markdown, "\n## Log events\n\n" + entry.getValue()
          + " log event(s) from all threads while this class ran, in order, with the method that"
          + " logged each: [" + log + "](" + log + ")\n", StandardOpenOption.APPEND);
    }
    return result;
  }

  /** Hot spots of the work that ran outside the test threads, summed over the whole run. */
  private void writeThreads(Path out, String module, List<String[]> otherEntries,
      List<Node> otherRoots) throws IOException {
    if (otherRoots.isEmpty()) {
      return;
    }
    Map<String, long[]> byMethod = new HashMap<>();
    otherRoots.forEach(root -> addSelfTimes(visibleCopy(root), byMethod));

    StringBuilder sb = new StringBuilder("# Other threads: `").append(module).append("`\n\n");
    sb.append("Work that ran on threads the tests did not start (planner, RPC, executors), summed"
        + " over the whole run. Self time is the time in the method itself, without its callees."
        + " For one method use `DynamicQuery stacks|tree PATTERN`.\n\n");
    sb.append("## Hottest methods by self time\n\nMethods called at least " + MIN_CALLS_FOR_HOT
        + " times, so one-off startup work and idle background loops (which are wall time spent"
        + " waiting) do not crowd out repeated work.\n\n"
        + "| Self time | Calls | Method |\n|---:|---:|---|\n");
    byMethod.entrySet().stream()
        .filter(e -> e.getValue()[0] >= MIN_CALLS_FOR_HOT)
        .sorted(Comparator.<Map.Entry<String, long[]>>comparingLong(e -> -e.getValue()[1])
            .thenComparing(Map.Entry::getKey))
        .limit(HOT_ROWS)
        .forEach(e -> sb.append("| ").append(MarkdownRenderer.duration(e.getValue()[1]))
            .append(" | ").append(e.getValue()[0]).append(" | `").append(e.getKey()).append("` |\n"));
    sb.append("\n## Most called methods\n\n| Calls | Method |\n|---:|---|\n");
    byMethod.entrySet().stream()
        .sorted(Comparator.<Map.Entry<String, long[]>>comparingLong(e -> -e.getValue()[0])
            .thenComparing(Map.Entry::getKey))
        .limit(HOT_ROWS)
        .forEach(e -> sb.append("| ").append(e.getValue()[0]).append(" | `").append(e.getKey())
            .append("` |\n"));
    appendOtherEntries(sb, otherEntries);
    Files.createDirectories(out);
    Files.writeString(out.resolve("THREADS.md"), sb.toString());
  }

  /** Adds, per method, [calls, self nanos] for the node and everything below it. */
  private static void addSelfTimes(Node node, Map<String, long[]> byMethod) {
    long childNanos = node.children.values().stream().mapToLong(child -> child.nanos).sum();
    long[] totals = byMethod.computeIfAbsent(node.id, k -> new long[2]);
    totals[0] += node.calls;
    totals[1] += Math.max(0, node.nanos - childNanos);
    node.children.values().forEach(child -> addSelfTimes(child, byMethod));
  }

  static Map<String, Node> readRoots(Path raw) throws IOException {
    Map<String, Node> roots = new LinkedHashMap<>();
    if (!Files.isDirectory(raw)) {
      return roots;
    }
    try (Stream<Path> files = Files.list(raw)) {
      for (Path file : files.filter(p -> p.getFileName().toString().startsWith("calls-")).sorted().toList()) {
        AggregatedTree.read(file, roots);
      }
    }
    return roots;
  }

  private ClassReport classReport(String className, String module, List<Node> entries) {
    Map<String, Long> calls = new HashMap<>();
    Map<EdgeKey, long[]> edges = new HashMap<>();
    Map<String, Set<String>> callers = new HashMap<>();
    Map<String, Set<String>> callees = new HashMap<>();
    long traces = 0;
    long recorded = 0;
    List<CallTree> trees = new ArrayList<>();

    for (Node entry : entries) {
      Node visible = visibleCopy(entry);
      traces += entry.calls;
      recorded += collect(visible, calls, edges, callers, callees);
      trees.add(new CallTree(AggregatedTree.methodOf(entry.id), entry.calls, entry.nanos,
          toNodes(visible.children.values())));
    }

    List<MethodSummary> mostCalled = calls.entrySet().stream()
        .sorted(Map.Entry.<String, Long>comparingByValue().reversed()
            .thenComparing(Map.Entry.comparingByKey()))
        .limit(MOST_CALLED_ROWS)
        .map(e -> new MethodSummary(e.getKey(), e.getValue(),
            callers.getOrDefault(e.getKey(), Set.of()).size(),
            callees.getOrDefault(e.getKey(), Set.of()).size()))
        .toList();
    List<EdgeSummary> topEdges = edges.entrySet().stream()
        .sorted(Comparator.<Map.Entry<EdgeKey, long[]>>comparingLong(e -> e.getValue()[0]).reversed()
            .thenComparing(e -> e.getKey().caller())
            .thenComparing(e -> e.getKey().callee()))
        .limit(TOP_EDGES)
        .map(e -> new EdgeSummary(e.getKey().caller(), e.getKey().callee(),
            e.getValue()[0], e.getValue()[1]))
        .toList();
    List<String> facts = List.of(
        "Entry methods: " + entries.size() + ", traces: " + traces + ", recorded calls: " + recorded,
        "Data: Kieker load-time weaving during test execution, aggregated in the test JVM;"
            + " only woven packages appear.");
    return new ClassReport(Kind.DYNAMIC, className, module, null, facts, mostCalled, topEdges,
        List.of(), trees);
  }

  /** Counts calls, edges and neighbours below {@code parent}; returns the number of calls. */
  private static long collect(Node parent, Map<String, Long> calls, Map<EdgeKey, long[]> edges,
      Map<String, Set<String>> callers, Map<String, Set<String>> callees) {
    long total = 0;
    for (Node child : parent.children.values()) {
      total += child.calls;
      calls.merge(child.id, child.calls, Long::sum);
      long[] edge = edges.computeIfAbsent(new EdgeKey(parent.id, child.id), k -> new long[2]);
      edge[0] += child.calls;
      edge[1] += child.nanos;
      callers.computeIfAbsent(child.id, k -> new HashSet<>()).add(parent.id);
      callees.computeIfAbsent(parent.id, k -> new HashSet<>()).add(child.id);
      total += collect(child, calls, edges, callers, callees);
    }
    return total;
  }

  /** Copy of the tree without hidden methods; their children move up to the hidden method's parent. */
  private Node visibleCopy(Node node) {
    Node copy = new Node(node.id);
    copy.calls = node.calls;
    copy.nanos = node.nanos;
    copy.thrown.putAll(node.thrown);
    addVisibleChildren(copy, node);
    return copy;
  }

  private void addVisibleChildren(Node target, Node source) {
    for (Node child : source.children.values()) {
      if (hide.matcher(child.id).find()) {
        addVisibleChildren(target, child);
      } else {
        target.addChild(visibleCopy(child));
      }
    }
  }

  private List<CallNode> toNodes(Collection<Node> nodes) {
    return nodes.stream()
        .map(node -> new CallNode(node.id, node.calls, node.nanos,
            libraries.get(AggregatedTree.classOf(node.id)), thrownTexts(node),
            toNodes(node.children.values())))
        .toList();
  }

  private static List<String> thrownTexts(Node node) {
    return node.thrown.entrySet().stream()
        .map(entry -> ThrownText.format(entry.getKey(), entry.getValue(), node.calls))
        .toList();
  }

  private static long countCalls(List<CallNode> nodes) {
    return nodes.stream().mapToLong(node -> node.calls() + countCalls(node.children())).sum();
  }

  private static long countNodeCalls(Node node) {
    return node.calls + node.children.values().stream()
        .mapToLong(DynamicReport::countNodeCalls).sum();
  }

  private static void writeIndex(Path out, String module, List<String[]> index,
      List<String[]> otherEntries, Map<String, String> libraries, LogReports.Result logs,
      Map<String, Path> logFiles) throws IOException {
    StringBuilder sb = new StringBuilder("# Dynamic call graphs: `").append(module).append("`\n\n");
    sb.append("Query any method across all recorded calls, including threads the tests did not"
        + " start (planner, executors):\n"
        + "`java -cp <callgraph.jar> callgraph.DynamicQuery stacks|tree PATTERN --module-dir DIR`\n\n");
    boolean withLogs = !logs.eventsByClass().isEmpty() || logs.unattached() > 0;
    sb.append(withLogs ? "| Test class | Calls | Report | Log events |\n|---|---:|---|---|\n"
        : "| Test class | Calls | Report |\n|---|---:|---|\n");
    index.forEach(row -> {
      sb.append("| `").append(row[0]).append("` | ").append(row[1])
          .append(" | [").append(row[2]).append("](").append(row[2]).append(") |");
      if (withLogs) {
        Long events = logs.eventsByClass().get(row[0]);
        String log = events == null ? null : out.relativize(logFiles.get(row[0])).toString();
        sb.append(events == null ? " - |" : " [" + events + "](" + log + ") |");
      }
      sb.append('\n');
    });
    if (withLogs) {
      sb.append("\nThe log events are every log line of the tests, from all threads, in order, while"
          + " the class ran; each line names the method that logged it.");
      if (logs.unattached() > 0) {
        sb.append(" Events outside every class: [").append(UNATTACHED_LOG).append("](")
            .append(UNATTACHED_LOG).append(") (").append(logs.unattached()).append(").");
      }
      sb.append('\n');
    }
    appendOtherEntries(sb, otherEntries);
    appendLibraries(sb, libraries);
    Files.createDirectories(out);
    Files.writeString(out.resolve("INDEX.md"), sb.toString());
  }

  private static void appendOtherEntries(StringBuilder sb, List<String[]> otherEntries) {
    if (otherEntries.isEmpty()) {
      return;
    }
    sb.append("\n## Entry classes that are not test classes (other threads)\n\n"
        + "Planner, RPC and executor work runs on threads the test did not start; each such"
        + " thread is its own entry point. Hot methods across them: [THREADS.md](THREADS.md)."
        + " Call trees: `DynamicQuery` or `--include-other true`.\n\n"
        + "| Recorded calls | Entry class |\n|---:|---|\n");
    otherEntries.stream()
        .sorted(Comparator.comparingLong((String[] row) -> -Long.parseLong(row[1])))
        .limit(OTHER_ENTRY_ROWS)
        .forEach(row -> sb.append("| ").append(row[1]).append(" | `").append(row[0]).append("` |\n"));
  }

  private static void appendLibraries(StringBuilder sb, Map<String, String> libraries) {
    if (libraries.isEmpty()) {
      return;
    }
    Map<String, Long> classesPerArtifact = new TreeMap<>();
    libraries.values().forEach(artifact -> classesPerArtifact.merge(artifact, 1L, Long::sum));
    sb.append("\n## Libraries seen in the recorded calls\n\n"
        + "| Artifact (group:artifact:version) | Classes |\n|---|---:|\n");
    classesPerArtifact.forEach((artifact, count) ->
        sb.append("| `").append(artifact).append("` | ").append(count).append(" |\n"));
  }

  private static void deleteTree(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (Stream<Path> tree = Files.walk(directory)) {
      for (Path path : tree.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }

  private record EdgeKey(String caller, String callee) {}
}
