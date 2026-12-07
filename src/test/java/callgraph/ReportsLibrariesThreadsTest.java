package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportsLibrariesThreadsTest {
  @TempDir Path directory;
  private Path out;

  @BeforeEach
  void writeReports() throws IOException {
    out = directory.resolve("report");
    CallIndex index = new CallIndex();
    index.info.put("com.a.Worker#run()", new CallIndex.Info("mod", "Worker.java", 4));
    index.info.put("com.a.Worker#start(ExecutorService)", new CallIndex.Info("mod", "Worker.java", 8));
    index.sites.add(new CallIndex.Site("com.a.Worker#run()", "static", "org.lib.Builder#make()",
        List.of(5), List.of(), 0));
    index.sites.add(new CallIndex.Site("com.a.Worker#start(ExecutorService)", "interface",
        "java.util.concurrent.ExecutorService#submit(Runnable)", List.of(9), List.of(), 0));
    index.libraryByClass.put("org.lib.Builder", "org.lib:lib-core:1.0");
    index.threadEntries.put("com.a.Worker#run()", "runnable");
    index.buildLookups();

    Reports.write(index, out);
  }

  @Test
  void classHeaderListsLibrariesWithVersionAndThreadInformation() throws IOException {
    assertThat(Files.readString(out.resolve("mod/com/a/Worker.md"))).contains(
        "- Libraries called (artifact, call sites): `org.lib:lib-core:1.0` (1)\n",
        "- Thread entry methods (run or call of Runnable, Callable, Thread): `run()` (runnable)\n",
        "- Hands work to other threads in: `start(ExecutorService)` line 9 via"
            + " `ExecutorService#submit`\n");
  }

  @Test
  void libraryCallsCarryTheArtifactName() throws IOException {
    assertThat(Files.readString(out.resolve("mod/com/a/Worker.md")))
        .contains("- `org.lib.Builder#make()` [static] {lib-core} (library code, not expanded) line 5\n");
  }

  @Test
  void threadsPageListsEntryMethodsAndCallsThatHandWorkOver() throws IOException {
    String markdown = Files.readString(out.resolve("THREADS.md"));

    assertThat(markdown).contains(
        "| `mod` | runnable | `com.a.Worker#run()` |\n",
        "| `mod` | `com.a.Worker#start(ExecutorService)` | `ExecutorService#submit` | 9 |\n");
  }

  @Test
  void indexListsTheLibrariesTheProjectCalls() throws IOException {
    assertThat(Files.readString(out.resolve("INDEX.md"))).contains(
        "## Libraries called from the project\n\n"
            + "| Artifact (group:artifact:version) | Call sites | Classes |\n|---|---:|---:|\n"
            + "| `org.lib:lib-core:1.0` | 1 | 1 |\n");
  }
}
