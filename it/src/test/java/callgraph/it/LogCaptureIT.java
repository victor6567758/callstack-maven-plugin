package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The log events of the tests, written in full to a .log file next to the report of each test
 * class, on a sample whose tests log through SLF4J. The sample runs on Logback (its appender call is
 * probed) and on slf4j-simple (the SLF4J call sites are probed); both must give the same events,
 * each once.
 */
class LogCaptureIT extends AbstractPluginIT {
  private static final String TEST_JVM = "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java";
  private static final String LOG = "target/callgraph/dynamic/report/sample/OrdersTest.log";
  private static final String REPORT = "target/callgraph/dynamic/report/sample/OrdersTest.md";
  private static final String TIME = "\\d\\d:\\d\\d:\\d\\d\\.\\d{3}";

  @ParameterizedTest(name = "backend {0}")
  @ValueSource(strings = {"logback", "simple"})
  void infoWarnAndErrorEventsAreWrittenOnceWithTheMethodThatLoggedThem(String backend)
      throws Exception {
    Path project = prepare("sample-logs", "logs-" + backend);

    MavenResult result = mvn(project, "callgraph:dynamic", "-P" + backend, TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    String log = read(project, LOG);
    assertThat(log).containsPattern(line("INFO ", "main", "sample.Orders#total", "processing 2 amounts"));
    assertThat(log).containsPattern(line("WARN ", "main", "sample.Orders#total", "negative amount -2"));
    assertThat(log).containsPattern(line("ERROR", "main", "sample.Orders#save", "cannot save"));
    assertThat(log.lines().filter(text -> text.contains("processing 2 amounts")).count())
        .as("each event once, whichever probe saw it, in\n" + log).isEqualTo(1);
    assertThat(log).as("DEBUG is below the default level").doesNotContain(" DEBUG ");
  }

  @ParameterizedTest(name = "backend {0}")
  @ValueSource(strings = {"logback", "simple"})
  void anExceptionIsWrittenWithItsFullStackTraceAfterTheLine(String backend) throws Exception {
    Path project = prepare("sample-logs", "logs-trace-" + backend);

    MavenResult result = mvn(project, "callgraph:dynamic", "-P" + backend, TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, LOG)).containsPattern(
        line("ERROR", "main", "sample.Orders#save", "cannot save") + "\n"
            + "java\\.lang\\.IllegalStateException: db down\n"
            + "\tat sample\\.Orders\\.save\\(Orders\\.java:\\d+\\)");
  }

  @Test
  void eventsOfOtherThreadsWhileTheTestRanAreInItsLog() throws Exception {
    Path project = prepare("sample-logs", "logs-threads");

    MavenResult result = mvn(project, "callgraph:dynamic", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, LOG)).containsPattern(line("INFO ", "orders-worker",
        "sample.Orders#lambda\\$totalAsync\\$\\d+", "async work on 3 amounts"));
  }

  @Test
  void theReportLinksTheLogFileAndTheIndexMentionsIt() throws Exception {
    Path project = prepare("sample-logs", "logs-links");

    MavenResult result = mvn(project, "callgraph:dynamic", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, REPORT)).contains("## Log events", "from all threads while this class ran",
        "[OrdersTest.log](OrdersTest.log)");
    assertThat(read(project, "target/callgraph/dynamic/report/INDEX.md")).contains(
        "| Test class | Calls | Report | Log events |", "[sample/OrdersTest.md](sample/OrdersTest.md)",
        "(sample/OrdersTest.log)");
  }

  @Test
  void debugEventsAreWrittenWhenTheLevelIsLowered() throws Exception {
    Path project = prepare("sample-logs", "logs-debug");

    MavenResult result =
        mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=DEBUG", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, LOG))
        .containsPattern(line("DEBUG", "main", "sample.Orders#total", "amounts are 2"));
  }

  @Test
  void aBackendThatHasDebugOffWritesNoDebugEventsWhateverTheLevel() throws Exception {
    Path project = prepare("sample-logs", "logs-simple-debug");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Psimple",
        "-Dcallgraph.logs.level=TRACE", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, LOG)).contains("processing 2 amounts").doesNotContain(" DEBUG ");
  }

  @Test
  void warnLevelKeepsOnlyWarningsAndErrors() throws Exception {
    Path project = prepare("sample-logs", "logs-warn");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=WARN", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, LOG)).contains("negative amount -2", "cannot save")
        .doesNotContain(" INFO ");
  }

  @Test
  void levelOffWritesNoLogFileAndWeavesNoLogProbe() throws Exception {
    Path project = prepare("sample-logs", "logs-off");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=OFF", TEST_JVM);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, LOG)).isFalse();
    assertThat(read(project, REPORT)).doesNotContain("Log events");
    assertThat(read(project, "target/callgraph/dynamic/kieker.aop.xml"))
        .doesNotContain("LogProbe", "LogbackProbe", "logback");
  }

  @Test
  void anUnknownLevelFailsBeforeAnythingRuns() throws Exception {
    Path project = prepare("sample-logs", "logs-bad-level");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.logs.level=LOUD");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output())
        .contains("unknown log level LOUD, use OFF, ERROR, WARN, INFO, DEBUG, TRACE");
    assertThat(exists(project, "target")).isFalse();
  }

  /** The regular expression of one line of the log file; the level is padded to five characters. */
  private static String line(String level, String thread, String method, String message) {
    String logger = "sample\\.Orders";
    return "(?m)^" + TIME + " " + level + " \\[" + thread + "\\] " + logger + " \\("
        + method.replace(".", "\\.").replace("\\\\.", "\\.") + "\\) - " + message + "$";
  }
}
