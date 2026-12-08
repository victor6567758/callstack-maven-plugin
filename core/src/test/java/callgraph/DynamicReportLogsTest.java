package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.AggregatedTree;
import callgraph.dynamic.AggregatedTree.Node;
import callgraph.dynamic.LogEntries;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class DynamicReportLogsTest {
  @TempDir Path directory;

  @Test
  void eachTestClassGetsALogFileNextToItsReportAndALinkInTheReport() throws IOException {
    Path raw = directory.resolve("raw");
    Files.createDirectories(raw);
    Node root = new Node("t.FooTest#works");
    root.calls = 1;
    root.nanos = 100;
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(root.id, root);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    Files.write(raw.resolve("windows-1.tsv"), List.of("t.FooTest\t100\t200"));
    Files.write(raw.resolve("logs-1.tsv"), List.of(
        LogEntries.format(150, 1_700_000_000_000L, "main", "INFO", "t.Foo", "t.Foo#run", "hello", ""),
        LogEntries.format(900, 1_700_000_001_000L, "main", "INFO", "t.Foo", "t.Foo#run", "after", "")));

    int written = DynamicReport.run(new String[] {"--root", directory.toString(), "--module-dir",
        directory.toString(), "--raw", raw.toString(), "--out", directory.resolve("report").toString()});

    assertThat(written).isEqualTo(1);
    List<String> log = Files.readAllLines(directory.resolve("report/t/FooTest.log"));
    assertThat(log).hasSize(1);
    assertThat(log.get(0)).endsWith("INFO  [main] t.Foo (t.Foo#run) - hello");
    assertThat(Files.readString(directory.resolve("report/t/FooTest.md")))
        .contains("## Log events", "1 log event(s) from all threads", "[FooTest.log](FooTest.log)");
    assertThat(Files.readAllLines(directory.resolve("report/UNATTACHED.log"))).hasSize(1);
    assertThat(Files.readString(directory.resolve("report/INDEX.md"))).contains(
        "| Test class | Calls | Report | Log events |",
        "| `t.FooTest` | 0 | [t/FooTest.md](t/FooTest.md) | [1](t/FooTest.log) |",
        "[UNATTACHED.log](UNATTACHED.log) (1)");
  }

  @Test
  void aReportWithoutLogEventsHasNoLogSectionAndNoLogFile() throws IOException {
    Path raw = directory.resolve("raw");
    Files.createDirectories(raw);
    Node root = new Node("t.FooTest#works");
    root.calls = 1;
    root.nanos = 100;
    Map<String, Node> roots = new LinkedHashMap<>();
    roots.put(root.id, root);
    AggregatedTree.write(raw.resolve("calls-1.tsv"), roots);
    Files.write(raw.resolve("windows-1.tsv"), List.of("t.FooTest\t100\t200"));

    DynamicReport.run(new String[] {"--root", directory.toString(), "--module-dir",
        directory.toString(), "--raw", raw.toString(), "--out", directory.resolve("report").toString()});

    assertThat(Files.readString(directory.resolve("report/t/FooTest.md"))).doesNotContain("Log events");
    assertThat(Files.exists(directory.resolve("report/t/FooTest.log"))).isFalse();
    assertThat(Files.readString(directory.resolve("report/INDEX.md")))
        .contains("| Test class | Calls | Report |").doesNotContain("Log events");
  }
}
