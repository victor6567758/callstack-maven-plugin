package callgraph.model;

import java.util.List;

/** The call tree below one entry method, for example a test method. */
public record CallTree(String entryMethod, long calls, long nanos, List<CallNode> children) {}
