package callgraph.model;

import java.util.List;

/**
 * One call site group inside a method (static).
 *
 * @param kind static, special, virtual or interface
 * @param implementations possible overriding targets that are shown; empty when none differ
 * @param implementationCount total number of possible targets
 * @param libraryOnly the target is library code and is not expanded
 * @param library Maven artifact (group:artifact:version) of the target's class, or null
 */
public record CallEntry(
    String declared,
    String kind,
    List<Integer> lines,
    List<String> implementations,
    int implementationCount,
    boolean libraryOnly,
    String library) {

  public CallEntry(String declared, String kind, List<Integer> lines,
      List<String> implementations, int implementationCount, boolean libraryOnly) {
    this(declared, kind, lines, implementations, implementationCount, libraryOnly, null);
  }
}
