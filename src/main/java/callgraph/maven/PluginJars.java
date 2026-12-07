package callgraph.maven;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.apache.maven.artifact.Artifact;

/**
 * Finds the jars of the plugin's own dependencies, as Maven resolved them. The recorder runs in the
 * JVM of the tests, which needs the weaver as the agent and a few jars on its classpath.
 */
final class PluginJars {
  static final String WEAVER = "org.aspectj:aspectjweaver";

  /** What the recorder needs on the classpath of the tests, besides the plugin's own classes. */
  private static final List<String> TEST_RUNTIME =
      List.of("net.kieker-monitoring:kieker", "org.slf4j:slf4j-api", "org.jctools:jctools-core");

  private PluginJars() {}

  /** The jar of {@code groupId:artifactId}; fails with a clear message when it is not there. */
  static Path find(Collection<Artifact> artifacts, String groupAndArtifact) {
    return artifacts.stream()
        .filter(artifact -> key(artifact).equals(groupAndArtifact) && artifact.getFile() != null)
        .map(artifact -> artifact.getFile().toPath())
        .findFirst()
        .orElseThrow(() -> new IllegalStateException(
            groupAndArtifact + " is not among the resolved dependencies of the plugin"));
  }

  static List<Path> testRuntime(Collection<Artifact> artifacts) {
    List<Path> jars = new ArrayList<>();
    for (String groupAndArtifact : TEST_RUNTIME) {
      jars.add(find(artifacts, groupAndArtifact));
    }
    return jars;
  }

  private static String key(Artifact artifact) {
    return artifact.getGroupId() + ":" + artifact.getArtifactId();
  }
}
