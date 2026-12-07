package callgraph.model;

import java.util.List;

/**
 * A path of calls ending at a method (static); frames run from the outermost caller to the method.
 *
 * @param open more callers exist above the first frame, or the search was cut
 */
public record CallStackEntry(List<StackFrame> frames, boolean open) {}
