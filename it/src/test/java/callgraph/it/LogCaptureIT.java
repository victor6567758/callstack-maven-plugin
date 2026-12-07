package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Log events recorded with the calls that logged them, on a sample whose tests log through SLF4J.
 * The sample runs on Logback (its appender call is probed) and on slf4j-simple (the SLF4J call
 * sites are probed); both must give the same events, each once.
 */
class LogCaptureIT extends AbstractPluginIT {
  private static final String TEST_JVM = "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java";
  private static final String TOTAL_REPORT =
      "target/callgraph/dynamic/report/sample/OrdersTest.md";

  @ParameterizedTest(name = "backend {0}")
  @ValueSource(strings = {"logback", "simple"})
  void infoWarnAndErrorEventsAreRecordedWithTheCallThatLoggedThem(String backend) throws Exception {
    Path project = prepare("sample-logs", "logs-" + backend);

    MavenResult result = mvn(project, "callgraph:dynamic", "-P" + backend, TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    String report = read(project, TOTAL_REPORT);
    assertThat(report).contains(
        ">> log INFO sample.Orders: processing 2 amounts\n",
        ">> log WARN sample.Orders: negative amount -2\n",
        ">> log ERROR sample.Orders: cannot save [IllegalStateException: db down]\n");
    assertThat(report).as("each event once, whichever probe saw it")
        .doesNotContain("processing 2 amounts  x").doesNotContain("negative amount -2  x");
    assertThat(report).as("DEBUG is below the default level").doesNotContain(">> log DEBUG");
  }

  @Test
  void aLogEventAppearsUnderTheMethodThatLoggedIt() throws Exception {
    Path project = prepare("sample-logs", "logs-placement");
    assertThat(mvn(project, "callgraph:dynamic", TEST_JVM).exitCode()).isZero();

    String report = read(project, TOTAL_REPORT);

    assertThat(report).containsPattern(
        "sample\\.Orders#total  \\[[^\\]]*\\]\n"
            + "  >> log INFO sample\\.Orders: processing 2 amounts\n"
            + "  >> log WARN sample\\.Orders: negative amount -2\n");
    assertThat(report).containsPattern(
        "sample\\.Orders#save  \\[[^\\]]*\\]\n"
            + "  >> log ERROR sample\\.Orders: cannot save \\[IllegalStateException: db down\\]\n");
  }

  @Test
  void debugEventsAreRecordedWhenTheLevelIsLowered() throws Exception {
    Path project = prepare("sample-logs", "logs-debug");

    MavenResult result =
        mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=DEBUG", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, TOTAL_REPORT)).contains(">> log DEBUG sample.Orders: amounts are 2\n");
  }

  @Test
  void aBackendThatHasDebugOffRecordsNoDebugEventsWhateverTheLevel() throws Exception {
    Path project = prepare("sample-logs", "logs-simple-debug");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Psimple",
        "-Dcallgraph.logs.level=TRACE", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, TOTAL_REPORT)).contains(">> log INFO sample.Orders: processing 2 amounts")
        .doesNotContain(">> log DEBUG");
  }

  @Test
  void warnLevelKeepsOnlyWarningsAndErrors() throws Exception {
    Path project = prepare("sample-logs", "logs-warn");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=WARN", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, TOTAL_REPORT))
        .contains(">> log WARN sample.Orders: negative amount -2", ">> log ERROR sample.Orders: cannot save")
        .doesNotContain(">> log INFO");
  }

  @Test
  void levelOffRecordsNoLogEventsAndWeavesNoLogProbe() throws Exception {
    Path project = prepare("sample-logs", "logs-off");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=OFF", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, TOTAL_REPORT)).contains("sample.Orders#total").doesNotContain(">> log");
    assertThat(read(project, "target/callgraph/dynamic/kieker.aop.xml"))
        .doesNotContain("LogProbe", "LogbackProbe", "logback");
  }

  @Test
  void anUnknownLevelFailsBeforeAnythingRuns() throws Exception {
    Path project = prepare("sample-logs", "logs-bad-level");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=LOUD");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output()).contains("unknown log level LOUD, use OFF, ERROR, WARN, INFO, DEBUG, TRACE");
    assertThat(exists(project, "target")).isFalse();
  }

  @Test
  void queryLogsShowsTheEventsAtAndBelowAMethod() throws Exception {
    Path project = prepare("sample-logs", "logs-query");
    assertThat(mvn(project, "callgraph:dynamic", TEST_JVM).exitCode()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=logs", "-Dcallgraph.method=OrdersTest#totalAdds");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Log events at and below `OrdersTest#totalAdds`",
        "sample.Orders#total", ">> log INFO sample.Orders: processing 2 amounts",
        ">> log WARN sample.Orders: negative amount -2");
    assertThat(result.output()).doesNotContain("cannot save");
  }

  @Test
  void queryLogsFiltersByLevelAndText() throws Exception {
    Path project = prepare("sample-logs", "logs-query-filter");
    assertThat(mvn(project, "callgraph:dynamic", TEST_JVM).exitCode()).isZero();

    MavenResult byLevel = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=logs", "-Dcallgraph.method=Orders#total", "-Dcallgraph.level=WARN");
    MavenResult byText = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=logs", "-Dcallgraph.method=Orders#total", "-Dcallgraph.grep=processing");

    assertThat(byLevel.output()).contains(">> log WARN sample.Orders: negative amount -2")
        .doesNotContain("processing");
    assertThat(byText.output()).contains(">> log INFO sample.Orders: processing 2 amounts")
        .doesNotContain("negative amount");
  }

  @Test
  void queryLogsSaysWhenAMethodHasNoLogEvents() throws Exception {
    Path project = prepare("sample-logs", "logs-query-none");
    assertThat(mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=OFF", TEST_JVM).exitCode())
        .isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=logs", "-Dcallgraph.method=Orders#total");

    assertThat(result.output())
        .contains("no recorded call matches Orders#total with a log event at or below it");
  }

  @Test
  void queryTreeShowsTheLogEventsUnderTheirCall() throws Exception {
    Path project = prepare("sample-logs", "logs-query-tree");
    assertThat(mvn(project, "callgraph:dynamic", TEST_JVM).exitCode()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=tree", "-Dcallgraph.method=OrdersTest#saveLogs");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output())
        .contains(">> log ERROR sample.Orders: cannot save [IllegalStateException: db down]");
  }
}
