package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectScannerTest {
  @TempDir Path root;

  @Test
  void classesAreMappedToTheModuleThatContainsThem() throws IOException {
    touch(root.resolve("a/target/classes/com/x/Foo.class"));
    touch(root.resolve("a/b/target/classes/com/y/Bar$Inner.class"));
    touch(root.resolve("target/classes/com/z/Top.class"));
    touch(root.resolve("node_modules/pkg/target/classes/com/skipped/Skip.class"));

    ProjectScanner.Scan scan = ProjectScanner.scan(root);

    assertThat(scan.moduleByClass()).isEqualTo(Map.of(
        "com.x.Foo", "a",
        "com.y.Bar$Inner", "a/b",
        "com.z.Top", "_root"));
    assertThat(scan.appDirs()).isEqualTo(3);
    assertThat(split(scan.app())).containsExactlyInAnyOrder(
        root.resolve("a/target/classes").toString(),
        root.resolve("a/b/target/classes").toString(),
        root.resolve("target/classes").toString());
  }

  @Test
  void libraryJarsComeFromClasspathFilesAndSkipModuleJarsAndMissingFiles() throws IOException {
    touch(root.resolve("a/target/classes/com/x/Foo.class"));
    Path guava = touch(root.resolve("repo/guava.jar"));
    Path moduleJar = touch(root.resolve("repo/dremio-common.jar"));
    Path missing = root.resolve("repo/missing.jar");
    Files.writeString(root.resolve("a/target/classpath.txt"),
        String.join(File.pathSeparator, guava.toString(), moduleJar.toString(), missing.toString()));

    ProjectScanner.Scan scan = ProjectScanner.scan(root);

    assertThat(split(scan.lib())).containsExactly(guava.toString());
    assertThat(scan.libJars()).isEqualTo(1);
  }

  @Test
  void distributionJarsAreAddedExceptDremioModules() throws IOException {
    touch(root.resolve("a/target/classes/com/x/Foo.class"));
    Path jetty = touch(root.resolve("distribution/server/target/dremio-1.0/dremio-1.0/jars/jetty.jar"));
    touch(root.resolve("distribution/server/target/dremio-1.0/dremio-1.0/jars/dremio-sabot.jar"));

    ProjectScanner.Scan scan = ProjectScanner.scan(root);

    assertThat(split(scan.lib())).containsExactly(jetty.toString());
  }

  private static List<String> split(String paths) {
    return paths.isEmpty() ? List.of() : Arrays.asList(paths.split(File.pathSeparator));
  }

  private static Path touch(Path file) throws IOException {
    Files.createDirectories(file.getParent());
    Files.writeString(file, "");
    return file;
  }
}
