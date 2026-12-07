package callgraph;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Static call graph for a Dremio checkout.
 *
 * <pre>
 *   build   --root DIR --out DIR [--prefix com.dremio] [--exclude REGEX] [--max-impls N]
 *           [--stack-count N] [--stack-depth N] [--stack-steps N]
 *           call stacks per method in the class reports: default 10, 10, 20000; a count of 0
 *           switches them off; -1 means no bound (steps: no cap on the search either)
 *   list    PATTERN [--index FILE]
 *   callees PATTERN [--depth N] [--impls N] [--max-lines N] [--index FILE]
 *   callers PATTERN [--depth N] [--max-lines N] [--index FILE]
 *   stacks  PATTERN [--depth N] [--max N] [--index FILE]
 *   path    FROM TO [--depth N] [--max N] [--index FILE]
 * </pre>
 *
 * PATTERN is a regex matched against ids like {@code com.example.Foo#bar(String,int)}.
 */
public final class StaticGraph {
  private static final Logger LOG = LoggerFactory.getLogger(StaticGraph.class);

  private StaticGraph() {}

  public static void main(String[] argv) throws Exception {
    if (argv.length == 0) {
      LOG.info("usage: build | list | callees | callers | stacks | path (see class javadoc)");
      return;
    }
    String command = argv[0];
    Args args = Args.parse(Arrays.copyOfRange(argv, 1, argv.length));
    if (command.equals("build")) {
      build(args);
    } else {
      Queries.run(command, args);
    }
  }

  private static void build(Args args) throws Exception {
    Path root = Path.of(args.require("root"));
    Path out = Path.of(args.require("out"));
    Filter filter = new Filter(
        args.get("prefix", "com.dremio"),
        args.get("exclude", "\\.legacy\\.|\\.proto\\."),
        Boolean.parseBoolean(args.get("hide-clinit", "true")),
        args.get("external", "org.apache.calcite,org.apache.arrow,org.apache.hadoop,"
            + "org.apache.iceberg,org.apache.parquet,org.apache.hive"));

    ProjectScanner.Scan scan = ProjectScanner.scan(root);
    LOG.info("discovered: module class dirs={} library jars={} classes={}",
        scan.appDirs(), scan.libJars(), scan.moduleByClass().size());

    boolean direct = !isFullMode(args.get("mode", "short"));
    Reports.StackOptions stacks = Reports.StackOptions.from(args);
    if (Boolean.parseBoolean(args.get("dry-run", "false"))) {
      LOG.info("callgraph (dry run): would analyze {} class folders and {} library jars"
              + " below {} ({} mode), call stacks per method: count={} depth={} steps={},"
              + " output {}",
          scan.appDirs(), scan.libJars(), root, direct ? "short" : "full", stacks.count(),
          stacks.depth(), stacks.steps(), out);
      return;
    }
    CallIndex index = new GraphBuilder(scan, filter, args.getInt("max-impls", 100), direct).build();
    Path raw = out.resolve("raw");
    Path report = out.resolve("report");
    Files.createDirectories(raw);
    Files.createDirectories(report);
    index.write(raw.resolve("index.tsv"));
    index.buildLookups();
    Reports.write(index, report, stacks);
    LOG.info("index written to {}", raw);
    LOG.info("reports written under {}", report);
  }

  /** "full" (or "cha") is the class hierarchy call graph; "short" (or "direct") the fast pass. */
  private static boolean isFullMode(String mode) {
    return switch (mode) {
      case "full", "cha" -> true;
      case "short", "direct" -> false;
      default -> throw new IllegalArgumentException(
          "unknown mode " + mode + ", use short or full");
    };
  }
}
