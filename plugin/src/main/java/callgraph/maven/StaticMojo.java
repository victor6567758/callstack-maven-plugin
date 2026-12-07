package callgraph.maven;

import callgraph.StaticGraph;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.apache.maven.execution.MavenSession;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Component;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;
import org.apache.maven.project.DefaultDependencyResolutionRequest;
import org.apache.maven.project.DependencyResolutionException;
import org.apache.maven.project.DependencyResolutionRequest;
import org.apache.maven.project.DependencyResolutionResult;
import org.apache.maven.project.MavenProject;
import org.apache.maven.project.ProjectDependenciesResolver;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.graph.Dependency;
import org.eclipse.aether.util.filter.ScopeDependencyFilter;

/**
 * Static analysis: the call graph of everything compiled in the project, from bytecode, as
 * Markdown reports with call stacks, libraries (with versions) and thread information.
 *
 * <pre>
 *   MAVEN_OPTS=-Xmx16g mvn callgraph:static
 * </pre>
 *
 * Needs the compiled classes (target/classes) and a lot of memory on a big project.
 */
@Mojo(name = "static", aggregator = true, threadSafe = true)
public class StaticMojo extends AbstractMojo {
  private static final long MIN_HEAP_BYTES = 4L << 30;

  @Parameter(defaultValue = "${session}", readonly = true, required = true)
  private MavenSession session;

  @Component
  private ProjectDependenciesResolver dependenciesResolver;

  /** Shows what would be analyzed and changes nothing: no analysis, no files. */
  @Parameter(property = "callgraph.dryRun", defaultValue = "false")
  private boolean dryRun;

  /**
   * Resolves (downloads if needed) the dependencies of every module and writes them to the
   * module's target/classpath.txt, which the analysis reads for library calls and versions.
   * Without it, existing classpath.txt files are used.
   */
  @Parameter(property = "callgraph.pullDependencies", defaultValue = "false")
  private boolean pullDependencies;

  /**
   * short: the fast pass over the call sites of every method. full: the class hierarchy call
   * graph, more detailed and much slower, which can fail on lambda call sites.
   */
  @Parameter(property = "callgraph.mode", defaultValue = "short")
  private String mode;

  /** The folder that is analyzed: its modules need compiled classes. */
  @Parameter(property = "callgraph.root", defaultValue = "${session.executionRootDirectory}")
  private File root;

  /** Where raw/index.tsv and report/ are written; default is target/callgraph/static below root. */
  @Parameter(property = "callgraph.outputDirectory")
  private File outputDirectory;

  /** Only classes whose name starts with one of these (comma separated) are analyzed. */
  @Parameter(property = "callgraph.prefix", defaultValue = "com.dremio")
  private String prefix;

  /** Regular expression for classes that are left out. */
  @Parameter(property = "callgraph.exclude", defaultValue = "\\.legacy\\.|\\.proto\\.")
  private String exclude;

  /**
   * Libraries whose calls are kept (as leaf entries with the library name and version), as comma
   * separated class name prefixes. Calls into other libraries are left out.
   */
  @Parameter(property = "callgraph.libraries", defaultValue = "org.apache.calcite,org.apache.arrow,"
      + "org.apache.hadoop,org.apache.iceberg,org.apache.parquet,org.apache.hive")
  private String libraries;

  /** Call stacks per method in the class reports; 0 switches them off, -1 means no bound. */
  @Parameter(property = "callgraph.stack.count", defaultValue = "10")
  private int stackCount;

  /** Most frames per call stack; -1 means no bound. */
  @Parameter(property = "callgraph.stack.depth", defaultValue = "10")
  private int stackDepth;

  /** Search steps per method before the shortest unfinished paths are used; -1 means no cap. */
  @Parameter(property = "callgraph.stack.steps", defaultValue = "20000")
  private int stackSteps;

  @Override
  public void execute() throws MojoExecutionException {
    if (!dryRun && Runtime.getRuntime().maxMemory() < MIN_HEAP_BYTES) {
      getLog().warn("callgraph: less than 4 GB heap; a big code base needs more,"
          + " for example MAVEN_OPTS=-Xmx16g");
    }
    if (pullDependencies) {
      pullDependencies();
    }
    Path out = outputDirectory == null
        ? root.toPath().resolve("target/callgraph/static") : outputDirectory.toPath();
    List<String> arguments = new ArrayList<>(List.of(
        "build",
        "--root", root.getAbsolutePath(),
        "--out", out.toString(),
        "--prefix", prefix,
        "--exclude", exclude,
        "--external", libraries,
        "--mode", mode,
        "--stack-count", String.valueOf(stackCount),
        "--stack-depth", String.valueOf(stackDepth),
        "--stack-steps", String.valueOf(stackSteps),
        "--dry-run", String.valueOf(dryRun)));
    try {
      StaticGraph.main(arguments.toArray(String[]::new));
    } catch (Exception e) {
      throw new MojoExecutionException("static analysis failed", e);
    }
  }

  /** Writes target/classpath.txt for every module of the build. */
  private void pullDependencies() throws MojoExecutionException {
    for (MavenProject module : session.getProjects()) {
      DependencyResolutionRequest request =
          new DefaultDependencyResolutionRequest(module, session.getRepositorySession());
      request.setResolutionFilter(new ScopeDependencyFilter(null, List.of("test")));
      DependencyResolutionResult result;
      try {
        result = dependenciesResolver.resolve(request);
      } catch (DependencyResolutionException e) {
        getLog().warn("callgraph: some dependencies of " + module.getArtifactId()
            + " could not be resolved: " + e.getMessage());
        result = e.getResult();
      }
      List<String> jars = new ArrayList<>();
      for (Dependency dependency : result.getDependencies()) {
        Artifact artifact = dependency.getArtifact();
        if (artifact.getFile() != null && artifact.getFile().getName().endsWith(".jar")) {
          jars.add(artifact.getFile().getAbsolutePath());
        }
      }
      if (dryRun) {
        getLog().info("callgraph (dry run): " + module.getArtifactId() + " would get "
            + jars.size() + " jars in its classpath.txt");
        continue;
      }
      try {
        Path target = Path.of(module.getBuild().getDirectory());
        Files.createDirectories(target);
        Files.writeString(target.resolve("classpath.txt"), String.join(File.pathSeparator, jars));
      } catch (IOException e) {
        throw new MojoExecutionException("cannot write the classpath of " + module.getArtifactId(), e);
      }
    }
  }
}
