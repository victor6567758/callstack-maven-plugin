package callgraph;

import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Command line entry of the runnable jar (make cli). Query output goes to stdout; messages and
 * errors go through SLF4J (Logback, see logback.xml).
 *
 * <pre>
 *   java -jar callgraph-cli.jar static build|list|callees|callers|stacks|path ...
 *   java -jar callgraph-cli.jar dynamic stacks|tree|logs PATTERN --module-dir DIR ...
 *   java -jar callgraph-cli.jar report --root DIR --module-dir DIR ...
 * </pre>
 */
public final class Cli {
  private static final Logger LOG = LoggerFactory.getLogger(Cli.class);

  private Cli() {}

  public static void main(String[] argv) {
    System.exit(run(argv));
  }

  /** Runs the command and returns the exit code: 0 on success, 1 when the command failed. */
  static int run(String[] argv) {
    if (argv.length == 0) {
      usage();
      return 0;
    }
    String[] rest = Arrays.copyOfRange(argv, 1, argv.length);
    try {
      switch (argv[0]) {
        case "static" -> StaticGraph.main(rest);
        case "dynamic" -> DynamicQuery.main(rest);
        case "report" -> DynamicReport.main(rest);
        default -> usage();
      }
      return 0;
    } catch (Exception e) {
      LOG.error("{} failed: {}", argv[0], e.getMessage(), e);
      return 1;
    }
  }

  private static void usage() {
    LOG.info("usage: static <build|list|callees|callers|stacks|path> ... |"
        + " dynamic <stacks|tree|logs> PATTERN --module-dir DIR ... | report --root DIR --module-dir DIR");
  }
}
