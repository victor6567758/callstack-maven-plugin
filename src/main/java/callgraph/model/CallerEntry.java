package callgraph.model;

/**
 * A direct caller of a method (static).
 *
 * @param module module of the caller, or null when unknown
 * @param via the declared target when it differs from the method itself, otherwise null
 */
public record CallerEntry(String caller, String module, String via) {}
