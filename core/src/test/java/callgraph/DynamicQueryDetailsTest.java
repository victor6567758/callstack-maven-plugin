package callgraph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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

  @Test
  void treeShowsTheLogEventsUnderTheirCallLine() throws IOException {
    Node step = node("s.Step#go", 1, 500_000);
    step.addLog("WARN s.Step: slow", 3);
    step.addLog("INFO s.Step: hi", 1);
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(step);
    Path raw = record(root);

    String output = run("tree", "T#run", "--raw", raw.toString());

    assertThat(output).contains("      >> log WARN s.Step: slow  x3\n", "      >> log INFO s.Step: hi\n");
  }

  @Test
  void stacksShowTheLogEventsOfAFrame() throws IOException {
    Node step = node("s.Step#go", 1, 500_000);
    step.addLog("WARN s.Step: slow", 1);
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(step);
    Path raw = record(root);

    String output = run("stacks", "Step#go", "--raw", raw.toString());

    assertThat(output).contains("  2. s.Step#go  [500 us]\n     >> log WARN s.Step: slow\n");
  }

  @Test
  void logsCommandKeepsOnlyTheBranchesWithLogEvents() throws IOException {
    Node withLogs = node("s.A#work", 1, 100_000);
    withLogs.addLog("INFO s.A: working", 1);
    Node quiet = node("s.B#work", 1, 100_000);
    Node deepLogs = node("s.D#work", 1, 100_000);
    deepLogs.addLog("ERROR s.D: failed", 1);
    Node middle = node("s.C#work", 1, 100_000);
    middle.addChild(deepLogs);
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(withLogs);
    root.addChild(quiet);
    root.addChild(middle);
    Path raw = record(root);

    String output = run("logs", "T#run", "--raw", raw.toString());

    assertThat(output).startsWith("Log events at and below `T#run`: 1 distinct path(s), showing 1");
    assertThat(output).contains("s.A#work", ">> log INFO s.A: working", "s.C#work", "s.D#work",
        ">> log ERROR s.D: failed");
    assertThat(output).doesNotContain("s.B#work");
  }

  @Test
  void levelDropsTheLowerEventsAndTheBranchesThatOnlyHadThose() throws IOException {
    Node info = node("s.A#work", 1, 100_000);
    info.addLog("INFO s.A: working", 1);
    Node warn = node("s.B#work", 1, 100_000);
    warn.addLog("INFO s.B: working", 1);
    warn.addLog("WARN s.B: slow", 1);
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(info);
    root.addChild(warn);
    Path raw = record(root);

    String output = run("logs", "T#run", "--raw", raw.toString(), "--level", "WARN");

    assertThat(output).contains(">> log WARN s.B: slow");
    assertThat(output).doesNotContain("s.A#work").doesNotContain("INFO");
  }

  @Test
  void grepKeepsTheEventsThatMatch() throws IOException {
    Node step = node("s.A#work", 1, 100_000);
    step.addLog("INFO s.A: opened file x", 1);
    step.addLog("INFO s.A: closed file x", 1);
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(step);
    Path raw = record(root);

    String output = run("logs", "T#run", "--raw", raw.toString(), "--grep", "opened");

    assertThat(output).contains(">> log INFO s.A: opened file x").doesNotContain("closed");
  }

  @Test
  void logsCommandSaysWhenNothingWasLogged() throws IOException {
    Node root = node("t.T#run", 1, 1_000_000);
    root.addChild(node("s.A#work", 1, 100_000));
    Path raw = record(root);

    String output = run("logs", "T#run", "--raw", raw.toString());

    assertThat(output).isEqualTo("no recorded call matches T#run with a log event at or below it\n");
  }

  @Test
  void unknownLevelIsRejected() throws IOException {
    Node root = node("t.T#run", 1, 1_000_000);
    root.addLog("INFO t.T: x", 1);
    Path raw = record(root);

    assertThatThrownBy(() -> run("logs", "T#run", "--raw", raw.toString(), "--level", "LOUD"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("unknown level LOUD");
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
