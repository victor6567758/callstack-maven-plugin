package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

class LibraryResolverTest {
  @Test
  void mavenRepositoryPathBecomesGroupArtifactVersion() {
    Path jar = Path.of("/home/u/.m2/repository/org/apache/calcite/calcite-core/1.24.0-1/calcite-core-1.24.0-1.jar");

    assertThat(LibraryResolver.artifactOfJar(jar))
        .isEqualTo("org.apache.calcite:calcite-core:1.24.0-1");
  }

  @Test
  void jarOutsideAMavenRepositoryIsNamedByItsFile() {
    assertThat(LibraryResolver.artifactOfJar(Path.of("/opt/libs/x/lib.jar"))).isEqualTo("lib.jar");
  }

  @Test
  void classFromJarIsResolvedAndJdkClassIsNot() {
    LibraryResolver resolver = new LibraryResolver();

    assertThat(resolver.artifactOf("org.junit.jupiter.api.Test"))
        .startsWith("org.junit.jupiter:junit-jupiter-api:");
    assertThat(resolver.artifactOf("java.util.List")).isNull();
    assertThat(resolver.artifactOf("no.such.Clazz")).isNull();
  }
}
