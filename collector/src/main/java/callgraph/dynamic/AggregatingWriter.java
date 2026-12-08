package callgraph.dynamic;

import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import kieker.common.configuration.Configuration;
import kieker.common.record.IMonitoringRecord;
import kieker.common.record.controlflow.OperationExecutionRecord;
import kieker.monitoring.writer.AbstractMonitoringWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Kieker writer that aggregates instead of storing every call. Kieker reports a call when it ends,
 * so a trace arrives children first. For each depth the writer keeps the finished calls that wait
 * for their parent; when the parent arrives it adopts them. A finished entry call is merged into
 * the global tree, so memory depends on the number of distinct call paths, not on the call count.
 *
 * <p>Enable with {@code -Dkieker.monitoring.writer=callgraph.dynamic.AggregatingWriter} and
 * {@code -Dkieker.callgraph.out=DIR}.
 */
public final class AggregatingWriter extends AbstractMonitoringWriter {
  private static final Logger LOG = LoggerFactory.getLogger(AggregatingWriter.class);
  static final String OUT_PROPERTY = "kieker.callgraph.out";
  private static final long SNAPSHOT_INTERVAL_MILLIS = 60_000;

  private final Object lock = new Object();
  private final Map<Long, List<Map<String, Node>>> waitingByTrace = new HashMap<>();
  private final Map<String, Node> roots = new LinkedHashMap<>();
  /** Per class of an entry call: when the first one started and the last one ended (Kieker time). */
  private final Map<String, long[]> windows = new TreeMap<>();
  private final Path outputDirectory;
  private final LibraryResolver libraries = new LibraryResolver();
  private Path outputFile;
  private Path librariesFile;
  private Path windowsFile;
  private long lastSnapshot = System.currentTimeMillis();

  public AggregatingWriter(Configuration configuration) {
    super(configuration);
    String configured = configuration.getProperty(OUT_PROPERTY);
    this.outputDirectory = Path.of(configured != null ? configured
        : System.getProperty(OUT_PROPERTY, "callgraph-raw"));
  }

  @Override
  public void onStarting() {
    try {
      Files.createDirectories(outputDirectory);
    } catch (IOException e) {
      throw new IllegalStateException("cannot create " + outputDirectory, e);
    }
    String suffix = ProcessHandle.current().pid() + "-" + System.currentTimeMillis() + ".tsv";
    outputFile = outputDirectory.resolve("calls-" + suffix);
    librariesFile = outputDirectory.resolve("libraries-" + suffix);
    windowsFile = outputDirectory.resolve("windows-" + suffix);
  }

  @Override
  public void writeMonitoringRecord(IMonitoringRecord record) {
    if (!(record instanceof OperationExecutionRecord)) {
      return;
    }
    synchronized (lock) {
      add((OperationExecutionRecord) record);
    }
  }

  @Override
  public void onTerminating() {
    synchronized (lock) {
      save();
    }
    LogFile.flush();
  }

  private void add(OperationExecutionRecord execution) {
    int depth = execution.getEss();
    Node node = new Node(AggregatedTree.simplify(execution.getOperationSignature()));
    node.calls = 1;
    node.nanos = execution.getTout() - execution.getTin();
    String thrown = ThrownRegistry.take(execution.getTraceId(), node.id);
    if (thrown != null) {
      node.thrown.put(thrown, 1L);
    }

    List<Map<String, Node>> waiting =
        waitingByTrace.computeIfAbsent(execution.getTraceId(), id -> new ArrayList<>());
    while (waiting.size() <= depth + 1) {
      waiting.add(new LinkedHashMap<>());
    }
    Map<String, Node> children = waiting.get(depth + 1);
    node.children.putAll(children);
    children.clear();

    if (depth == 0) {
      windows.merge(AggregatedTree.classOf(node.id),
          new long[] {execution.getTin(), execution.getTout()},
          (known, added) -> new long[] {Math.min(known[0], added[0]), Math.max(known[1], added[1])});
      waitingByTrace.remove(execution.getTraceId());
      roots.merge(node.id, node, (existing, added) -> {
        existing.merge(added);
        return existing;
      });
      saveIfDue();
      return;
    }
    waiting.get(depth).merge(node.id, node, (existing, added) -> {
      existing.merge(added);
      return existing;
    });
  }

  private void saveIfDue() {
    long now = System.currentTimeMillis();
    if (now - lastSnapshot >= SNAPSHOT_INTERVAL_MILLIS) {
      lastSnapshot = now;
      save();
    }
  }

  private void save() {
    if (outputFile == null || roots.isEmpty()) {
      return;
    }
    try {
      AggregatedTree.write(outputFile, roots);
      writeLibraries();
      writeWindows();
    } catch (IOException e) {
      LOG.error("callgraph: cannot write {}", outputFile, e);
    }
  }

  /** One line per entry class: class, first start, last end; the log events are sorted by them. */
  private void writeWindows() throws IOException {
    List<String> lines = new ArrayList<>();
    windows.forEach((name, window) -> lines.add(name + "\t" + window[0] + "\t" + window[1]));
    Files.write(windowsFile, lines);
  }

  /** Records which artifact each class in the trees came from, for library version reporting. */
  private void writeLibraries() throws IOException {
    Set<String> classes = new TreeSet<>();
    roots.values().forEach(root -> collectClasses(root, classes));
    classes.forEach(libraries::artifactOf);
    List<String> lines = new ArrayList<>();
    new TreeMap<>(libraries.resolved()).forEach((name, artifact) -> lines.add(name + "\t" + artifact));
    Files.write(librariesFile, lines);
  }

  private static void collectClasses(Node node, Set<String> classes) {
    classes.add(AggregatedTree.classOf(node.id));
    node.children.values().forEach(child -> collectClasses(child, classes));
  }
}
