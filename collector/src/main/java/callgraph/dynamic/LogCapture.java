package callgraph.dynamic;

import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * Turns a log event into a line of the log file, with the application method that logged it. Two
 * probes feed it: the SLF4J call sites (any SLF4J backend) and Logback's appender call (formatted
 * message, exception). When Logback records an event, the SLF4J probe skips the same call.
 */
public final class LogCapture {
  /** Smallest level that is recorded: TRACE, DEBUG, INFO, WARN, ERROR or OFF. */
  public static final String LEVEL_PROPERTY = "kieker.callgraph.logLevel";

  private static final List<String> LEVELS = List.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");
  private static final int OFF = 99;
  private static final int MIN_LEVEL = rank(System.getProperty(LEVEL_PROPERTY, "INFO"));
  private static final int MAX_MESSAGE = 10_000;
  private static final String[] INTERNAL = {
    "java.", "javax.", "jdk.", "sun.", "org.slf4j.", "ch.qos.logback.", "org.apache.logging.",
    "kieker.", "org.aspectj.", "callgraph."
  };
  private static final StackWalker WALKER = StackWalker.getInstance();
  /** Set by the Logback probe during a logging call, read by the SLF4J probe of the same call. */
  private static final ThreadLocal<boolean[]> BACKEND_SEEN =
      ThreadLocal.withInitial(() -> new boolean[1]);

  private LogCapture() {}

  /** Called by the SLF4J probe before the logging call. */
  public static void beginCall() {
    BACKEND_SEEN.get()[0] = false;
  }

  /** Whether the logging backend recorded an event since {@link #beginCall()}. */
  public static boolean backendRecorded() {
    return BACKEND_SEEN.get()[0];
  }

  public static boolean wanted(String level) {
    int rank = rank(level);
    return rank >= 0 && MIN_LEVEL != OFF && rank >= MIN_LEVEL;
  }

  /** Records an event; throwable is the stack trace text or null. Never throws. */
  public static void record(String level, String logger, String thread, String message,
      String throwable, boolean fromBackend) {
    try {
      if (fromBackend) {
        BACKEND_SEEN.get()[0] = true;
      }
      if (!wanted(level)) {
        return;
      }
      String method = loggingMethod();
      if (method == null) {
        return;
      }
      LogFile.append(thread, level, logger, method, limit(message), throwable);
    } catch (RuntimeException | LinkageError ignored) {
      // monitoring must never change the behaviour of the monitored code
    }
  }

  /**
   * The innermost application method on the stack, as Class#method, or an empty text when there is
   * none. Null when the event comes from the monitoring itself: Kieker logs while it starts, and
   * its registries must not be touched then, they are being initialized by this very call.
   */
  private static String loggingMethod() {
    return WALKER.walk(frames -> {
      for (Iterator<StackWalker.StackFrame> iterator = frames.iterator();
          iterator.hasNext(); ) {
        StackWalker.StackFrame frame = iterator.next();
        String className = frame.getClassName();
        if (className.startsWith("kieker.")) {
          return null;
        }
        if (!isInternal(className) && !className.contains("$AjcClosure")
            && !isWeaverMethod(frame.getMethodName())) {
          return className + "#" + frame.getMethodName();
        }
      }
      return "";
    });
  }

  /** Methods the weaver adds to a class: ajc$..., and the moved body of an around advice. */
  private static boolean isWeaverMethod(String name) {
    return name.startsWith("ajc$") || name.contains("_aroundBody");
  }

  private static boolean isInternal(String className) {
    for (String prefix : INTERNAL) {
      if (className.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  private static String limit(String message) {
    String text = String.valueOf(message);
    return text.length() > MAX_MESSAGE ? text.substring(0, MAX_MESSAGE) + "..." : text;
  }

  private static int rank(String level) {
    String name = level == null ? "" : level.trim().toUpperCase(Locale.ROOT);
    return name.equals("OFF") ? OFF : LEVELS.indexOf(name);
  }
}
