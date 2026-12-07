package callgraph.model;

import java.util.List;

/**
 * Everything one Markdown class report shows. Static and dynamic analysis both produce this, so
 * both are rendered by the same code. Sections that do not apply stay empty.
 *
 * @param sourceFile source file name, or null when unknown
 * @param facts extra header lines, each already formatted
 * @param mostCalled method statistics, most significant first
 * @param topEdges busiest caller to callee edges (dynamic)
 * @param methods per-method calls and callers (static)
 * @param trees call trees by entry method (dynamic)
 */
public record ClassReport(
    Kind kind,
    String className,
    String module,
    String sourceFile,
    List<String> facts,
    List<MethodSummary> mostCalled,
    List<EdgeSummary> topEdges,
    List<MethodDetail> methods,
    List<CallTree> trees) {}
