package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AggregatedTreeLogsTest {
  @TempDir Path directory;

  @Test
  void logsAreMergedAndCounted() {
    Node first = new Node("a.B#run");
    first.addLog("INFO a.B: x", 1);
    Node second = new Node("a.B#run");
    second.addLog("INFO a.B: x", 2);
    second.addLog("WARN a.B: y", 1);

    first.merge(second);

    Map<String, Long> expected = new LinkedHashMap<>();
    expected.put("INFO a.B: x", 3L);
    expected.put("WARN a.B: y", 1L);
    assertThat(first.logs).isEqualTo(expected);
  }

  @Test
  void logsAndExceptionsSurviveWriteAndRead() throws IOException {
    Node root = new Node("t.T#test");
    root.calls = 1;
    Node child = new Node("a.B#run");
    child.calls = 2;
    child.thrown.put("AssertionError: boom", 1L);
    child.addLog("ERROR a.B: failed: with colon [AssertionError: boom]", 2);
    root.addChild(child);

    Node read = roundTrip(root).children.get("a.B#run");

    Map<String, Long> thrown = new LinkedHashMap<>();
    thrown.put("AssertionError: boom", 1L);
    Map<String, Long> logs = new LinkedHashMap<>();
    logs.put("ERROR a.B: failed: with colon [AssertionError: boom]", 2L);
    assertThat(read.thrown).isEqualTo(thrown);
    assertThat(read.logs).isEqualTo(logs);
  }

  @Test
  void logsWithoutAnExceptionSurviveWriteAndRead() throws IOException {
    Node root = new Node("t.T#test");
    root.calls = 1;
    root.addLog("INFO t.T: hello", 1);

    Node read = roundTrip(root);

    Map<String, Long> logs = new LinkedHashMap<>();
    logs.put("INFO t.T: hello", 1L);
    assertThat(read.logs).isEqualTo(logs);
    assertThat(read.thrown).isEmpty();
  }

  @Test
  void aNodeKeepsOnlyThirtyDistinctMessagesAndCountsTheRest() {
    Node node = new Node("a.B#run");
    for (int i = 0; i < 35; i++) {
      node.addLog("INFO a.B: message " + i, 1);
    }

    assertThat(node.logs).hasSize(31);
    assertThat(node.logs.get(AggregatedTree.MORE_LOGS)).isEqualTo(5L);
  }

  @Test
  void aMessageThatIsKeptStillCountsAfterTheLimitWasReached() {
    Node node = new Node("a.B#run");
    for (int i = 0; i < 31; i++) {
      node.addLog("INFO a.B: message " + i, 1);
    }

    node.addLog("INFO a.B: message 0", 4);

    assertThat(node.logs.get("INFO a.B: message 0")).isEqualTo(5L);
  }

  private Node roundTrip(Node root) throws IOException {
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(root.id, root);
    Path file = directory.resolve("calls-1.tsv");
    AggregatedTree.write(file, roots);
    Map<String, Node> read = new LinkedHashMap<>();
    AggregatedTree.read(file, read);
    return read.get(root.id);
  }
}
