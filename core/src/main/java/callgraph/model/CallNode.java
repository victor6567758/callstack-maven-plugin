package callgraph.model;

import java.util.List;

/**
 * A node of an aggregated call tree: the same call path is stored once with its totals.
 *
 * @param library Maven artifact (group:artifact:version) the method's class came from, or null
 * @param thrown exceptions the call ended with ("Type: message (N of M calls)"), empty if none
 * @param logs log events of the call ("LEVEL logger: message", with "  xN" when repeated), empty if
 *     none
 */
public record CallNode(
    String id,
    long calls,
    long nanos,
    String library,
    List<String> thrown,
    List<String> logs,
    List<CallNode> children) {

  public CallNode(String id, long calls, long nanos, String library, List<String> thrown,
      List<CallNode> children) {
    this(id, calls, nanos, library, thrown, List.of(), children);
  }

  public CallNode(String id, long calls, long nanos, List<String> thrown, List<CallNode> children) {
    this(id, calls, nanos, null, thrown, List.of(), children);
  }

  public CallNode(String id, long calls, long nanos, List<CallNode> children) {
    this(id, calls, nanos, null, List.of(), List.of(), children);
  }
}
