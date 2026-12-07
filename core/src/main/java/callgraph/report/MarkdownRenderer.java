package callgraph.report;

import callgraph.model.CallEntry;
import callgraph.model.CallNode;
import callgraph.model.CallStackEntry;
import callgraph.model.CallTree;
import callgraph.model.CallerEntry;
import callgraph.model.ClassReport;
import callgraph.model.EdgeSummary;
import callgraph.model.Kind;
import callgraph.model.MethodDetail;
import callgraph.model.MethodSummary;
import callgraph.model.StackFrame;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Renders a {@link ClassReport} as Markdown; the one place that defines the report format. */
public final class MarkdownRenderer {
  private static final String STATIC_KIND =
      "static (bytecode analysis of all direct calls; no runtime counts, so statistics are"
          + " caller and callee counts)";
  private static final String DYNAMIC_KIND =
      "dynamic (calls recorded while this test class ran, with counts and times)";

  private static final List<String> STATIC_LEGEND = List.of(
      "Method ids: `fully.qualified.Class#method(ParamTypes)`.",
      "Read as: `Calls:` lists direct calls with source line numbers; `implementations (N)` ="
          + " possible overriding targets; `Called by:` = direct callers; `library code, not"
          + " expanded` = call into a library, shown as a leaf; `{name}` = the library the target"
          + " belongs to (versions are in the class header and in INDEX.md); `Call stacks` ="
          + " paths from an entry point (no callers in the analyzed code) down to the method.",
      "Not visible here: reflection, injection, RPC and callbacks from libraries. Use the dynamic"
          + " reports under `<module>/target/callgraph/dynamic/report/` for runtime paths.");

  private static final List<String> DYNAMIC_LEGEND = List.of(
      "Method ids: `fully.qualified.Class#method` (no parameter types; the static reports add"
          + " them).",
      "Read as: trees show `caller` then indented `callee`; `xN` = number of calls, time ="
          + " summed wall time including callees; `{name}` = the library the method belongs to (no"
          + " tag = Dremio code; versions are listed at the end and in INDEX.md); `!! threw` = the"
          + " call ended with that exception, the deepest frame carrying it is where it started.",
      "Counterpart: static reports under"
          + " `target/callgraph/static/report/<module>/<package>/<Class>.md` (repository root)"
          + " list all direct calls, including paths this test did not run.");

  private static final int MAX_IMPLEMENTATIONS_SHOWN = 5;

  private final int maxTreeDepth;
  private final int maxTreeLines;
  private int remainingTreeLines;
  private boolean treesTruncated;
  private final Set<String> librariesInTrees = new TreeSet<>();

  public MarkdownRenderer(int maxTreeDepth) {
    this(maxTreeDepth, Integer.MAX_VALUE);
  }

  /** Call trees stop after {@code maxTreeLines} lines per report, with a note on how to see more. */
  public MarkdownRenderer(int maxTreeDepth, int maxTreeLines) {
    this.maxTreeDepth = maxTreeDepth;
    this.maxTreeLines = maxTreeLines;
  }

  public String render(ClassReport report) {
    remainingTreeLines = maxTreeLines;
    treesTruncated = false;
    librariesInTrees.clear();
    boolean dynamic = report.kind() == Kind.DYNAMIC;
    StringBuilder sb = new StringBuilder();
    sb.append("# ").append(dynamic ? "Dynamic" : "Static").append(" call graph: `")
        .append(report.className()).append("`\n\n");
    sb.append("- Kind: ").append(dynamic ? DYNAMIC_KIND : STATIC_KIND).append('\n');
    sb.append("- Module: `").append(report.module()).append("`\n");
    report.facts().forEach(fact -> sb.append("- ").append(fact).append('\n'));
    if (report.sourceFile() != null) {
      sb.append("- Source: `").append(report.sourceFile()).append("`\n");
    }
    (dynamic ? DYNAMIC_LEGEND : STATIC_LEGEND).forEach(line -> sb.append("- ").append(line).append('\n'));
    sb.append('\n');

    appendMostCalled(sb, report.mostCalled(), dynamic);
    appendEdges(sb, report.topEdges());
    appendMethods(sb, report.methods());
    appendTrees(sb, report.trees());
    return sb.toString();
  }

