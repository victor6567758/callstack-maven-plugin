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
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicQueryTest {
  @TempDir Path directory;
  private Path raw;

  @BeforeEach
  void writeRecordedCalls() throws IOException {
    raw = directory.resolve("raw");
    Files.createDirectories(raw);
    Node aggregate = node("lib.Builder#aggregate", 2, 500_000);
    aggregate.thrown.put("AssertionError: type mismatch", 2L);
    Node rule = node("a.Rule#onMatch", 2, 1_500_000);
    rule.addChild(aggregate);
    rule.addChild(node("lib.Builder#field", 4, 4_000));
    Node planner = node("a.Planner#plan", 1, 2_000_000);
    planner.addChild(rule);
    planner.addChild(node("a.Other#helper", 1, 1_000));
    Node test = node("t.TestX#run", 1, 3_000_000);
    test.addChild(planner);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(test.id, test);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    Files.write(raw.resolve("libraries-1.tsv"),
        List.of("lib.Builder\torg.lib:lib-core:1.0"));
  }

  @Test
  void stacksListFramesOutermostFirstWithLibraryAndException() throws IOException {
    String output = run("stacks", "Builder#aggregate", "--raw", raw.toString());

    assertThat(output).isEqualTo(String.join("\n",
        "Dynamic call stacks reaching `Builder#aggregate`: 1 distinct path(s), showing 1 (most called first)",
        "",
        "stack 1 (4 frames, outermost first):",
        "  1. t.TestX#run  [3.0 ms]",
        "  2. a.Planner#plan  [2.0 ms]",
        "  3. a.Rule#onMatch  x2  [1.5 ms]",
        "  4. lib.Builder#aggregate  x2  [500 us]  {lib-core}  !! threw AssertionError: type mismatch (all 2 calls)",
        "",
        "Libraries in this output ({name} on a frame):",
        "  org.lib:lib-core:1.0",
        ""));
  }

  @Test
  void onlyHidesFramesOutsideThePrefixes() throws IOException {
    String output = run("stacks", "Builder#aggregate", "--raw", raw.toString(), "--only", "a.,lib.");

    assertThat(output).contains(String.join("\n",
        "stack 1 (4 frames, outermost first):",
        "     ... 1 frame(s) hidden by --only",
        "  1. a.Planner#plan  [2.0 ms]",
        ""));
    assertThat(output).doesNotContain("t.TestX#run");
  }

  @Test
  void treeCollapsesLeafCallsIntoOneLine() throws IOException {
    String output = run("tree", "Rule#onMatch", "--raw", raw.toString());

    assertThat(output).isEqualTo(String.join("\n",
        "Dynamic call trees below `Rule#onMatch`: 1 distinct path(s), showing 1 (most called first)",
        "",
        "tree 1, reached through 2 frame(s):",
        "  a.Rule#onMatch  x2  [1.5 ms]",
        "    lib.Builder#aggregate  x2  [500 us]  {lib-core}  !! threw AssertionError: type mismatch (all 2 calls)",
        "    leaves: Builder#field x4",
        "",
        "Libraries in this output ({name} on a frame):",
        "  org.lib:lib-core:1.0",
        ""));
  }

  @Test
  void expandLeavesPrintsEveryCall() throws IOException {
    String output = run("tree", "Planner#plan", "--raw", raw.toString(), "--expand-leaves", "true");

    assertThat(output).contains("      lib.Builder#field  x4  [4 us]  {lib-core}\n");
    assertThat(output).contains("    a.Other#helper  [1 us]\n");
    assertThat(output).doesNotContain("leaves:");
  }

  @Test
  void unknownMethodAndEmptyFolderAreReported() throws IOException {
    assertThat(run("stacks", "Nothing#here", "--raw", raw.toString()))
        .isEqualTo("no recorded call matches Nothing#here\n");
    assertThat(run("stacks", "x", "--raw", directory.resolve("empty").toString()))
        .isEqualTo("no recorded calls in " + directory.resolve("empty") + "\n");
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
