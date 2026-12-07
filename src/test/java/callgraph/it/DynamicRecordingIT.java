package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The dynamic goal on a sample project whose tests run on different JDKs. The classes are compiled
 * for the same Java as the JVM of the tests, so the recorder must weave and record class files of
 * Java 11, 17 and 21 (the plugin ships AspectJ 1.9.22.1, which reads up to Java 22).
 */
class DynamicRecordingIT extends AbstractPluginIT {
  @ParameterizedTest(name = "the tests run on Java {0}")
  @CsvSource({
    "11, " + PluginContainer.JAVA_11,
    "17, " + PluginContainer.JAVA_17,
    "21, " + PluginContainer.JAVA_21
  })
  void recordsCallsLibrariesAndTheException(int java, String javaHome) throws Exception {
    Path project = prepare("sample-unit", "dynamic-java" + java);

    MavenResult result = mvn(project, "callgraph:dynamic", "-Djvm=" + javaHome + "/bin/java",
        "-Dmaven.compiler.release=" + java);

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(weaverErrors(result.output())).as("weaver errors in\n" + result.output()).isEmpty();
    assertThat(result.output()).doesNotContain("Unsupported class file major version");
    assertThat(result.output()).as("a warning about class file versions in\n" + result.output())
        .doesNotContain("is only known to read up to Java");
    assertThat(read(project, "target/surefire-reports/TEST-sample.ServiceTest.xml"))
        .as("the tests ran on Java " + java)
        .contains("name=\"java.specification.version\" value=\"" + java + "\"");

    assertThat(read(project, "target/callgraph/dynamic/report/INDEX.md"))
        .contains("sample.ServiceTest");
    String serviceTest = read(project, "target/callgraph/dynamic/report/sample/ServiceTest.md");
    assertThat(serviceTest).contains("sample.Service#total", "sample.Calculator#add");
    assertThat(serviceTest).contains("!! threw ArithmeticException: / by zero");
  }

  @Test
  void onlyTheTestsGivenOnTheCommandLineRun() throws Exception {
    Path project = prepare("sample-unit", "dynamic-one-test");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java", "-Dtest=ServiceTest#totalAddsAllValues");

    assertThat(result.exitCode()).as(result.output()).isZero();
    String serviceTest = read(project, "target/callgraph/dynamic/report/sample/ServiceTest.md");
    assertThat(serviceTest).contains("sample.Calculator#add");
    assertThat(serviceTest).doesNotContain("sample.Calculator#divide");
  }

  @Test
  void queryPullsTheCallStacksOfAMethodFromTheRecordedCalls() throws Exception {
    Path project = prepare("sample-unit", "dynamic-query");
    MavenResult recorded = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");
    assertThat(recorded.exitCode()).as(recorded.output()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.method=Calculator#divide");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Dynamic call stacks reaching `Calculator#divide`",
        "sample.Service#share", "!! threw ArithmeticException: / by zero");
  }

