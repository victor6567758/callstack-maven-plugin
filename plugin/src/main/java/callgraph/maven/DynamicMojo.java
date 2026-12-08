package callgraph.maven;

import callgraph.DynamicReport;
import callgraph.dynamic.AggregatingWriter;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.maven.artifact.Artifact;
import org.apache.maven.execution.MavenExecutionRequest;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugin.MojoFailureException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.MavenProject;

/**
 * Dynamic analysis: runs the tests you give on the Maven command line with a recorder attached
 * and writes Markdown reports of the calls they made.
 *
 * <pre>
 *   mvn callgraph:dynamic -pl my-module -Dtest=MyServiceTest
 * </pre>
 *
 * The tests run in a second Maven started in the module, with the options of this one (-D
 * properties such as -Dtest, -o, -s, -P). The recorder is added to the argLine of the test JVM.
 */
@Mojo(name = "dynamic", threadSafe = true)
public class DynamicMojo extends AbstractMojo {
  private static final String ARG_LINE = "argLine";
  private static final String ADDITIONAL_CLASSPATH = "maven.test.additionalClasspath";
  private static final String FAILURE_IGNORE = "maven.test.failure.ignore";
  private static final List<String> LOG_LEVELS =
      List.of("OFF", "ERROR", "WARN", "INFO", "DEBUG", "TRACE");

  @Parameter(defaultValue = "${project}", readonly = true, required = true)
  private MavenProject project;

  @Parameter(defaultValue = "${session}", readonly = true, required = true)
  private MavenSession session;

  /** Shows what would run and changes nothing: no tests, no files. */
  @Parameter(property = "callgraph.dryRun", defaultValue = "false")
  private boolean dryRun;

  /** The phase that runs the tests: test, or verify when integration tests are wanted. */
  @Parameter(property = "callgraph.phase", defaultValue = "test")
  private String phase;

  /** Packages to measure, as AspectJ patterns (comma separated on the command line). */
  @Parameter(property = "callgraph.includes")
  private List<String> includes;

  /** Packages and classes left out of the measurement. */
  @Parameter(property = "callgraph.excludes")
  private List<String> excludes;

  /** Failing tests fail the build. By default they do not, so that their calls are reported. */
  @Parameter(property = "callgraph.failOnTestFailure", defaultValue = "false")
  private boolean failOnTestFailure;

  /**
   * Log events of the tests are recorded in full and written to a .log file next to the report of
   * each test class. The smallest level kept: one of OFF, ERROR, WARN, INFO, DEBUG, TRACE. Works
   * with SLF4J (any backend) and adds Logback details.
   */
  @Parameter(property = "callgraph.logs.level", defaultValue = "INFO")
  private String logLevel;

  /** Capacity of the queue between the measured threads and the writer. */
  @Parameter(property = "callgraph.queueSize", defaultValue = "200000")
  private int queueSize;

  /**
   * An aspectjweaver jar to use as the agent instead of the one the plugin ships (AspectJ 1.9.22.1,
   * which reads class files up to Java 22). For classes newer than that.
   */
  @Parameter(property = "callgraph.weaverJar")
  private File weaverJar;

  /** The plugin's resolved dependencies: the weaver, Kieker and the libraries Kieker needs. */
  @Parameter(defaultValue = "${plugin.artifacts}", readonly = true, required = true)
  private List<Artifact> pluginArtifacts;

  /**
   * Adds --add-opens for java.lang, which the weaver needs on Java 17 and later. Set false when the
   * tests run on Java 8, which does not know the option.
   */
  @Parameter(property = "callgraph.addOpens", defaultValue = "true")
  private boolean addOpens;

  /**
   * The property that carries the recorder flags into the test JVM. It is argLine unless the
   * pom's surefire argLine is built from another property (for example ${surefire.extra-args})
   * and ignores -DargLine.
   */
  @Parameter(property = "callgraph.argLineProperty", defaultValue = ARG_LINE)
  private String argLineProperty;