  /** "org.apache.calcite:calcite-core:1.24.0" becomes "calcite-core". */
  public static String libraryName(String artifact) {
    String[] parts = artifact.split(":");
    return parts.length == 3 ? parts[1] : artifact;
  }

  public static String duration(long nanos) {
    return nanos >= 1_000_000
        ? String.format(Locale.ROOT, "%.1f ms", nanos / 1e6)
        : String.format(Locale.ROOT, "%.0f us", nanos / 1e3);
  }

  private static void appendMostCalled(StringBuilder sb, List<MethodSummary> rows, boolean dynamic) {
    if (rows.isEmpty()) {
      return;
    }
    if (dynamic) {
      sb.append("## Most called methods\n\n| Calls | Callers | Callees | Method |\n|---:|---:|---:|---|\n");
      rows.forEach(row -> sb.append("| ").append(row.executions()).append(" | ")
          .append(row.callers()).append(" | ").append(row.callees()).append(" | `")
          .append(row.id()).append("` |\n"));
    } else {
      sb.append("## Methods by number of callers\n\n| Callers | Callees | Method |\n|---:|---:|---|\n");
      rows.forEach(row -> sb.append("| ").append(row.callers()).append(" | ")
          .append(row.callees()).append(" | `").append(row.id()).append("` |\n"));
    }
    sb.append('\n');
  }

  private static void appendEdges(StringBuilder sb, List<EdgeSummary> edges) {
    if (edges.isEmpty()) {
      return;
    }
    sb.append("## Top caller -> callee edges\n\n| Calls | Total | Caller | Callee |\n|---:|---:|---|---|\n");
    edges.forEach(edge -> sb.append("| ").append(edge.calls()).append(" | ")
        .append(duration(edge.nanos())).append(" | `").append(edge.caller()).append("` | `")
        .append(edge.callee()).append("` |\n"));
    sb.append('\n');
  }

  private static void appendMethods(StringBuilder sb, List<MethodDetail> methods) {
    if (methods.isEmpty()) {
      return;
    }
    sb.append("## Methods\n\n");
    for (MethodDetail method : methods) {
      appendMethod(sb, method);
    }
  }

  private static void appendMethod(StringBuilder sb, MethodDetail method) {
    sb.append("### `").append(method.signature()).append('`');
    if (method.line() > 0 && method.file() != null) {
      sb.append(" (").append(method.file()).append(':').append(method.line()).append(')');
    }
    sb.append("\n\n");
    if (!method.calls().isEmpty()) {
      sb.append("Calls:\n");
      method.calls().forEach(call -> appendCall(sb, call));
      if (method.moreCalls() > 0) {
        sb.append("- ... ").append(method.moreCalls()).append(" more\n");
      }
      sb.append('\n');
    }
    if (!method.callers().isEmpty()) {
      sb.append("Called by:\n");
      method.callers().forEach(caller -> appendCaller(sb, caller));
      if (method.moreCallers() > 0) {
        sb.append("- ... ").append(method.moreCallers()).append(" more\n");
      }
      sb.append('\n');
    }
    if (!method.stacks().isEmpty()) {
      sb.append("Call stacks (outermost first, shortest first; `:N` = line of the call, `...` ="
          + " more callers above or search cut):\n");
      method.stacks().forEach(stack -> appendStack(sb, stack));
      sb.append('\n');
    }
  }

  private static void appendStack(StringBuilder sb, CallStackEntry stack) {
    List<StackFrame> frames = stack.frames();
    StringJoiner path = new StringJoiner(" -> ");
    if (stack.open()) {
      path.add("...");
    }
    for (StackFrame frame : frames.subList(0, frames.size() - 1)) {
      StringBuilder part = new StringBuilder("`").append(frame.method()).append('`');
      if (!frame.lines().isEmpty()) {
        part.append(" :").append(
            frame.lines().stream().map(String::valueOf).collect(Collectors.joining(",")));
      }
      if (frame.via() != null) {
        part.append(" via `").append(frame.via()).append('`');
      }
      path.add(part);
    }
    path.add("(this method)");
    sb.append("- ").append(path).append('\n');
  }

