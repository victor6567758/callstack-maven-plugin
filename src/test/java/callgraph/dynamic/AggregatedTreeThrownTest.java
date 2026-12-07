package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AggregatedTreeThrownTest {
  @TempDir Path directory;

  @Test
  void exceptionsAreMergedAndCounted() {
    Node first = new Node("a.B#run");
    first.thrown.put("AssertionError: x", 1L);
    Node second = new Node("a.B#run");
    second.thrown.put("AssertionError: x", 2L);
    second.thrown.put("IllegalStateException: y", 1L);

    first.merge(second);

    Map<String, Long> expected = new LinkedHashMap<>();
    expected.put("AssertionError: x", 3L);
    expected.put("IllegalStateException: y", 1L);
    assertThat(first.thrown).isEqualTo(expected);
  }

  @Test
  void exceptionsSurviveWriteAndRead() throws IOException {
    Node root = new Node("t.T#test");
    root.calls = 1;
    Node child = new Node("a.B#run");
    child.calls = 2;
    child.thrown.put("AssertionError: type mismatch: ref: INTEGER", 2L);
    root.addChild(child);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(root.id, root);
    Path file = directory.resolve("calls-1.tsv");

    AggregatedTree.write(file, roots);
    Map<String, Node> read = new LinkedHashMap<>();
    AggregatedTree.read(file, read);

    Map<String, Long> expected = new LinkedHashMap<>();
    expected.put("AssertionError: type mismatch: ref: INTEGER", 2L);
    assertThat(read.get("t.T#test").children.get("a.B#run").thrown).isEqualTo(expected);
  }
}
