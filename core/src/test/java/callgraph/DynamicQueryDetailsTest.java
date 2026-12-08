package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicQueryDetailsTest {
  @TempDir Path directory;

  @Test
  void sameMethodReachedThroughSeveralHiddenFramesIsMergedIntoOneNode() throws IOException {
    Node first = node("lib.X#a", 1, 100);
    first.addChild(node("c.Leaf#go", 2, 10));
    Node second = node("lib.Y#b", 1, 100);
    second.addChild(node("c.Leaf#go", 3, 20));
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(first);
    root.addChild(second);
    Path raw = record(root);

    String output = run("tree", "T#run", "--raw", raw.toString(), "--only", "c.,t.");

    assertThat(output).isEqualTo(String.join("\n",
        "Dynamic call trees below `T#run`: 1 distinct path(s), showing 1 (most called first)",
        "",
        "tree 1, reached through 0 frame(s):",
        "  t.T#run  [1.0 ms]",
        "    leaves: Leaf#go x5",
        ""));
  }

  @Test
  void queryDoesNotChangeTheRecordedNodes() throws IOException {
    Node first = node("lib.X#a", 1, 100);
    first.addChild(node("c.Leaf#go", 2, 10));
    Node second = node("lib.Y#b", 1, 100);
    second.addChild(node("c.Leaf#go", 3, 20));
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(first);
    root.addChild(second);
    Path raw = record(root);

    String once = run("tree", "T#run", "--raw", raw.toString(), "--only", "c.,t.");
    String twice = run("tree", "T#run", "--raw", raw.toString(), "--only", "c.,t.");

    assertThat(twice).isEqualTo(once);
  }

  @Test
  void exceptionThatHitSomeOfTheCallsIsShownAsNOfM() throws IOException {
    Node root = node("r.R#x", 3, 3_000_000);
    root.thrown.put("E: m", 1L);
    Path raw = record(root);

    String output = run("stacks", "R#x", "--raw", raw.toString());

    assertThat(output).contains("  1. r.R#x  x3  [3.0 ms]  !! threw E: m (1 of 3 calls)\n");
  }

  @Test
  void thrownOnlyKeepsTheBranchesThatLeadToAnException() throws IOException {
    Node failing = node("s.Stage#run", 1, 400_000);
    failing.thrown.put("AssertionError: boom", 1L);
    Node middle = node("s.Step#go", 1, 500_000);
    middle.addChild(failing);
    middle.thrown.put("AssertionError: boom", 1L);
    Node fine = node("s.Other#work", 4, 100_000);
    fine.addChild(node("s.Util#help", 4, 50_000));
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(middle);
    root.addChild(fine);
    Path raw = record(root);

    String output = run("tree", "T#run", "--raw", raw.toString(), "--thrown-only", "true");

    assertThat(output).contains("s.Step#go", "s.Stage#run", "!! threw AssertionError: boom");
    assertThat(output).doesNotContain("s.Other#work").doesNotContain("Util#help");
  }

  @Test
  void thrownOnlyReportsWhenNothingBelowTheMethodThrew() throws IOException {
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(node("s.Other#work", 4, 100_000));
    Path raw = record(root);

    String output = run("tree", "T#run", "--raw", raw.toString(), "--thrown-only", "true");

    assertThat(output).isEqualTo("no recorded call matches T#run with an exception below it\n");
  }

  private Path record(Node root) throws IOException {
    Path raw = directory.resolve("raw");
    Files.createDirectories(raw);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(root.id, root);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    return raw;
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }

  private static String run(String... argv) throws IOException {
    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    DynamicQuery.run(argv, new PrintStream(captured, true, StandardCharsets.UTF_8));
    return captured.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }
}
