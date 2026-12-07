package callgraph.maven;

import callgraph.DynamicQuery;
import callgraph.StaticGraph;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.apache.maven.plugin.AbstractMojo;
import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.Parameter;

/**
 * Query: pulls call stacks (and callees, callers, paths, trees) of a method from the data that
 * {@code static} or {@code dynamic} generated, and prints them. This is the goal an LLM uses.
 *
 * <pre>
 *   mvn callgraph:query -Dcallgraph.method='MyService#total'
 *   mvn callgraph:query -Dcallgraph.source=dynamic -Dcallgraph.method='MyService#total'
 * </pre>
 */
@Mojo(name = "query", requiresProject = false, aggregator = true, threadSafe = true)
public class QueryMojo extends AbstractMojo {
  private static final Set<String> STATIC_COMMANDS =
      Set.of("stacks", "callees", "callers", "list", "path");
  private static final Set<String> DYNAMIC_COMMANDS = Set.of("stacks", "tree", "logs");

  /** Which data to ask: static (from callgraph:static) or dynamic (from callgraph:dynamic). */
  @Parameter(property = "callgraph.source", defaultValue = "static")
  private String source;

  /**
   * What to print. static: stacks (call stacks that reach the method, the default), callees,
   * callers, list (matching methods), path (needs callgraph.to). dynamic: stacks, tree, logs (the log
   * events recorded with the calls at and below the method).
   */
  @Parameter(property = "callgraph.command", defaultValue = "stacks")
  private String command;

  /** The method, as a regular expression on ids like com.acme.MyService#total. */
  @Parameter(property = "callgraph.method", required = true)
  private String method;

  /** The method a path leads to (command path). */
  @Parameter(property = "callgraph.to")
  private String to;

  /** Most frames per stack or tree levels; -1 means no bound. The tool's default if not set. */
  @Parameter(property = "callgraph.depth")
  private Integer depth;

  /** Most stacks or paths printed. The tool's default if not set. */
  @Parameter(property = "callgraph.max")
  private Integer max;

  /** Dynamic only: comma separated id prefixes; other frames are hidden, for example com.acme. */
  @Parameter(property = "callgraph.only")
  private String only;

  /** Static: the index to read; default is target/callgraph/static/raw/index.tsv below root. */
  @Parameter(property = "callgraph.index")
  private File index;

  /** Dynamic: the module whose recordings are read; default is the folder Maven started in. */
  @Parameter(property = "callgraph.module")
  private File module;

  /** Dynamic logs, stacks and tree: smallest log level shown (TRACE, DEBUG, INFO, WARN, ERROR). */
  @Parameter(property = "callgraph.level")
  private String level;

  /** Dynamic: only log events whose text matches this regular expression. */
  @Parameter(property = "callgraph.grep")
  private String grep;

  /** Dynamic tree: only the branches that lead to a frame that threw an exception. */
  @Parameter(property = "callgraph.thrownOnly", defaultValue = "false")
  private boolean thrownOnly;

  @Parameter(property = "callgraph.root", defaultValue = "${session.executionRootDirectory}")
  private File root;

  @Override
  public void execute() throws MojoExecutionException {
    boolean dynamic = source.equals("dynamic");
    if (!dynamic && !source.equals("static")) {
      throw new MojoExecutionException("unknown source " + source + ", use static or dynamic");
    }
    Set<String> allowed = dynamic ? DYNAMIC_COMMANDS : STATIC_COMMANDS;
    if (!allowed.contains(command)) {
      throw new MojoExecutionException("unknown command " + command + " for the " + source
          + " source, use one of " + allowed);
    }
    List<String> arguments = new ArrayList<>(List.of(command, method));
    if (command.equals("path")) {
      if (to == null || to.isBlank()) {
        throw new MojoExecutionException("the path command needs callgraph.to");
      }
      arguments.add(to);
    }
    if (dynamic) {
      arguments.addAll(List.of("--module-dir", (module == null ? root : module).getAbsolutePath()));
      if (only != null && !only.isBlank()) {
        arguments.addAll(List.of("--only", only));
      }
      if (thrownOnly) {
        arguments.addAll(List.of("--thrown-only", "true"));
      }
      if (level != null && !level.isBlank()) {
        arguments.addAll(List.of("--level", level));
      }
      if (grep != null && !grep.isBlank()) {
        arguments.addAll(List.of("--grep", grep));
      }
    } else {
      Path indexFile = index == null
          ? root.toPath().resolve("target/callgraph/static/raw/index.tsv") : index.toPath();
      arguments.addAll(List.of("--index", indexFile.toString()));
    }
    if (depth != null) {
      arguments.addAll(List.of("--depth", String.valueOf(depth)));
    }
    if (max != null) {
      arguments.addAll(List.of("--max", String.valueOf(max)));
    }
    try {
      if (dynamic) {
        DynamicQuery.main(arguments.toArray(String[]::new));
      } else {
        StaticGraph.main(arguments.toArray(String[]::new));
      }
    } catch (Exception e) {
      throw new MojoExecutionException("query failed", e);
    }
  }
}
