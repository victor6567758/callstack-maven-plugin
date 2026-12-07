package callgraph.report;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.model.CallNode;
import callgraph.model.CallTree;
import callgraph.model.ClassReport;
import callgraph.model.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkdownRendererSharedBudgetTest {
  @Test
  void everyEntryMethodGetsItsShareOfTheLineBudget() {
    CallTree setup = tree("init", leaf("s.A#a"), leaf("s.B#b"), leaf("s.C#c"), leaf("s.D#d"));
    CallTree test = tree("testOne", leaf("t.X#x"), leaf("t.Y#y"), leaf("t.Z#z"));

    String markdown = new MarkdownRenderer(12, 4).render(report(setup, test));

    assertThat(markdown).contains("s.A#a  [1 us]\ns.B#b  [1 us]\n```\n");
    assertThat(markdown).doesNotContain("s.C#c");
    assertThat(markdown).contains("### `testOne` (9 us)\n\n```\nt.X#x  [1 us]\nt.Y#y  [1 us]\n```\n");
    assertThat(markdown).contains("Call trees stop after 2 lines per entry method.");
  }

  @Test
  void libraryCallsCarryTheArtifactNameAndTheVersionsAreListed() {
    CallNode builder = new CallNode("lib.Builder#go", 1, 1_000, "org.lib:lib-core:1.0",
        List.of(), List.of());
    CallNode own = new CallNode("a.Own#run", 1, 1_000, List.of(builder));

    String markdown = new MarkdownRenderer(12).render(report(tree("test", own)));

    assertThat(markdown).contains("a.Own#run  [1 us]\n  lib.Builder#go  [1 us]  {lib-core}\n");
    assertThat(markdown).contains(
        "## Libraries in these trees\n\n`{name}` on a call is the library it belongs to.\n\n"
            + "- `org.lib:lib-core:1.0`\n");
  }

  @Test
  void noLibrarySectionWhenNoCallHasALibrary() {
    String markdown = new MarkdownRenderer(12).render(report(tree("test", leaf("a.Own#run"))));

    assertThat(markdown).doesNotContain("Libraries in these trees");
  }

  private static CallNode leaf(String id) {
    return new CallNode(id, 1, 1_000, List.of());
  }

  private static CallTree tree(String entry, CallNode... children) {
    return new CallTree(entry, 1, 9_000, List.of(children));
  }

  private static ClassReport report(CallTree... trees) {
    return new ClassReport(Kind.DYNAMIC, "a.T", "m", null, List.of(), List.of(), List.of(),
        List.of(), List.of(trees));
  }
}
