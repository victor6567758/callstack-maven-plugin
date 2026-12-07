package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AggregatedTreeTest {
  @TempDir Path directory;

  @Test
  void simplifyStripsModifiersParametersAndThrows() {
    assertThat(AggregatedTree.simplify("public static void a.b.C.run(int, java.lang.String) throws X"))
        .isEqualTo("a.b.C#run");
    assertThat(AggregatedTree.simplify("a.b.C$Inner.<init>()")).isEqualTo("a.b.C$Inner#<init>");
  }

  @Test
  void splitsIdIntoClassAndMethod() {
    assertThat(AggregatedTree.classOf("a.b.C#run")).isEqualTo("a.b.C");
    assertThat(AggregatedTree.methodOf("a.b.C#run")).isEqualTo("run");
  }

  @Test
  void mergingSamePathAddsCallsAndTimes() {
    Node first = tree("T#test", 1, 100, node("S#work", 2, 40));
    Node second = tree("T#test", 1, 50, node("S#work", 3, 10), node("S#other", 1, 5));

    first.merge(second);

    Node expected = tree("T#test", 2, 150, node("S#work", 5, 50), node("S#other", 1, 5));
    assertThat(describe(first)).isEqualTo(describe(expected));
  }

  @Test
  void writtenTreeReadsBackAndMergesIntoExistingRoots() throws IOException {
    Node nested = node("S#work", 2, 40);
    nested.addChild(node("U#help", 4, 8));
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put("T#test", tree("T#test", 1, 100, nested));
    Path file = directory.resolve("calls.tsv");

    AggregatedTree.write(file, roots);
    Map<String, Node> read = new LinkedHashMap<>();
    AggregatedTree.read(file, read);
    AggregatedTree.read(file, read);

    Node doubled = tree("T#test", 2, 200, node("S#work", 4, 80));
    doubled.children.get("S#work").addChild(node("U#help", 8, 16));
    assertThat(describe(read.get("T#test"))).isEqualTo(describe(doubled));
    assertThat(Files.exists(directory.resolve("calls.tsv.tmp"))).isFalse();
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }

  private static Node tree(String id, long calls, long nanos, Node... children) {
    Node root = node(id, calls, nanos);
    for (Node child : children) {
      root.addChild(child);
    }
    return root;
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
