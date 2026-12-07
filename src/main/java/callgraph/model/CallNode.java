package callgraph.model;

import java.util.List;

/**
 * A node of an aggregated call tree: the same call path is stored once with its totals.
 *
 * @param library Maven artifact (group:artifact:version) the method's class came from, or null
 * @param thrown exceptions the call ended with ("Type: message (N of M calls)"), empty if none
 */
public record CallNode(
    String id,
    long calls,
    long nanos,
    String library,
    List<String> thrown,
    List<CallNode> children) {

  public CallNode(String id, long calls, long nanos, List<String> thrown, List<CallNode> children) {
    this(id, calls, nanos, null, thrown, children);
  }

  public CallNode(String id, long calls, long nanos, List<CallNode> children) {
    this(id, calls, nanos, null, List.of(), children);
  }
}
