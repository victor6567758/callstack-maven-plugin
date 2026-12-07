package callgraph.model;

/**
 * One row of the per-class method statistics.
 *
 * @param executions how often the method ran (dynamic), or -1 when unknown (static)
 * @param callers number of distinct direct callers
 * @param callees number of distinct direct callees (static: call sites)
 */
public record MethodSummary(String id, long executions, long callers, long callees) {}
