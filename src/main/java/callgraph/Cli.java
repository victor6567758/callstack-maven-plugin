package callgraph;

import java.util.Arrays;

/**
 * Command line entry of the runnable jar (make cli).
 *
 * <pre>
 *   java -jar callgraph-cli.jar static build|list|callees|callers|stacks|path ...
 *   java -jar callgraph-cli.jar dynamic stacks|tree PATTERN --module-dir DIR ...
 *   java -jar callgraph-cli.jar report --root DIR --module-dir DIR ...
 * </pre>
 */
public final class Cli {
  private Cli() {}

  public static void main(String[] argv) throws Exception {
    if (argv.length == 0) {
      usage();
      return;
    }
    String[] rest = Arrays.copyOfRange(argv, 1, argv.length);
    switch (argv[0]) {
      case "static" -> StaticGraph.main(rest);
      case "dynamic" -> DynamicQuery.main(rest);
      case "report" -> DynamicReport.main(rest);
      default -> usage();
    }
  }

  private static void usage() {
    System.out.println("usage: static <build|list|callees|callers|stacks|path> ... |"
        + " dynamic <stacks|tree> PATTERN --module-dir DIR ... | report --root DIR --module-dir DIR");
  }
}
