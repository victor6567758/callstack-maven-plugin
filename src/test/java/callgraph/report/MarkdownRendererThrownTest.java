package callgraph.report;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.ClassReport;
import callgraph.model.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownRendererThrownTest {
  @Test
  void callThatEndedWithAnExceptionIsMarked() {
    CallNode failing = new CallNode("lib.Builder#aggregate", 1, 5_000,
        List.of("AssertionError: type mismatch"), List.of());
    CallTree tree = new CallTree("test()", 1, 9_000, List.of(failing));
    ClassReport report = new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(),
        List.of(), List.of(), List.of(tree));

    String markdown = new MarkdownRenderer(12).render(report);

    assertThat(markdown)
        .contains("lib.Builder#aggregate  [5 us]  !! threw AssertionError: type mismatch\n");
  }
}
