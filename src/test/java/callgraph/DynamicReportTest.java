package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicReportTest {
  @TempDir Path root;
  private Path module;
  private Path raw;
  private Path report;

  @BeforeEach
  void recordCallsAndBuildReport() throws IOException {
    module = root.resolve("mod");
    raw = module.resolve("target/callgraph/dynamic/raw");
    report = module.resolve("target/callgraph/dynamic/report");
    Files.createDirectories(raw);

    Node util = node("a.Util#help", 2, 2_000);
    util.thrown.put("AssertionError: boom", 2L);
    Node service = node("a.Service#work", 2, 4_000);
    service.addChild(util);
    service.addChild(node("a.Service#<clinit>", 1, 100));
    Node test = node("a.FooTest#testOne", 1, 9_000);
    test.addChild(service);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(test.id, test);
    roots.put("a.Planner#plan", node("a.Planner#plan", 3, 1_000));
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    Files.write(raw.resolve("libraries-1.tsv"), List.of("lib.Builder\torg.lib:lib-core:1.0"));

    DynamicReport.main(new String[] {"--root", root.toString(), "--module-dir", module.toString()});
  }

  @Test
  void indexListsTestClassesOtherEntryClassesAndLibraries() throws IOException {
    assertThat(Files.readString(report.resolve("INDEX.md"))).isEqualTo(String.join("\n",
        "# Dynamic call graphs: `mod`",
        "",
        "Query any method across all recorded calls, including threads the tests did not start (planner, executors):",
        "`java -cp <callgraph.jar> callgraph.DynamicQuery stacks|tree PATTERN --module-dir DIR`",
        "",
        "| Test class | Calls | Report |",
        "|---|---:|---|",
        "| `a.FooTest` | 4 | [a/FooTest.md](a/FooTest.md) |",
        "",
        "## Entry classes that are not test classes (other threads)",
        "",
        "Planner, RPC and executor work runs on threads the test did not start; each such thread is its own entry point. Hot methods across them: [THREADS.md](THREADS.md). Call trees: `DynamicQuery` or `--include-other true`.",
        "",
        "| Recorded calls | Entry class |",
        "|---:|---|",
        "| 3 | `a.Planner` |",
        "",
        "## Libraries seen in the recorded calls",
        "",
        "| Artifact (group:artifact:version) | Classes |",
        "|---|---:|",
        "| `org.lib:lib-core:1.0` | 1 |",
        ""));
  }

  @Test
  void testClassReportShowsTreeWithCountsAndExceptionsAndHidesStaticInitializers()
      throws IOException {
    String markdown = Files.readString(report.resolve("a/FooTest.md"));

    assertThat(markdown).contains(
        "- Entry methods: 1, traces: 1, recorded calls: 4",
        "### `testOne`",
        "a.Service#work  x2  [4 us]\n  a.Util#help  x2  [2 us]  !! threw AssertionError: boom (all 2 calls)\n");
    assertThat(markdown).doesNotContain("<clinit>");
  }

  @Test
  void nonTestClassesGetNoReportUnlessAsked() {
    assertThat(report.resolve("a/Planner.md")).doesNotExist();
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }
}
