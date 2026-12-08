package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.LogEntries;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LogReportsTest {
  private static final String LINE =
      "\\d\\d:\\d\\d:\\d\\d\\.\\d{3} %s \\[%s\\] %s \\(%s\\) - %s";

  @TempDir Path directory;

  @Test
  void everyEventInsideTheSpanOfAClassIsWrittenToItsFileFromAnyThread() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t200");
    events("logs-1.tsv",
        event(100, "main", "INFO", "a.Foo", "a.Foo#run", "at the start", ""),
        event(150, "planner-1", "WARN", "a.Planner", "a.Planner#plan", "on another thread", ""),
        event(200, "main", "ERROR", "a.Foo", "a.Foo#run", "at the end", ""),
        event(201, "main", "INFO", "a.Foo", "a.Foo#run", "too late", ""));

    LogReports.Result result = write(Map.of("a.FooTest", directory.resolve("out/a/FooTest.log")));

    List<String> lines = Files.readAllLines(directory.resolve("out/a/FooTest.log"));
    assertThat(lines).hasSize(3);
    assertThat(lines.get(0)).matches(String.format(LINE, "INFO ", "main", "a.Foo", "a.Foo#run", "at the start"));
    assertThat(lines.get(1)).matches(
        String.format(LINE, "WARN ", "planner-1", "a.Planner", "a.Planner#plan", "on another thread"));
    assertThat(lines.get(2)).matches(String.format(LINE, "ERROR", "main", "a.Foo", "a.Foo#run", "at the end"));
    assertThat(result.eventsByClass()).isEqualTo(Map.of("a.FooTest", 3L));
    assertThat(result.unattached()).isEqualTo(1L);
    assertThat(Files.readAllLines(directory.resolve("out/UNATTACHED.log"))).hasSize(1);
  }

  @Test
  void anEventInTheSpanOfTwoClassesGoesToBoth() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t300", "a.BarTest\t200\t400");
    events("logs-1.tsv", event(250, "main", "INFO", "a.Foo", "a.Foo#run", "shared", ""));

    LogReports.Result result = write(new LinkedHashMap<>(Map.of(
        "a.FooTest", directory.resolve("out/FooTest.log"),
        "a.BarTest", directory.resolve("out/BarTest.log"))));

    assertThat(Files.readAllLines(directory.resolve("out/FooTest.log"))).hasSize(1);
    assertThat(Files.readAllLines(directory.resolve("out/BarTest.log"))).hasSize(1);
    assertThat(result.unattached()).isZero();
  }

  @Test
  void aStackTraceFollowsTheLineOfItsEventWithItsOwnLines() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t200");
    events("logs-1.tsv", event(150, "main", "ERROR", "a.Foo", "a.Foo#save", "cannot save",
        "java.lang.IllegalStateException: db down\n\tat a.Foo.save(Foo.java:7)"));

    write(Map.of("a.FooTest", directory.resolve("out/FooTest.log")));

    List<String> lines = Files.readAllLines(directory.resolve("out/FooTest.log"));
    assertThat(lines).hasSize(3);
    assertThat(lines.get(1)).isEqualTo("java.lang.IllegalStateException: db down");
    assertThat(lines.get(2)).isEqualTo("\tat a.Foo.save(Foo.java:7)");
  }

  @Test
  void eventsKeepTheirOrderAcrossMoreThanOneFlush() throws IOException {
    window("windows-1.tsv", "a.FooTest\t0\t1000000");
    String[] lines = new String[3000];
    for (int i = 0; i < lines.length; i++) {
      lines[i] = event(i, "main", "INFO", "a.Foo", "a.Foo#run", "message " + "x".repeat(2000) + i, "");
    }
    events("logs-1.tsv", lines);

    write(Map.of("a.FooTest", directory.resolve("out/FooTest.log")));

    List<String> written = Files.readAllLines(directory.resolve("out/FooTest.log"));
    assertThat(written).hasSize(3000);
    assertThat(written.get(0)).endsWith("x" + "0");
    assertThat(written.get(2999)).endsWith("x2999");
  }

  @Test
  void spansOfSeveralJvmsAreMergedToTheEarliestStartAndLatestEnd() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t200");
    window("windows-2.tsv", "a.FooTest\t300\t400");

    assertThat(LogReports.readWindows(directory.resolve("raw")).get("a.FooTest"))
        .containsExactly(100L, 400L);
  }

  @Test
  void aTruncationNoteInTheRecordingIsReported() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t200");
    events("logs-1.tsv", "#\ttruncated after 5 events");

    assertThat(write(Map.of("a.FooTest", directory.resolve("out/FooTest.log"))).truncated()).isTrue();
  }

  @Test
  void noEventsMeansNoFiles() throws IOException {
    window("windows-1.tsv", "a.FooTest\t100\t200");

    LogReports.Result result = write(Map.of("a.FooTest", directory.resolve("out/FooTest.log")));

    assertThat(result.eventsByClass()).isEmpty();
    assertThat(Files.exists(directory.resolve("out/FooTest.log"))).isFalse();
    assertThat(Files.exists(directory.resolve("out/UNATTACHED.log"))).isFalse();
  }

  private LogReports.Result write(Map<String, Path> files) throws IOException {
    return LogReports.write(directory.resolve("raw"), files, directory.resolve("out/UNATTACHED.log"));
  }

  private void window(String name, String... lines) throws IOException {
    Files.createDirectories(directory.resolve("raw"));
    Files.write(directory.resolve("raw").resolve(name), List.of(lines));
  }

  private void events(String name, String... lines) throws IOException {
    Files.createDirectories(directory.resolve("raw"));
    Files.write(directory.resolve("raw").resolve(name), List.of(lines));
  }

  private static String event(long time, String thread, String level, String logger, String method,
      String message, String throwable) {
    return LogEntries.format(time, 1_700_000_000_000L + time, thread, level, logger, method, message,
        throwable);
  }
}
