package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CallIndexTest {
  @TempDir Path directory;

  @Test
  void writtenIndexReadsBackIdentically() throws IOException {
    CallIndex index = new CallIndex();
    index.info.put("A#run()", new CallIndex.Info("module/a", "A.java", 12));
    index.info.put("Lib#x()", new CallIndex.Info("-", null, 0));
    index.sites.add(new CallIndex.Site("A#run()", "interface", "I#go()", List.of(14, 15),
        List.of("Impl1#go()", "Impl2#go()"), 2));
    index.sites.add(new CallIndex.Site("A#run()", "static", "Lib#x()", List.of(), List.of(), 0));
    Path file = directory.resolve("index.tsv");

    index.write(file);
    CallIndex read = CallIndex.read(file);

    assertThat(read.info).isEqualTo(index.info);
    assertThat(read.sites).isEqualTo(index.sites);
  }

  @Test
  void lookupsIncludeDeclaredTargetAndEveryImplementation() {
    CallIndex index = new CallIndex();
    CallIndex.Site site = new CallIndex.Site("A#run()", "interface", "I#go()", List.of(1),
        List.of("Impl1#go()", "Impl2#go()"), 2);
    index.sites.add(site);

    index.buildLookups();

    assertThat(index.byCaller).containsOnlyKeys("A#run()");
    assertThat(index.byCallee).containsOnlyKeys("I#go()", "Impl1#go()", "Impl2#go()");
    assertThat(index.byCallee.get("Impl2#go()")).containsExactly(site);
  }
}
