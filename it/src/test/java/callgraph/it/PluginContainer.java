package callgraph.it;

import static java.nio.charset.StandardCharsets.UTF_8;

import com.github.dockerjava.api.model.AccessMode;
import com.github.dockerjava.api.model.Bind;
import com.github.dockerjava.api.model.HostConfig;
import com.github.dockerjava.api.model.Volume;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.images.builder.ImageFromDockerfile;

/**
 * The container all integration tests share: Maven 3.9 on Java 21 with JDK 11 and JDK 17 next to
 * it (see src/test/resources/docker/Dockerfile). It starts once per test JVM and stays idle; the tests run
 * Maven in it. Testcontainers removes it when the JVM ends.
 *
 * <p>The tests depend on nothing outside the project and Docker:
 *
 * <ul>
 *   <li>Maven's repository is a Docker volume, not the ~/.m2 of the host. It keeps downloaded
 *       dependencies between runs and is the only place the plugin under test is installed.
 *   <li>Before the first scenario the plugin is built from the current sources of the project and
 *       installed into that volume, so a test never runs a stale plugin, however it was started.
 *   <li>Only the settings.xml of the host (proxy, mirrors) is read, mounted read-only.
 * </ul>
 */
final class PluginContainer {
  static final String WORK = "/work";
  static final String JAVA_21 = "/opt/java/openjdk";
  static final String JAVA_17 = "/opt/jdk17";
  static final String JAVA_11 = "/opt/jdk11";

  private static final String M2 = "/m2";
  private static final String HOST_SETTINGS_IN_CONTAINER = "/tmp/host-settings.xml";
  private static final String M2_VOLUME = System.getProperty("it.m2.volume", "callgraph-it-m2");
  private static final Path HOST_SETTINGS =
      Path.of(System.getProperty("user.home"), ".m2", "settings.xml");

  static final Path ROOT = ProjectDirectory.root();
  static final Path REPOSITORY = ProjectDirectory.repository();
  static final Path WORK_DIRECTORY = ROOT.resolve("target/it");

  static final GenericContainer<?> INSTANCE = start();

  private PluginContainer() {}

  /** The shell command that runs Maven in /work/FOLDER, optionally on another JDK. */
  static String mavenCommand(String folder, String javaHome, String... arguments) {
    List<String> maven = new ArrayList<>(List.of("mvn", "-B",
        "-Dmaven.repo.local=" + M2 + "/repository"));
    if (Files.exists(HOST_SETTINGS)) {
      maven.addAll(List.of("-s", HOST_SETTINGS_IN_CONTAINER));
    }
    String extra = System.getProperty("it.mavenArgs", "").trim();
    if (!extra.isEmpty()) {
      maven.addAll(Arrays.asList(extra.split("\\s+")));
    }
    maven.addAll(Arrays.asList(arguments));
    String java = javaHome == null ? ""
        : "JAVA_HOME=" + javaHome + " PATH=" + javaHome + "/bin:$PATH ";
    return "cd " + quote(WORK + "/" + folder) + " && " + java
        + maven.stream().map(PluginContainer::quote).collect(Collectors.joining(" "));
  }

  private static GenericContainer<?> start() {
    GenericContainer<?> container = null;
    try {
      Files.createDirectories(WORK_DIRECTORY);
      String user = hostCommand("id", "-u") + ":" + hostCommand("id", "-g");
      Path dockerfile = ROOT.resolve("src/test/resources/docker/Dockerfile");
      container = new GenericContainer<>(
              new ImageFromDockerfile("callgraph-plugin-it", false).withDockerfile(dockerfile))
          .withCreateContainerCmdModifier(command -> {
            command.withUser(user);
            addNamedVolume(command.getHostConfig());
          })
          .withFileSystemBind(WORK_DIRECTORY.toString(), WORK, BindMode.READ_WRITE)
          // the Maven image sets this to a path; here it would be taken as an argument
          .withEnv("MAVEN_CONFIG", "")
          .withEnv("HOME", "/tmp/home")
          .withCommand("sh", "-c", "mkdir -p /tmp/home && exec sleep infinity");
      if (Files.exists(HOST_SETTINGS)) {
        container.withFileSystemBind(
            HOST_SETTINGS.toString(), HOST_SETTINGS_IN_CONTAINER, BindMode.READ_ONLY);
      }
      container.start();
      installPluginUnderTest(container);
      return container;
    } catch (IOException e) {
      throw failed(container, new IllegalStateException(e));
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw failed(container, new IllegalStateException(e));
    } catch (IllegalStateException e) {
      throw failed(container, e);
    } catch (RuntimeException e) {
      throw failed(container, new IllegalStateException("cannot start the test container: Docker"
          + " must be running and able to pull the images (skip the integration tests with"
          + " -DskipITs)", e));
    }
  }

  /** Builds the collector and the plugin from the current sources, in a copy, and installs them for the tests. */
  private static void installPluginUnderTest(GenericContainer<?> container)
      throws IOException, InterruptedException {
    ExecResult writable = container.execInContainer("sh", "-c", "test -w " + M2 + " && test -w " + WORK);
    if (writable.getExitCode() != 0) {
      throw new IllegalStateException("the container user cannot write to " + M2 + " or " + WORK
          + ". " + M2 + " is the Docker volume " + M2_VOLUME + ": remove a stale one with"
          + " 'docker volume rm " + M2_VOLUME + "' (make it-cache-clean) and run again.");
    }
    Path sources = WORK_DIRECTORY.resolve("plugin-sources");
    FileTrees.delete(sources);
    Files.createDirectories(sources);
    Files.copy(REPOSITORY.resolve("pom.xml"), sources.resolve("pom.xml"));
    for (String module : List.of("collector", "core", "plugin", "cli")) {
      FileTrees.copy(REPOSITORY.resolve(module).resolve("pom.xml"),
          sources.resolve(module).resolve("pom.xml"));
      FileTrees.copy(REPOSITORY.resolve(module).resolve("src/main"),
          sources.resolve(module).resolve("src/main"));
    }
    // the parent lists this module; it is not built in the container
    FileTrees.copy(ROOT.resolve("pom.xml"), sources.resolve("it").resolve("pom.xml"));

    ExecResult result = container.execInContainer("sh", "-c", mavenCommand("plugin-sources", null,
        "install", "-pl", ".,collector,core,plugin", "-Dmaven.test.skip=true", "-DskipITs"));
    if (result.getExitCode() != 0) {
      throw new IllegalStateException("cannot build the plugin under test (the first run needs"
          + " network access for the dependencies):\n" + result.getStdout() + result.getStderr());
    }
  }

  /**
   * Mounts the Docker volume of the Maven repository. withFileSystemBind cannot do this: it takes
   * its first argument for a path on the host and would make Docker create a folder of that name.
   */
  private static void addNamedVolume(HostConfig hostConfig) {
    Bind[] existing = hostConfig.getBinds() == null ? new Bind[0] : hostConfig.getBinds();
    Bind[] all = Arrays.copyOf(existing, existing.length + 1);
    all[existing.length] = new Bind(M2_VOLUME, new Volume(M2), AccessMode.rw);
    hostConfig.withBinds(all);
  }

  private static IllegalStateException failed(GenericContainer<?> container,
      IllegalStateException error) {
    if (container != null) {
      container.stop();
    }
    return error;
  }

  private static String quote(String value) {
    return "'" + value.replace("'", "'\\''") + "'";
  }

  private static String hostCommand(String... command) throws IOException, InterruptedException {
    Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
    String output = new String(process.getInputStream().readAllBytes(), UTF_8).trim();
    process.waitFor();
    return output;
  }
}
