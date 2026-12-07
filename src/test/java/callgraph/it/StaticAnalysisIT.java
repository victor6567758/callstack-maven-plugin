package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** The static goal on a compiled sample (modes, stacks, dry run, dependencies) and the query goal. */
class StaticAnalysisIT extends AbstractPluginIT {
  @Test
  void writesCallsStacksAndThreadInformation() throws Exception {
    Path project = prepare("static-sample", "static");

    MavenResult result = mvn(project, "compile", "callgraph:static");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, "target/callgraph/static/raw/index.tsv")).isTrue();

    String service = read(project, "target/callgraph/static/report/_root/sample/Service.md");
    assertThat(service).contains("### `total(int[])`", "sample.Calculator#add(int,int)");

    String calculator = read(project, "target/callgraph/static/report/_root/sample/Calculator.md");
    assertThat(calculator).contains("Call stacks (outermost first",
        "`sample.Service#total(int[])` :");

    String threads = read(project, "target/callgraph/static/report/THREADS.md");
    assertThat(threads).contains("`sample.Worker#run()`", "`ExecutorService#submit`");
  }

  @Test
  void stackCountOfZeroSwitchesTheStacksOff() throws Exception {
    Path project = prepare("static-sample", "static-no-stacks");

    MavenResult result = mvn(project, "compile", "callgraph:static", "-Dcallgraph.stack.count=0");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, "target/callgraph/static/report/_root/sample/Calculator.md"))
        .doesNotContain("Call stacks (outermost first");
  }

  @Test
  void fullModeAnalyzesTheSampleToo() throws Exception {
    Path project = prepare("static-sample", "static-full");

    MavenResult result = mvn(project, "compile", "callgraph:static", "-Dcallgraph.mode=full");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(read(project, "target/callgraph/static/report/_root/sample/Service.md"))
        .contains("sample.Calculator#add(int,int)");
  }

  @Test
  void unknownModeIsRejected() throws Exception {
    Path project = prepare("static-sample", "static-bad-mode");

    MavenResult result = mvn(project, "compile", "callgraph:static", "-Dcallgraph.mode=wide");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output()).contains("unknown mode wide, use short or full");
  }

  @Test
  void dryRunShowsWhatWouldBeAnalyzedAndChangesNothing() throws Exception {
    Path project = prepare("static-sample", "static-dry-run");

    MavenResult result = mvn(project, "compile", "callgraph:static", "-Dcallgraph.dryRun=true");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("callgraph (dry run): would analyze 1 class folders",
        "(short mode)");
    assertThat(exists(project, "target/callgraph")).isFalse();
  }

  @Test
  void pullDependenciesWritesTheClasspathFileOfTheModule() throws Exception {
    Path project = prepare("static-sample", "static-pull");

    MavenResult result =
        mvn(project, "compile", "callgraph:static", "-Dcallgraph.pullDependencies=true");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, "target/classpath.txt")).isTrue();
  }

  @Test
  void queryPullsTheCallStacksOfAMethodFromTheStaticData() throws Exception {
    Path project = prepare("static-sample", "static-query");
    assertThat(mvn(project, "compile", "callgraph:static").exitCode()).isZero();

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.method=Calculator#add");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("Call stacks reaching sample.Calculator#add(int,int)",
        "sample.Service#total(int[])");
  }

  @Test
  void queryRejectsAnUnknownCommandAndSaysWhatIsAllowed() throws Exception {
    Path project = prepare("static-sample", "static-query-bad");

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.method=Calculator#add",
        "-Dcallgraph.command=tree");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output()).contains("unknown command tree for the static source");
  }

  @Test
  void queryCalleesShowsWhatAMethodCalls() throws Exception {
    Path project = staticData("static-callees");

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.command=callees",
        "-Dcallgraph.method=Service#total");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("sample.Service#total(int[])",
        "-> sample.Calculator#add(int,int)");
  }

  @Test
  void queryCallersShowsWhoCallsAMethod() throws Exception {
    Path project = staticData("static-callers");

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.command=callers",
        "-Dcallgraph.method=Calculator#add");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("<- sample.Service#total(int[])");
  }

  @Test
  void queryListShowsTheMethodsThatMatch() throws Exception {
    Path project = staticData("static-list");

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.command=list",
        "-Dcallgraph.method=Service#");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("sample.Service#total(int[])");
  }

  @Test
  void queryPathShowsTheShortestChainBetweenTwoMethods() throws Exception {
    Path project = staticData("static-path");

    MavenResult result = mvn(project, "callgraph:query", "-Dcallgraph.command=path",
        "-Dcallgraph.method=Service#total", "-Dcallgraph.to=Calculator#add");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(result.output()).contains("path (1 calls):", "1. sample.Service#total(int[])",
        "2. sample.Calculator#add(int,int)");
  }

  @Test
  void excludeLeavesMatchingClassesOutOfTheReports() throws Exception {
    Path project = prepare("static-sample", "static-exclude");

    MavenResult result =
        mvn(project, "compile", "callgraph:static", "-Dcallgraph.exclude=Starter|Worker");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, "target/callgraph/static/report/_root/sample/Service.md")).isTrue();
    assertThat(exists(project, "target/callgraph/static/report/_root/sample/Starter.md")).isFalse();
    assertThat(exists(project, "target/callgraph/static/report/_root/sample/Worker.md")).isFalse();
  }

  @Test
  void outputDirectoryMovesTheResult() throws Exception {
    Path project = prepare("static-sample", "static-output");

    MavenResult result = mvn(project, "compile", "callgraph:static",
        "-Dcallgraph.outputDirectory=/work/static-output/custom");

    assertThat(result.exitCode()).as(result.output()).isZero();
    assertThat(exists(project, "custom/raw/index.tsv")).isTrue();
    assertThat(exists(project, "target/callgraph")).isFalse();
  }

  @Test
  void pulledDependenciesGiveLibraryCallsTheirVersion() throws Exception {
    Path project = prepare("static-libs-sample", "static-libraries");

    MavenResult result =
        mvn(project, "compile", "callgraph:static", "-Dcallgraph.pullDependencies=true");

    assertThat(result.exitCode()).as(result.output()).isZero();
    String greeter = read(project, "target/callgraph/static/report/_root/sample/Greeter.md");
    assertThat(greeter).contains(
        "- Libraries called (artifact, call sites): `org.apache.commons:commons-lang3:3.14.0` (1)",
        "`org.apache.commons.lang3.StringUtils#capitalize(String)` [static] {commons-lang3}");
    assertThat(read(project, "target/callgraph/static/report/INDEX.md"))
        .contains("| `org.apache.commons:commons-lang3:3.14.0` | 1 | 1 |");
  }

  @Test
  void withoutThePulledDependenciesTheLibraryCallHasNoVersion() throws Exception {
    Path project = prepare("static-libs-sample", "static-libraries-unversioned");

    MavenResult result = mvn(project, "compile", "callgraph:static");

    assertThat(result.exitCode()).as(result.output()).isZero();
    String greeter = read(project, "target/callgraph/static/report/_root/sample/Greeter.md");
    assertThat(greeter).contains("`org.apache.commons.lang3.StringUtils#capitalize(String)`",
        "(library code, not expanded)");
    assertThat(greeter).doesNotContain("{commons-lang3}");
  }

  /** Runs the static goal on the sample and returns the project with the generated data. */
  private Path staticData(String run) throws Exception {
    Path project = prepare("static-sample", run);
    MavenResult result = mvn(project, "compile", "callgraph:static");
    assertThat(result.exitCode()).as(result.output()).isZero();
    return project;
  }
}
