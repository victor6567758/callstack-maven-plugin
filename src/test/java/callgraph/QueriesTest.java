package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class QueriesTest {
  @TempDir Path directory;
  private Path indexFile;

  @BeforeEach
  void writeIndex() throws IOException {
    CallIndex index = new CallIndex();
    index.info.put("a.Entry#start()", new CallIndex.Info("mod/a", "Entry.java", 5));
    index.info.put("a.Service#work()", new CallIndex.Info("mod/a", "Service.java", 9));
    index.info.put("a.Util#help()", new CallIndex.Info("mod/b", "Util.java", 3));
    index.sites.add(site("a.Entry#start()", "a.Service#work()", 6));
    index.sites.add(site("a.Service#work()", "a.Util#help()", 10));
    indexFile = directory.resolve("index.tsv");
    index.write(indexFile);
  }

  @Test
  void stacksPrintsFramesFromEntryPointToTarget() throws IOException {
    String output = run("stacks", "a.Util#help", "--index", indexFile.toString());

    assertThat(output).isEqualTo(String.join("\n",
        "Call stacks reaching a.Util#help()  [mod/b Util.java:3]",
        "stack 1 (3 frames, outermost first, starts at an entry point):",
        "  1. a.Entry#start()  [mod/a Entry.java:5] calls next at line [6]",
        "  2. a.Service#work()  [mod/a Service.java:9] calls next at line [10]",
        "  3. a.Util#help()  [mod/b Util.java:3]",
        ""));
  }

  @Test
  void stacksReportsMethodsThatNobodyCalls() throws IOException {
    String output = run("stacks", "a.Entry#start", "--index", indexFile.toString());

    assertThat(output).contains("no callers found");
  }

  @Test
  void calleesPrintsDirectCallWithLine() throws IOException {
    String output = run("callees", "a.Entry#start", "--depth", "1", "--index", indexFile.toString());

    assertThat(output).isEqualTo(String.join("\n",
        "a.Entry#start()  [mod/a Entry.java:5]",
        "  -> a.Service#work() [static] line [6]",
        ""));
  }

  @Test
  void pathFindsShortestChain() throws IOException {
    String output = run("path", "a.Entry#start", "a.Util#help", "--index", indexFile.toString());

    assertThat(output).isEqualTo(String.join("\n",
        "path (2 calls):",
        "  1. a.Entry#start()  [mod/a Entry.java:5]",
        "  2. a.Service#work()  [mod/a Service.java:9]",
        "  3. a.Util#help()  [mod/b Util.java:3]",
        ""));
  }

  @Test
  void unknownPatternIsReported() throws IOException {
    assertThat(run("stacks", "nothing.Here", "--index", indexFile.toString()))
        .startsWith("no method matches nothing.Here\n")
        .contains("callgraph.prefix", "callgraph.libraries", "end a pattern with \\( not with $");
  }

  private static CallIndex.Site site(String caller, String callee, int line) {
    return new CallIndex.Site(caller, "static", callee, List.of(line), List.of(), 0);
  }

  private static String run(String command, String... arguments) throws IOException {
    PrintStream original = System.out;
    ByteArrayOutputStream captured = new ByteArrayOutputStream();
    System.setOut(new PrintStream(captured, true, StandardCharsets.UTF_8));
    try {
      Queries.run(command, Args.parse(arguments));
    } finally {
      System.setOut(original);
    }
    return captured.toString(StandardCharsets.UTF_8).replace(System.lineSeparator(), "\n");
  }
}
