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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicReportLibrariesTest {
  @TempDir Path root;

  @Test
  void classReportTagsLibraryCallsAndListsTheArtifactVersions() throws IOException {
    Path module = root.resolve("mod");
    Path raw = module.resolve("target/callgraph/dynamic/raw");
    Files.createDirectories(raw);
    Node builder = node("lib.Builder#go", 1, 1_000);
    Node test = node("a.FooTest#testOne", 1, 5_000);
    test.addChild(builder);
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(test.id, test);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    Files.write(raw.resolve("libraries-1.tsv"), List.of("lib.Builder\torg.lib:lib-core:1.0"));

    DynamicReport.main(new String[] {"--root", root.toString(), "--module-dir", module.toString()});

    String markdown = Files.readString(module.resolve("target/callgraph/dynamic/report/a/FooTest.md"));
    assertThat(markdown).contains("lib.Builder#go  [1 us]  {lib-core}\n");
    assertThat(markdown).contains("- `org.lib:lib-core:1.0`\n");
  }

  private static Node node(String id, long calls, long nanos) {
    Node node = new Node(id);
    node.calls = calls;
    node.nanos = nanos;
    return node;
  }
}
