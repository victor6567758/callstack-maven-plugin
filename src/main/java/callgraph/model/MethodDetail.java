package callgraph.model;

import java.util.List;

/**
 * Calls, callers and call stacks of one method (static).
 *
 * @param moreCalls calls that exist but are not listed
 * @param moreCallers callers that exist but are not listed
 * @param stacks paths from an entry point down to this method, shortest first; may be empty
 */
public record MethodDetail(
    String signature,
    String file,
    int line,
    List<CallEntry> calls,
    int moreCalls,
    List<CallerEntry> callers,
    int moreCallers,
    List<CallStackEntry> stacks) {

  public MethodDetail(String signature, String file, int line, List<CallEntry> calls,
      int moreCalls, List<CallerEntry> callers, int moreCallers) {
    this(signature, file, line, calls, moreCalls, callers, moreCallers, List.of());
  }
}
