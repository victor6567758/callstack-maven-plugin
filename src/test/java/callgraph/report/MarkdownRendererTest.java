package callgraph.report;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.model.CallEntry;
import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.CallerEntry;
import callgraph.model.ClassReport;
import callgraph.model.EdgeSummary;
import callgraph.model.Kind;
import callgraph.model.MethodDetail;
import callgraph.model.MethodSummary;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownRendererTest {
  @Test
  void staticReportShowsStatisticsCallsAndCallers() {
    MethodDetail detail = new MethodDetail("work(int)", "Service.java", 9,
        List.of(new CallEntry("I#go()", "interface", List.of(10, 11), List.of("Impl#go()"), 3, false),
            new CallEntry("Lib#x()", "static", List.of(12), List.of(), 0, true)),
        0,
        List.of(new CallerEntry("a.Entry#start()", "mod/a", null),
            new CallerEntry("a.Other#go()", null, "I#work()")),
        4);
    ClassReport report = new ClassReport(Kind.STATIC, "a.Service", "mod/a", "Service.java",
        List.of("Methods with calls or callers: 1"),
        List.of(new MethodSummary("work(int)", -1, 2, 2)), List.of(), List.of(detail), List.of());

    String markdown = new MarkdownRenderer(12).render(report);

    assertThat(markdown).contains(
        "# Static call graph: `a.Service`",
        "- Module: `mod/a`",
        "- Methods with calls or callers: 1",
        "- Source: `Service.java`",
        "| Callers | Callees | Method |",
        "| 2 | 2 | `work(int)` |",
        "### `work(int)` (Service.java:9)",
        "- `I#go()` [interface] line 10,11",
        "  - implementations (3): `Impl#go()`, ...",
        "- `Lib#x()` [static] (library code, not expanded) line 12",
        "- `a.Entry#start()` (mod/a)",
        "- `a.Other#go()` via `I#work()`",
        "- ... 4 more");
    assertThat(markdown).doesNotContain("Call trees");
  }

  @Test
  void dynamicReportShowsCountsEdgesAndTrees() {
    CallTree tree = new CallTree("test()", 2, 3_000_000,
        List.of(new CallNode("S#work", 4, 2_000_000,
            List.of(new CallNode("U#help", 4, 5_000, List.of())))));
    ClassReport report = new ClassReport(Kind.DYNAMIC, "a.ServiceTest", "mod/a", null,
        List.of("Entry methods: 1"),
        List.of(new MethodSummary("S#work", 4, 1, 1)),
        List.of(new EdgeSummary("S#work", "U#help", 4, 5_000)), List.of(), List.of(tree));

    String markdown = new MarkdownRenderer(12).render(report);

    assertThat(markdown).contains(
        "# Dynamic call graph: `a.ServiceTest`",
        "| Calls | Callers | Callees | Method |",
        "| 4 | 1 | 1 | `S#work` |",
        "| 4 | 5 us | `S#work` | `U#help` |",
        "### `test()` x2 (3.0 ms)",
        "S#work  x4  [2.0 ms]\n  U#help  x4  [5 us]\n");
    assertThat(markdown).doesNotContain("- Source:");
  }

  @Test
  void treesAreCutAtMaximumDepth() {
    CallNode deep = new CallNode("C#c", 1, 1000, List.of());
    CallNode middle = new CallNode("B#b", 1, 1000, List.of(deep));
    CallTree tree = new CallTree("test()", 1, 1000, List.of(new CallNode("A#a", 1, 1000, List.of(middle))));
    ClassReport report = new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(),
        List.of(), List.of(), List.of(tree));

    String markdown = new MarkdownRenderer(2).render(report);

    assertThat(markdown).contains("A#a  [1 us]\n  B#b  [1 us]\n    ...\n");
    assertThat(markdown).doesNotContain("C#c");
  }

  @Test
  void durationUsesMicrosecondsBelowOneMillisecond() {
    assertThat(MarkdownRenderer.duration(999_000)).isEqualTo("999 us");
    assertThat(MarkdownRenderer.duration(1_500_000)).isEqualTo("1.5 ms");
  }
}