  /** Reports name modules relative to this folder. */
  @Parameter(property = "callgraph.root", defaultValue = "${session.executionRootDirectory}")
  private File root;

  /** Folder for the recordings (raw) and the reports (report). */
  @Parameter(defaultValue = "${project.build.directory}/callgraph/dynamic")
  private File dataDirectory;

  /** Also writes a report for entry classes that are not test classes. */
  @Parameter(property = "callgraph.includeOther", defaultValue = "false")
  private boolean includeOther;

  /** Depth of the call trees in the reports. */
  @Parameter(property = "callgraph.maxDepth", defaultValue = "12")
  private int maxDepth;

  /** Lines of call trees per report; the entry methods share them. */
  @Parameter(property = "callgraph.maxLines", defaultValue = "300")
  private int maxLines;

  /** Regular expression for methods that are left out of the trees. */
  @Parameter(property = "callgraph.hide")
  private String hide;

  @Override
  public void execute() throws MojoExecutionException, MojoFailureException {
    if ("pom".equals(project.getPackaging())) {
      getLog().info("callgraph: skipped " + project.getArtifactId() + " (pom packaging)");
      return;
    }
    if (!LOG_LEVELS.contains(logLevel.toUpperCase(Locale.ROOT))) {
      throw new MojoExecutionException("unknown log level " + logLevel + ", use "
          + String.join(", ", LOG_LEVELS));
    }
    Path raw = dataDirectory.toPath().resolve("raw");
    Path aopConfig = dataDirectory.toPath().resolve("kieker.aop.xml");
    Path weaver = weaverJar != null ? weaverJar.toPath()
        : PluginJars.find(pluginArtifacts, PluginJars.WEAVER);
    List<Path> testClasspath = new ArrayList<>();
    testClasspath.add(CodeSources.of(AggregatingWriter.class));
    testClasspath.addAll(PluginJars.testRuntime(pluginArtifacts));
    AgentSettings settings = new AgentSettings(weaver, aopConfig, raw, queueSize, addOpens,
        logLevel.toUpperCase(Locale.ROOT));
    List<String> command = testCommand(settings, testClasspath);

    if (dryRun) {
      getLog().info("callgraph (dry run): " + project.getArtifactId() + " would run the tests in "
          + project.getBasedir() + " with:");
      getLog().info("  " + String.join(" ", command));
      getLog().info("  recordings: " + raw);
      getLog().info("  reports:    " + dataDirectory.toPath().resolve("report"));
      return;
    }
    int exit = runTests(command, raw, aopConfig);
    reportAndCheck(raw, weaver);
    if (exit != 0) {
      throw new MojoFailureException("the test run ended with exit code " + exit
          + "; see the output above");
    }
  }

  /** The command of the second Maven: the module's tests, with the recorder in the argLine. */
  private List<String> testCommand(AgentSettings settings, List<Path> testClasspath)
      throws MojoExecutionException {
    String mavenHome = System.getProperty("maven.home");
    if (mavenHome == null) {
      throw new MojoExecutionException("maven.home is not set, cannot start the test run");
    }
    MavenExecutionRequest request = session.getRequest();
    Properties user = session.getUserProperties();

    List<String> command = new ArrayList<>(List.of(
        Path.of(mavenHome, "bin", "mvn").toString(), "-B", "-f", project.getFile().getAbsolutePath()));
    if (request.isOffline()) {
      command.add("-o");
    }
    addFile(command, "-s", request.getUserSettingsFile());
    addFile(command, "-gs", request.getGlobalSettingsFile());
    addProfiles(command, request);

    for (String name : user.stringPropertyNames()) {
      if (!name.equals(argLineProperty) && !name.equals(ADDITIONAL_CLASSPATH)
          && !name.startsWith("callgraph.")) {
        command.add("-D" + name + "=" + user.getProperty(name));
      }
    }
    if (!failOnTestFailure && user.getProperty(FAILURE_IGNORE) == null) {
      command.add("-D" + FAILURE_IGNORE + "=true");
    }
    command.add("-D" + argLineProperty + "=" + PropertyValues.prepend(
        existing(user, argLineProperty), settings.argLine()));
    String classpath = existing(user, ADDITIONAL_CLASSPATH);
    for (Path jar : testClasspath) {
      classpath = PropertyValues.appendElement(classpath, jar.toString());
    }
    command.add("-D" + ADDITIONAL_CLASSPATH + "=" + classpath);
    command.add(phase);
    return command;
  }

