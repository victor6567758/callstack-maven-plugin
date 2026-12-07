package callgraph.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testcontainers.containers.Container.ExecResult;

/**
 * Base of the integration tests. A test copies a sample project, runs Maven on it inside the shared
 * container with the plugin under test (built from the current sources, see PluginContainer), and
 * looks at the output and at the files Maven wrote.
 */
abstract class AbstractPluginIT {
  private static final String VERSION_TOKEN = "@project.version@";

  /**
   * Copies a sample project (src/test/resources/projects/NAME) to a fresh folder for this run; the
   * container sees it as /work/RUN. The plugin version token in the pom is replaced.
   */
  protected static Path prepare(String sample, String run) throws IOException {
    Path source = PluginContainer.ROOT.resolve("src/test/resources/projects").resolve(sample);
    Path target = PluginContainer.WORK_DIRECTORY.resolve(run);
    FileTrees.delete(target);
    FileTrees.copy(source, target);
    Path pom = target.resolve("pom.xml");
    Files.writeString(pom,
        Files.readString(pom).replace(VERSION_TOKEN, ProjectDirectory.pluginVersion()));
    return target;
  }

  /** Runs Maven (Java 21, the Maven of the container) in the project with the given arguments. */
  protected static MavenResult mvn(Path project, String... arguments) throws Exception {
    return run(project, null, arguments);
  }

  /** Runs Maven itself on another JDK, for example PluginContainer.JAVA_17. */
  protected static MavenResult mvnOn(String javaHome, Path project, String... arguments)
      throws Exception {
    return run(project, javaHome, arguments);
  }

  protected static String read(Path project, String relative) throws IOException {
    return Files.readString(project.resolve(relative));
  }

  protected static boolean exists(Path project, String relative) {
    return Files.exists(project.resolve(relative));
  }

  /** Weaver error lines; the messages about the platform class loader are expected noise. */
  protected static List<String> weaverErrors(String output) {
    return output.lines()
        .filter(line -> line.contains("] error ") && !line.contains("PlatformClassLoader"))
        .toList();
  }

  private static MavenResult run(Path project, String javaHome, String... arguments)
      throws Exception {
    String command = PluginContainer.mavenCommand(
        project.getFileName().toString(), javaHome, arguments);
    ExecResult result = PluginContainer.INSTANCE.execInContainer("sh", "-c", command);
    return new MavenResult(result.getExitCode(), result.getStdout() + result.getStderr());
  }
}
