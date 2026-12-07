package callgraph.model;

/** A caller to callee edge with its observed call count and total time (dynamic only). */
public record EdgeSummary(String caller, String callee, long calls, long nanos) {}
