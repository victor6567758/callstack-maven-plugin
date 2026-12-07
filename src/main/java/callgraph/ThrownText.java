package callgraph;

/** Formats how often a call threw, relative to how often it ran. */
final class ThrownText {
  private ThrownText() {}

  /** "Type: message", plus "(N of M calls)" or "(all M calls)" when the node ran more than once. */
  static String format(String text, long count, long calls) {
    if (calls <= 1) {
      return text;
    }
    return text + (count >= calls ? " (all " + calls + " calls)" : " (" + count + " of " + calls + " calls)");
  }
}
