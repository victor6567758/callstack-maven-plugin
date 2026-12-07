package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class GraphBuilderThreadsTest {
  private static final String WORKER = String.join("\n",
      "package com.sample;",
      "",
      "public class Worker implements Runnable {",
      "  @Override",
      "  public void run() {}",
      "}",
      "");
  private static final String TASK = String.join("\n",
      "package com.sample;",
      "",
      "public class Task implements java.util.concurrent.Callable<String> {",
      "  @Override",
      "  public String call() {",
      "    return \"x\";",
      "  }",
      "}",
      "");
  private static final String STARTER = String.join("\n",
      "package com.sample;",
      "",
      "import java.util.concurrent.ExecutorService;",
      "",
      "public class Starter {",
      "  public void start(ExecutorService executor) {",
      "    executor.submit(new Worker());",
      "  }",
      "}",
      "");

  @TempDir Path root;
  private CallIndex index;

  @BeforeEach
  void compileAndAnalyze() throws Exception {
    Path sources = root.resolve("src");
    Path classes = root.resolve("mod/target/classes");
    Files.createDirectories(sources);
    Files.createDirectories(classes);
    Files.writeString(sources.resolve("Worker.java"), WORKER);
    Files.writeString(sources.resolve("Task.java"), TASK);
    Files.writeString(sources.resolve("Starter.java"), STARTER);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    int status = compiler.run(null, null, null, "-g", "-d", classes.toString(),
        sources.resolve("Worker.java").toString(), sources.resolve("Task.java").toString(),
        sources.resolve("Starter.java").toString());
    assertThat(status).isZero();

    ProjectScanner.Scan scan = ProjectScanner.scan(root);
    index = new GraphBuilder(scan, new Filter("com.sample", "x^", true, ""), 100, true).build();
  }

  @Test
  void runnableAndCallableEntryMethodsAreMarked() {
    assertThat(index.threadEntries).isEqualTo(Map.of(
        "com.sample.Worker#run()", "runnable",
        "com.sample.Task#call()", "callable"));
  }

  @Test
  void callThatHandsWorkToAnExecutorIsKeptEvenThoughTheJdkIsOutsideTheProject() {
    assertThat(index.sites).anySatisfy(site -> {
      assertThat(site.caller()).isEqualTo("com.sample.Starter#start(ExecutorService)");
      assertThat(site.declared()).isEqualTo("java.util.concurrent.ExecutorService#submit(Runnable)");
      assertThat(site.kind()).isEqualTo("interface");
      assertThat(site.lines()).containsExactly(7);
    });
  }
}
