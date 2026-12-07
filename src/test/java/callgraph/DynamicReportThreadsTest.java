package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicReportThreadsTest {
  @TempDir Path root;
  private Path report;

  @BeforeEach
  void recordPlannerThread() throws IOException {
    Path module = root.resolve("mod");
    Path raw = module.resolve("target/callgraph/dynamic/raw");
    report = module.resolve("target/callgraph/dynamic/report");
    Files.createDirectories(raw);
    Node field = node("lib.Builder#field", 8, 1_000);
    Node rule = node("a.Rule#fire", 6, 6_000);
    rule.addChild(field);
    Node planner = node("a.Planner#plan", 1, 10_000);
    planner.addChild(rule);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(planner.id, planner);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);

    DynamicReport.main(new String[] {"--root", root.toString(), "--module-dir", module.toString()});
  }

  @Test
  void hottestMethodsAreRankedBySelfTimeWithoutTheirCallees() throws IOException {
    assertThat(Files.readString(report.resolve("THREADS.md"))).contains(String.join("\n",
        "| Self time | Calls | Method |",
        "|---:|---:|---|",
        "| 5 us | 6 | `a.Rule#fire` |",
        "| 1 us | 8 | `lib.Builder#field` |",
        "",
        "## Most called methods"));
  }

  @Test
  void methodsCalledFewerThanFiveTimesAreLeftOutOfTheSelfTimeTable() throws IOException {
    String markdown = Files.readString(report.resolve("THREADS.md"));
    String selfTimeTable = markdown.substring(
        markdown.indexOf("## Hottest methods by self time"), markdown.indexOf("## Most called"));

    assertThat(selfTimeTable).contains("Methods called at least 5 times");
    assertThat(selfTimeTable).doesNotContain("a.Planner#plan");
  }

  @Test
  void mostCalledMethodsAreRankedByCalls() throws IOException {
    assertThat(Files.readString(report.resolve("THREADS.md"))).contains(String.join("\n",
        "## Most called methods",
        "",
        "| Calls | Method |",
        "|---:|---|",
        "| 8 | `lib.Builder#field` |",
        "| 6 | `a.Rule#fire` |",
        "| 1 | `a.Planner#plan` |",
        ""));
  }

  @Test
  void entryClassesAreListedAndIndexLinksToThePage() throws IOException {
    assertThat(Files.readString(report.resolve("THREADS.md")))
        .contains("| 15 | `a.Planner` |");
    assertThat(Files.readString(report.resolve("INDEX.md"))).contains("[THREADS.md](THREADS.md)");
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }
}
