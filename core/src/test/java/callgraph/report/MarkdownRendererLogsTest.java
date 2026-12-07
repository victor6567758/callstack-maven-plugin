package callgraph.report;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.ClassReport;
import callgraph.model.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownRendererLogsTest {
  @Test
  void logEventsOfACallAreListedUnderItsLine() {
    CallNode step = new CallNode("s.Step#go", 1, 5_000, null, List.of(),
        List.of("WARN s.Step: slow  x3", "INFO s.Step: hi"), List.of());
    CallTree tree = new CallTree("test()", 1, 9_000, List.of(step));
    ClassReport report = new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(),
        List.of(), List.of(), List.of(tree));

    String markdown = new MarkdownRenderer(12).render(report);

    assertThat(markdown).contains(String.join("\n",
        "s.Step#go  [5 us]",
        "  >> log WARN s.Step: slow  x3",
        "  >> log INFO s.Step: hi",
        ""));
  }

  @Test
  void logLinesCountAgainstTheLineBudgetOfTheTree() {
    CallNode step = new CallNode("s.Step#go", 1, 5_000, null, List.of(),
        List.of("INFO s.Step: one", "INFO s.Step: two", "INFO s.Step: three"), List.of());
    CallTree tree = new CallTree("test()", 1, 9_000, List.of(step));
    ClassReport report = new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(),
        List.of(), List.of(), List.of(tree));

    String markdown = new MarkdownRenderer(12, 3).render(report);

    assertThat(markdown).contains("one", "two").doesNotContain("three")
        .contains("Call trees stop after 3 lines per entry method");
  }
}
