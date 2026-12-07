package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportsStacksTest {
  @TempDir Path directory;
  private Path out;
  private CallIndex index;

  @BeforeEach
  void prepare() {
    out = directory.resolve("report");
    index = new CallIndex();
    for (String id : List.of("com.a.Entry#start()", "com.a.Other#go()", "com.a.Service#work()",
        "com.a.Util#help()")) {
      index.info.put(id, new CallIndex.Info("mod", simple(id) + ".java", 1));
    }
    index.sites.add(site("com.a.Entry#start()", "com.a.Service#work()", 6));
    index.sites.add(site("com.a.Other#go()", "com.a.Service#work()", 8));
    index.sites.add(site("com.a.Service#work()", "com.a.Util#help()", 10));
    index.buildLookups();
  }

  @Test
  void everyMethodWithCallersGetsItsStacksOutermostFirst() throws IOException {
    Reports.write(index, out, new Reports.StackOptions(10, 10, 20_000));

    assertThat(Files.readString(out.resolve("mod/com/a/Util.md"))).contains(
        "Call stacks (outermost first, shortest first; `:N` = line of the call, `...` = more"
            + " callers above or search cut):\n"
            + "- `com.a.Entry#start()` :6 -> `com.a.Service#work()` :10 -> (this method)\n"
            + "- `com.a.Other#go()` :8 -> `com.a.Service#work()` :10 -> (this method)\n");
    assertThat(Files.readString(out.resolve("mod/com/a/Service.md")))
        .contains("- `com.a.Entry#start()` :6 -> (this method)\n");
  }

  @Test
  void stackCountLimitsTheStacksPerMethod() throws IOException {
    Reports.write(index, out, new Reports.StackOptions(1, 10, 20_000));

    String markdown = Files.readString(out.resolve("mod/com/a/Util.md"));
    assertThat(markdown).contains("- `com.a.Entry#start()` :6 -> `com.a.Service#work()` :10");
    assertThat(markdown).doesNotContain("com.a.Other#go()` :8");
  }

  @Test
  void stackCutByDepthStartsWithDots() throws IOException {
    Reports.write(index, out, new Reports.StackOptions(10, 2, 20_000));

    assertThat(Files.readString(out.resolve("mod/com/a/Util.md")))
        .contains("- ... -> `com.a.Service#work()` :10 -> (this method)\n");
  }

  @Test
  void zeroCountSwitchesStacksOff() throws IOException {
    Reports.write(index, out, new Reports.StackOptions(0, 10, 20_000));

    assertThat(Files.readString(out.resolve("mod/com/a/Util.md")))
        .doesNotContain("Call stacks (outermost first");
  }

  @Test
  void optionsComeFromTheBuildArguments() {
    assertThat(Reports.StackOptions.from(Args.parse(new String[] {})))
        .isEqualTo(new Reports.StackOptions(10, 10, 20_000));
    assertThat(Reports.StackOptions.from(Args.parse(
        new String[] {"--stack-count", "-1", "--stack-depth", "-1", "--stack-steps", "5"})))
        .isEqualTo(new Reports.StackOptions(-1, -1, 5));
  }

  private static String simple(String id) {
    String className = id.substring(0, id.indexOf('#'));
    return className.substring(className.lastIndexOf('.') + 1);
  }

  private static CallIndex.Site site(String caller, String callee, int line) {
    return new CallIndex.Site(caller, "static", callee, List.of(line), List.of(), 0);
  }
}
