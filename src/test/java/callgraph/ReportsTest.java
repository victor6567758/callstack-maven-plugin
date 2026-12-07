package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReportsTest {
  @TempDir Path directory;
  private Path out;
  private CallIndex index;

  @BeforeEach
  void prepare() throws IOException {
    out = directory.resolve("report");
    Files.createDirectories(out.resolve("stale"));
    Files.writeString(out.resolve("stale/Old.md"), "old");
    Files.writeString(out.resolve("OLD.md"), "old");
    index = new CallIndex();
    index.info.put("com.a.Foo#run()", new CallIndex.Info("mod/a", "Foo.java", 5));
    index.info.put("com.b.Util#help()", new CallIndex.Info("mod/b", "Util.java", 3));
    index.sites.add(new CallIndex.Site("com.a.Foo#run()", "static", "com.b.Util#help()",
        List.of(6), List.of(), 0));
    index.buildLookups();
  }

  @Test
  void indexListsMostCalledMethodsAndModules() throws IOException {
    Reports.write(index, out);

    assertThat(Files.readString(out.resolve("INDEX.md"))).isEqualTo(String.join("\n",
        "# Static call graph",
        "",
        "Reports mirror `<module>/<package>/<Class>.md`. See also [MODULES.md](MODULES.md) and [THREADS.md](THREADS.md).",
        "",
        "## Most called methods (distinct callers)",
        "",
        "| Callers | Method |",
        "|---:|---|",
        "| 1 | `com.b.Util#help()` |",
        "| 0 | `com.a.Foo#run()` |",
        "",
        "## Modules",
        "",
        "| Module | Classes | Methods |",
        "|---|---:|---:|",
        "| `mod/a` | 1 | 1 |",
        "| `mod/b` | 1 | 1 |",
        ""));
  }

  @Test
  void moduleTableCountsCallsBetweenModules() throws IOException {
    Reports.write(index, out);

    assertThat(Files.readString(out.resolve("MODULES.md"))).isEqualTo(String.join("\n",
        "# Module dependencies (call edges between modules)",
        "",
        "| Calls | From -> To |",
        "|---:|---|",
        "| 1 | `mod/a -> mod/b` |",
        ""));
  }

  @Test
  void classReportsMirrorModuleAndPackageAndShowCallsAndCallers() throws IOException {
    Reports.write(index, out);

    assertThat(Files.readString(out.resolve("mod/a/com/a/Foo.md")))
        .contains("### `run()` (Foo.java:5)", "- `com.b.Util#help()` [static] line 6");
    assertThat(Files.readString(out.resolve("mod/b/com/b/Util.md")))
        .contains("### `help()` (Util.java:3)", "Called by:\n- `com.a.Foo#run()` (mod/a)");
  }

  @Test
  void reportsFromEarlierRunsAreRemoved() throws IOException {
    Reports.write(index, out);

    assertThat(out.resolve("stale")).doesNotExist();
    assertThat(out.resolve("OLD.md")).doesNotExist();
  }
}