  @Test
  void dryRunShowsTheCommandAndChangesNothing() throws Exception {
    Path project = prepare("sample-unit", "dynamic-dry-run");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.dryRun=true",
        "-Dtest=ServiceTest");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph (dry run)", "-javaagent:", "-Dtest=ServiceTest");
    assertThat(exists(project, "target")).isFalse();
  }

  @Test
  void onlyTheIncludedPackagesAreMeasured() throws Exception {
    Path project = prepare("sample-unit", "dynamic-includes");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.includes=no.such.package..*",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph: nothing recorded");
    assertThat(exists(project, "target/callgraph/dynamic/report/INDEX.md")).isFalse();
  }

  @Test
  void aWeaverJarGivenOnTheCommandLineReplacesTheOneThePluginShips() throws Exception {
    Path project = prepare("sample-unit", "dynamic-own-weaver");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.dryRun=true",
        "-Dcallgraph.weaverJar=/opt/my-weaver/aspectjweaver.jar");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("-javaagent:/opt/my-weaver/aspectjweaver.jar");
  }

  @Test
  void dryRunUsesTheWeaverAndTheLibrariesFromThePluginsOwnDependencies() throws Exception {
    Path project = prepare("sample-unit", "dynamic-dry-run-jars");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.dryRun=true");

    assertThat(result.output()).containsPattern("-javaagent:\\S*aspectjweaver-1\\.9\\.22\\.1\\.jar");
    assertThat(result.output()).containsPattern("maven.test.additionalClasspath=\\S*callgraph-maven-plugin\\S*,\\S*kieker-1\\.15\\.2\\.jar,\\S*slf4j-api-1\\.7\\.30\\.jar,\\S*jctools-core-3\\.3\\.0\\.jar");
  }

  @Test
  void failingTestsAreReportedAndDoNotFailTheBuildByDefault() throws Exception {
    Path project = prepare("sample-failing", "dynamic-failing");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Tests run: 2, Failures: 0, Errors: 1");
    assertThat(read(project, "target/callgraph/dynamic/report/sample/ServiceTest.md"))
        .contains("!! threw ArithmeticException: / by zero");
  }

  @Test
  void failOnTestFailureFailsTheBuildButTheReportIsStillWritten() throws Exception {
    Path project = prepare("sample-failing", "dynamic-fail-on-test-failure");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.failOnTestFailure=true",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output()).contains("the test run ended with exit code");
    assertThat(read(project, "target/callgraph/dynamic/report/sample/ServiceTest.md"))
        .contains("!! threw ArithmeticException: / by zero");
  }

  @Test
  void phaseVerifyRunsTheIntegrationTestsToo() throws Exception {
    Path project = prepare("sample-it", "dynamic-verify");

    MavenResult result = mvn(project, "callgraph:dynamic", "-Dcallgraph.phase=verify",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, "target/callgraph/dynamic/report/INDEX.md")).contains("sample.ServiceIT");
    assertThat(read(project, "target/callgraph/dynamic/report/sample/ServiceIT.md"))
        .contains("sample.Calculator#add", "!! threw ArithmeticException: / by zero");
  }

  @Test
  void phaseTestDoesNotRunTheIntegrationTests() throws Exception {
    Path project = prepare("sample-it", "dynamic-test-phase");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph: nothing recorded");
  }

  @Test
  void queryThrownOnlyShowsTheBranchToTheException() throws Exception {
    Path project = prepare("sample-unit", "dynamic-query-thrown");
    MavenResult recorded = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");
    assertThat(recorded.exitCode()).as(recorded.output()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=tree", "-Dcallgraph.method=ServiceTest#", "-Dcallgraph.thrownOnly=true",
        "-Dcallgraph.only=sample.");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("sample.Service#share", "sample.Calculator#divide",
        "!! threw ArithmeticException: / by zero");
    assertThat(result.output()).doesNotContain("Calculator#add");
  }

  @Test
  void aPomThatIgnoresTheArgLinePropertyRecordsNothingWithoutArgLineProperty() throws Exception {
    Path project = prepare("sample-argline", "dynamic-argline-default");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph: nothing recorded");
  }

  @Test
  void argLinePropertyCarriesTheRecorderThroughAPomWithItsOwnArgLine() throws Exception {
    Path project = prepare("sample-argline", "dynamic-argline-property");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Dcallgraph.argLineProperty=test.extra-args",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, "target/callgraph/dynamic/report/sample/ServiceTest.md"))
        .contains("sample.Service#total", "sample.Calculator#add");
  }

  @Test
  void queryTreeShowsWhatAMethodCalled() throws Exception {
    Path project = prepare("sample-unit", "dynamic-query-tree");
    MavenResult recorded = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");
    assertThat(recorded.exitCode()).as(recorded.output()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.command=tree", "-Dcallgraph.method=Service#total", "-Dcallgraph.only=sample.");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Dynamic call trees below `Service#total`",
        "sample.Service#total", "Calculator#add");
  }
}
