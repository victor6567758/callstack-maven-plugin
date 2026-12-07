package callgraph.report;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.ClassReport;
import callgraph.model.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownRendererLimitTest {
  private static final List<CallNode> FIVE_CALLS = List.of(
      leaf("n.A#a"), leaf("n.B#b"), leaf("n.C#c"), leaf("n.D#d"), leaf("n.E#e"));

  @Test
  void treesStopAtTheLineLimitAndSayHowToSeeMore() {
    String markdown = new MarkdownRenderer(12, 3).render(report(FIVE_CALLS));

    assertThat(markdown).contains("n.A#a  [1 us]\nn.B#b  [1 us]\nn.C#c  [1 us]\n```\n");
    assertThat(markdown).doesNotContain("n.D#d");
    assertThat(markdown).contains("Call trees stop after 3 lines per entry method.", "callgraph.DynamicQuery tree");
  }

  @Test
  void shortTreesAreNotCutAndCarryNoNote() {
    String markdown = new MarkdownRenderer(12, 10).render(report(FIVE_CALLS));

    assertThat(markdown).contains("n.E#e  [1 us]\n");
    assertThat(markdown).doesNotContain("Call trees stop");
  }

  @Test
  void limitIsPerReportNotRemembered() {
    MarkdownRenderer renderer = new MarkdownRenderer(12, 3);
    renderer.render(report(FIVE_CALLS));

    assertThat(renderer.render(report(List.of(leaf("n.A#a"), leaf("n.B#b")))))
        .doesNotContain("Call trees stop");
  }

  private static CallNode leaf(String id) {
    return new CallNode(id, 1, 1_000, List.of());
  }

  private static ClassReport report(List<CallNode> children) {
    return new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(), List.of(),
        List.of(), List.of(new CallTree("test", 1, 9_000, children)));
  }
}
