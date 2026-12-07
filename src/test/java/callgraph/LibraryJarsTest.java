package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LibraryJarsTest {
  @TempDir Path directory;

  @Test
  void classesAreMappedToTheArtifactOfTheJarThatContainsThem() throws IOException {
    Path jar = jar("repository/org/lib/lib-core/1.0/lib-core-1.0.jar", "com/x/Foo.class", "com/x/Bar.txt");

    Map<String, String> artifacts =
        LibraryJars.artifactsOf(Set.of("com.x.Foo", "com.y.Missing"), jar.toString());

    assertThat(artifacts).isEqualTo(Map.of("com.x.Foo", "org.lib:lib-core:1.0"));
  }

  @Test
  void firstJarOnThePathWinsAndBrokenJarsAreSkipped() throws IOException {
    Path first = jar("repository/a/one/1/one-1.jar", "com/x/Foo.class");
    Path second = jar("repository/b/two/2/two-2.jar", "com/x/Foo.class");
    Path broken = directory.resolve("broken.jar");
    Files.writeString(broken, "not a zip");
    String path = String.join(java.io.File.pathSeparator, broken.toString(), first.toString(),
        second.toString());

    assertThat(LibraryJars.artifactsOf(Set.of("com.x.Foo"), path))
        .isEqualTo(Map.of("com.x.Foo", "a:one:1"));
  }

  @Test
  void noClassesOrNoJarsGiveAnEmptyMap() {
    assertThat(LibraryJars.artifactsOf(Set.of(), "x.jar")).isEmpty();
    assertThat(LibraryJars.artifactsOf(Set.of("com.x.Foo"), "")).isEmpty();
  }

  private Path jar(String relative, String... entries) throws IOException {
    Path jar = directory.resolve(relative);
    Files.createDirectories(jar.getParent());
    try (OutputStream file = Files.newOutputStream(jar);
        ZipOutputStream zip = new ZipOutputStream(file)) {
      for (String entry : entries) {
        zip.putNextEntry(new ZipEntry(entry));
        zip.write(new byte[0]);
        zip.closeEntry();
      }
    }
    return jar;
  }
}
