package callgraph;

import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

/** Decides which classes and methods belong in the graph. */
final class Filter {
  private final List<String> prefixes;
  private final Pattern exclude;
  private static final Pattern NOISY_EXTERNAL = Pattern.compile("^org\\.apache\\.arrow\\.(memory|vector)\\.");

  private final List<String> externalPrefixes;
  private final boolean hideStaticInit;

  Filter(String prefixesCsv, String excludeRegex, boolean hideStaticInit, String externalCsv) {
    this.prefixes = Arrays.stream(prefixesCsv.split(",")).map(String::trim).toList();
    this.exclude = Pattern.compile(excludeRegex);
    this.hideStaticInit = hideStaticInit;
    this.externalPrefixes = externalCsv.isBlank()
        ? List.of()
        : Arrays.stream(externalCsv.split(",")).map(String::trim).toList();
  }

  /** Library classes whose calls are kept as leaf entries (not expanded). */
  boolean acceptsExternal(String className) {
    return externalPrefixes.stream().anyMatch(className::startsWith)
        && !NOISY_EXTERNAL.matcher(className).find();
  }

  boolean acceptsClass(String className) {
    boolean included = prefixes.stream().anyMatch(className::startsWith);
    return included && !exclude.matcher(className).find();
  }

  boolean acceptsMethod(String className, String methodName) {
    return acceptsClass(className) && !(hideStaticInit && methodName.equals("<clinit>"));
  }
}
