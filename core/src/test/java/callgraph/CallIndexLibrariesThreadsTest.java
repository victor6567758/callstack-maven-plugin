package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CallIndexLibrariesThreadsTest {
  @TempDir Path directory;

  @Test
  void libraryArtifactsAndThreadEntriesSurviveWriteAndRead() throws IOException {
    CallIndex index = new CallIndex();
    index.libraryByClass.put("org.lib.Builder", "org.lib:lib-core:1.0");
    index.threadEntries.put("com.a.Worker#run()", "runnable");
    index.threadEntries.put("com.a.Task#call()", "callable");
    Path file = directory.resolve("index.tsv");

    index.write(file);
    CallIndex read = CallIndex.read(file);

    assertThat(read.libraryByClass).isEqualTo(index.libraryByClass);
    assertThat(read.threadEntries).isEqualTo(index.threadEntries);
  }
}