  private static void appendCall(StringBuilder sb, CallEntry call) {
    sb.append("- `").append(call.declared()).append("` [").append(call.kind()).append(']');
    if (call.library() != null) {
      sb.append(" {").append(libraryName(call.library())).append('}');
    }
    if (call.libraryOnly()) {
      sb.append(" (library code, not expanded)");
    }
    if (!call.lines().isEmpty()) {
      sb.append(" line ").append(
          call.lines().stream().map(String::valueOf).collect(Collectors.joining(",")));
    }
    sb.append('\n');
    if (!call.implementations().isEmpty()) {
      sb.append("  - implementations (").append(call.implementationCount()).append("): ");
      sb.append(call.implementations().stream().limit(MAX_IMPLEMENTATIONS_SHOWN)
          .map(impl -> "`" + impl + "`").collect(Collectors.joining(", ")));
      if (call.implementationCount() > Math.min(MAX_IMPLEMENTATIONS_SHOWN, call.implementations().size())) {
        sb.append(", ...");
      }
      sb.append('\n');
    }
  }

  private static void appendCaller(StringBuilder sb, CallerEntry caller) {
    sb.append("- `").append(caller.caller()).append('`');
    if (caller.module() != null) {
      sb.append(" (").append(caller.module()).append(')');
    }
    if (caller.via() != null) {
      sb.append(" via `").append(caller.via()).append('`');
    }
    sb.append('\n');
  }

  private void appendTrees(StringBuilder sb, List<CallTree> trees) {
    if (trees.isEmpty()) {
      return;
    }
    sb.append("## Call trees by entry method\n");
    int linesPerTree = (int) Math.max(1, Math.min(Integer.MAX_VALUE, (long) maxTreeLines / trees.size()));
    for (CallTree tree : trees) {
      sb.append("\n### `").append(tree.entryMethod()).append('`');
      if (tree.calls() > 1) {
        sb.append(" x").append(tree.calls());
      }
      sb.append(" (").append(duration(tree.nanos())).append(")\n\n```\n");
      remainingTreeLines = linesPerTree;
      appendNodes(sb, tree.children(), 0);
      sb.append("```\n");
    }
    if (treesTruncated) {
      sb.append("\nCall trees stop after ").append(linesPerTree).append(" lines per entry method."
          + " The whole picture:"
          + " `java -cp <callgraph.jar> callgraph.DynamicQuery tree PATTERN --module-dir DIR`.\n");
    }
    if (!librariesInTrees.isEmpty()) {
      sb.append("\n## Libraries in these trees\n\n`{name}` on a call is the library it belongs to.\n\n");
      librariesInTrees.forEach(artifact -> sb.append("- `").append(artifact).append("`\n"));
    }
  }

  private void appendNodes(StringBuilder sb, List<CallNode> nodes, int depth) {
    for (CallNode node : nodes) {
      if (remainingTreeLines-- <= 0) {
        treesTruncated = true;
        return;
      }
      sb.append("  ".repeat(depth)).append(node.id());
      if (node.calls() > 1) {
        sb.append("  x").append(node.calls());
      }
      sb.append("  [").append(duration(node.nanos())).append("]");
      if (node.library() != null) {
        librariesInTrees.add(node.library());
        sb.append("  {").append(libraryName(node.library())).append('}');
      }
      node.thrown().forEach(text -> sb.append("  !! threw ").append(text));
      sb.append('\n');
      for (String log : node.logs()) {
        if (remainingTreeLines-- <= 0) {
          treesTruncated = true;
          return;
        }
        sb.append("  ".repeat(depth + 1)).append(">> log ").append(log).append('\n');
      }
      if (node.children().isEmpty()) {
        continue;
      }
      if (depth + 1 >= maxTreeDepth) {
        sb.append("  ".repeat(depth + 1)).append("...\n");
      } else {
        appendNodes(sb, node.children(), depth + 1);
      }
    }
  }
}
