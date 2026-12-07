package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * A multi-module build in the layout Dremio uses: the version comes from ${revision} in
 * .mvn/maven.config, the modules depend on each other, and one module is selected with -pl.
 */
class ReactorIT extends AbstractPluginIT {
  @Test
  void dynamicRunsTheTestsOfOneModuleOfAReactor() throws Exception {
    Path project = installed("reactor-dynamic");

    MavenResult result = mvn(project, "callgraph:dynamic", "-pl", "app", "-Dtest=WelcomeTest",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Tests run: 1, Failures: 0, Errors: 0");
    assertThat(read(project, "app/target/callgraph/dynamic/report/INDEX.md"))
        .contains("# Dynamic call graphs: `app`", "sample.app.WelcomeTest");
    assertThat(read(project, "app/target/callgraph/dynamic/report/sample/app/WelcomeTest.md"))
        .contains("sample.app.Welcome#welcome", "sample.lib.Greeter#greet");
    assertThat(exists(project, "lib/target/callgraph")).isFalse();
  }

  @Test
  void dynamicSkipsTheAggregatorAndRunsEveryModuleWithTests() throws Exception {
    Path project = installed("reactor-dynamic-all");

    MavenResult result = mvn(project, "callgraph:dynamic",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph: skipped sample-multi (pom packaging)");
    assertThat(exists(project, "app/target/callgraph/dynamic/report/INDEX.md")).isTrue();
    assertThat(exists(project, "target/callgraph")).isFalse();
  }

  @Test
  void queryRunsOnceForTheWholeReactorAndFindsTheModuleByItsPathFromTheRoot() throws Exception {
    Path project = installed("reactor-query");
    MavenResult recorded = mvn(project, "callgraph:dynamic", "-pl", "app", "-Dtest=WelcomeTest",
        "-Djvm=" + PluginContainer.JAVA_17 + "/bin/java");
    assertThat(recorded.exitCode()).as(recorded.output()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.source=dynamic",
        "-Dcallgraph.module=app", "-Dcallgraph.method=Greeter#greet$");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Dynamic call stacks reaching `Greeter#greet$`",
        "sample.app.Welcome#welcome");
    assertThat(result.output().split("Dynamic call stacks reaching", -1))
        .as("one result for the reactor, not one per module in\n" + result.output())
        .hasSize(2);
  }

  @Test
  void staticAnalyzesTheModulesAndTheCallsBetweenThem() throws Exception {
    Path project = installed("reactor-static");

    MavenResult result = mvn(project, "callgraph:static", "-Dcallgraph.pullDependencies=true");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, "app/target/classpath.txt")).isTrue();
    assertThat(exists(project, "lib/target/classpath.txt")).isTrue();
    assertThat(exists(project, "target/callgraph/static/report/app/sample/app/Welcome.md")).isTrue();
    assertThat(exists(project, "target/callgraph/static/report/lib/sample/lib/Greeter.md")).isTrue();
    assertThat(read(project, "target/callgraph/static/report/MODULES.md")).contains("`app -> lib`");
  }

  /** Copies the sample and installs its modules, as the siblings of a module must be installed. */
  private Path installed(String run) throws Exception {
    Path project = prepare("sample-multi", run);
    MavenResult result = mvn(project, "install", "-DskipTests");
    assertThat(result.exitCode()).as(result.output()).isZero();
    return project;
  }
}