  /** What the user or the pom set for the property already; the recorder is added to it. */
  private String existing(Properties user, String name) {
    return user.getProperty(name) != null ? user.getProperty(name)
        : project.getProperties().getProperty(name);
  }

  private static void addFile(List<String> command, String option, File file) {
    if (file != null && file.isFile()) {
      command.add(option);
      command.add(file.getAbsolutePath());
    }
  }

  private static void addProfiles(List<String> command, MavenExecutionRequest request) {
    List<String> profiles = new ArrayList<>(request.getActiveProfiles());
    request.getInactiveProfiles().forEach(profile -> profiles.add("!" + profile));
    if (!profiles.isEmpty()) {
      command.add("-P");
      command.add(profiles.stream().collect(Collectors.joining(",")));
    }
  }

  private int runTests(List<String> command, Path raw, Path aopConfig)
      throws MojoExecutionException {
    try {
      clear(raw);
      Files.createDirectories(raw);
      Files.writeString(aopConfig, AopConfig.render(
          includes == null || includes.isEmpty() ? AopConfig.DEFAULT_INCLUDES : includes,
          excludes == null || excludes.isEmpty() ? AopConfig.DEFAULT_EXCLUDES : excludes,
          !logLevel.equalsIgnoreCase("OFF")));
      getLog().info("callgraph: running 'mvn " + phase + "' in " + project.getBasedir()
          + " with the recorder attached");
      return new ProcessBuilder(command).directory(project.getBasedir()).inheritIO()
          .start().waitFor();
    } catch (IOException e) {
      throw new MojoExecutionException("cannot run the tests", e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new MojoExecutionException("interrupted while the tests ran", e);
    }
  }

  private void reportAndCheck(Path raw, Path weaverJarPath) throws MojoExecutionException {
    try {
      if (hasRecordings(raw)) {
        List<String> arguments = new ArrayList<>(List.of(
            "--root", root.getAbsolutePath(),
            "--module-dir", project.getBasedir().getAbsolutePath(),
            "--raw", raw.toString(),
            "--out", dataDirectory.toPath().resolve("report").toString(),
            "--include-other", String.valueOf(includeOther),
            "--max-depth", String.valueOf(maxDepth),
            "--max-lines", String.valueOf(maxLines)));
        if (hide != null && !hide.isBlank()) {
          arguments.addAll(List.of("--hide", hide));
        }
        DynamicReport.run(arguments.toArray(String[]::new));
      } else {
        getLog().info("callgraph: nothing recorded in " + raw);
      }
      int major = Preflight.highestMajorVersion(Path.of(project.getBuild().getOutputDirectory()));
      Preflight.findings(major, Preflight.aspectjVersion(weaverJarPath))
          .forEach(finding -> getLog().warn("callgraph: " + finding));
    } catch (IOException e) {
      throw new MojoExecutionException("cannot write the report", e);
    }
  }

  private static boolean hasRecordings(Path raw) throws IOException {
    if (!Files.isDirectory(raw)) {
      return false;
    }
    try (Stream<Path> files = Files.list(raw)) {
      return files.anyMatch(p -> p.getFileName().toString().startsWith("calls-"));
    }
  }

  private static void clear(Path directory) throws IOException {
    if (!Files.isDirectory(directory)) {
      return;
    }
    try (Stream<Path> tree = Files.walk(directory)) {
      for (Path path : tree.sorted(Comparator.reverseOrder()).toList()) {
        Files.delete(path);
      }
    }
  }
}
