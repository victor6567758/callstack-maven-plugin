package callgraph.maven;

import java.util.Arrays;

/** How the plugin adds to values that other plugins or the user may have set already. */
final class PropertyValues {
  private PropertyValues() {}

  /** Puts the addition in front of an existing space separated value such as an argLine. */
  static String prepend(String existing, String addition) {
    return existing == null || existing.isBlank() ? addition : addition + " " + existing;
  }

  /** Adds one element to a comma separated list, once. */
  static String appendElement(String existing, String element) {
    if (existing == null || existing.isBlank()) {
      return element;
    }
    return Arrays.asList(existing.split(",")).contains(element) ? existing : existing + "," + element;
  }
}
