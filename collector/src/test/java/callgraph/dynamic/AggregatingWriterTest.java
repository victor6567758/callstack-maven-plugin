package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import kieker.common.configuration.Configuration;
import kieker.common.record.controlflow.OperationExecutionRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AggregatingWriterTest {
  @TempDir Path directory;
  private AggregatingWriter writer;

  @BeforeEach
  void startWriter() {
    Configuration configuration = new Configuration();
    configuration.setProperty("kieker.callgraph.out", directory.toString());
    writer = new AggregatingWriter(configuration);
    writer.onStarting();
  }

  @Test
  void sameTraceShapeIsMergedWithSummedCallsAndTimes() throws IOException {
    trace(1, 100, 200);
    trace(2, 1000, 1500);
    writer.onTerminating();

    Node expectedChild = node("a.Service#work", 2, 300);
    Node expectedRoot = node("t.T#test", 2, 1800);
    expectedRoot.addChild(expectedChild);
    assertThat(describe(readRoots().get("t.T#test"))).isEqualTo(describe(expectedRoot));
  }

  @Test
  void exceptionRecordedForACallIsAttachedToItsNode() throws IOException {
    ThrownRegistry.record(7, "a.Service#work", "AssertionError: boom");
    trace(7, 100, 200);
    writer.onTerminating();

    Map<String, Long> expected = new LinkedHashMap<>();
    expected.put("AssertionError: boom", 1L);
    assertThat(readRoots().get("t.T#test").children.get("a.Service#work").thrown)
        .isEqualTo(expected);
  }

  @Test
  void logEventsAreAttachedToTheCallThatWasRunningWhenTheyHappened() throws IOException {
    LogRegistry.record(8, List.of("a.Service#work", "t.T#test"), 120, "INFO a.Service: working");
    LogRegistry.record(8, List.of("t.T#test"), 300, "WARN t.T: done");
    trace(8, 100, 200);
    writer.onTerminating();

    Map<String, Long> childLogs = new LinkedHashMap<>();
    childLogs.put("INFO a.Service: working", 1L);
    Map<String, Long> rootLogs = new LinkedHashMap<>();
    rootLogs.put("WARN t.T: done", 1L);
    Node root = readRoots().get("t.T#test");
    assertThat(root.logs).isEqualTo(rootLogs);
    assertThat(root.children.get("a.Service#work").logs).isEqualTo(childLogs);
  }

  @Test
  void librariesFileNamesTheArtifactOfLoadedLibraryClasses() throws IOException {
    writer.writeMonitoringRecord(new OperationExecutionRecord(
        "public void org.junit.jupiter.api.Test.x()", "s", 9, 10, 20, "host", 0, 0));
    writer.onTerminating();

    List<String> lines = Files.readAllLines(only("libraries-"));
    assertThat(lines).hasSize(1);
    assertThat(lines.get(0)).startsWith("org.junit.jupiter.api.Test\torg.junit.jupiter:junit-jupiter-api:");
  }

  @Test
  void nothingIsWrittenWhenNoCallWasRecorded() throws IOException {
    writer.onTerminating();

    try (Stream<Path> files = Files.list(directory)) {
      assertThat(files.toList()).isEmpty();
    }
  }

  /** Kieker reports a call when it ends, so the child arrives before its parent. */
  private void trace(long traceId, long tin, long tout) {
    writer.writeMonitoringRecord(new OperationExecutionRecord(
        "public void a.Service.work()", "s", traceId, tin, tin + (tout - tin) / 2, "host", 1, 1));
    writer.writeMonitoringRecord(new OperationExecutionRecord(
        "public void t.T.test()", "s", traceId, tin, tin + (tout - tin) * 3, "host", 0, 0));
  }

  private Map<String, Node> readRoots() throws IOException {
    Map<String, Node> roots = new LinkedHashMap<>();
    AggregatedTree.read(only("calls-"), roots);
    return roots;
  }

  private Path only(String prefix) throws IOException {
    try (Stream<Path> files = Files.list(directory)) {
      List<Path> matching = files.filter(p -> p.getFileName().toString().startsWith(prefix)).toList();
      assertThat(matching).hasSize(1);
      return matching.get(0);
    }
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }

  private static String describe(Node node) {
    StringBuilder sb = new StringBuilder();
    describe(node, 0, sb);
    return sb.toString();
  }

  private static void describe(Node node, int depth, StringBuilder sb) {
    sb.append(depth).append(' ').append(node.id).append(' ').append(node.calls).append(' ')
        .append(node.nanos).append('\n');
    node.children.values().forEach(child -> describe(child, depth + 1, sb));
  }
}
