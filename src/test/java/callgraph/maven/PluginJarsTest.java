package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.File;
import java.nio.file.Path;
import java.util.List;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.artifact.DefaultArtifact;
import org.apache.maven.artifact.handler.DefaultArtifactHandler;
import org.junit.jupiter.api.Test;

class PluginJarsTest {
  private static final List<Artifact> RESOLVED = List.of(
      artifact("org.aspectj", "aspectjweaver", "/m2/aspectjweaver.jar"),
      artifact("net.kieker-monitoring", "kieker", "/m2/kieker.jar"),
      artifact("org.slf4j", "slf4j-api", "/m2/slf4j-api.jar"),
      artifact("org.jctools", "jctools-core", "/m2/jctools-core.jar"),
      artifact("com.ibm.wala", "com.ibm.wala.core", "/m2/wala.jar"));

  @Test
  void findsTheJarOfAnArtifactByGroupAndName() {
    assertThat(PluginJars.find(RESOLVED, PluginJars.WEAVER))
        .isEqualTo(Path.of("/m2/aspectjweaver.jar"));
  }

  @Test
  void testRuntimeIsKiekerAndTheTwoLibrariesItNeeds() {
    assertThat(PluginJars.testRuntime(RESOLVED)).containsExactly(
        Path.of("/m2/kieker.jar"), Path.of("/m2/slf4j-api.jar"), Path.of("/m2/jctools-core.jar"));
  }

  @Test
  void aMissingDependencyIsReportedByName() {
    assertThatThrownBy(() -> PluginJars.find(List.of(), PluginJars.WEAVER))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("org.aspectj:aspectjweaver is not among the resolved dependencies of the plugin");
  }

  @Test
  void anArtifactWithoutAFileCountsAsMissing() {
    Artifact withoutFile = new DefaultArtifact("org.aspectj", "aspectjweaver", "1.0", "compile",
        "jar", null, new DefaultArtifactHandler("jar"));

    assertThatThrownBy(() -> PluginJars.find(List.of(withoutFile), PluginJars.WEAVER))
        .isInstanceOf(IllegalStateException.class);
  }

  private static Artifact artifact(String group, String name, String file) {
    DefaultArtifact artifact = new DefaultArtifact(group, name, "1.0", "compile", "jar", null,
        new DefaultArtifactHandler("jar"));
    artifact.setFile(new File(file));
    return artifact;
  }
}
