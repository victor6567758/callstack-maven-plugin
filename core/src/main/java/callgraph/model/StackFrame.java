package callgraph.model;

import java.util.List;

/**
 * One method on a call stack (static).
 *
 * @param lines lines in this method where it calls the next frame; empty for the last frame
 * @param via the declared target when the call went through an interface or base class, else null
 */
public record StackFrame(String method, List<Integer> lines, String via) {}
