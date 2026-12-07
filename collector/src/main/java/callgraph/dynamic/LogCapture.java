package callgraph.dynamic;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import kieker.monitoring.core.controller.MonitoringController;
import kieker.monitoring.core.registry.ControlFlowRegistry;

/**
 * Turns a log event into a registry entry for the monitored method that logged it. Two probes feed
 * it: the SLF4J call sites (any SLF4J backend) and Logback's appender call (formatted message,
 * exception). When Logback records an event, the SLF4J probe skips the same call.
 */
public final class LogCapture {
  /** Smallest level that is recorded: TRACE, DEBUG, INFO, WARN, ERROR or OFF. */
  public static final String LEVEL_PROPERTY = "kieker.callgraph.logLevel";

  private static final List<String> LEVELS = List.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");
  private static final int OFF = 99;
  private static final int MIN_LEVEL = rank(System.getProperty(LEVEL_PROPERTY, "INFO"));
  private static final int MAX_MESSAGE = 300;
  private static final int MAX_CANDIDATES = 6;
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

  /** Records an event; throwable is "Type: message" or null. Never throws. */
  public static void record(String level, String logger, String message, String throwable,
      boolean fromBackend) {
    try {
      if (fromBackend) {
        BACKEND_SEEN.get()[0] = true;
      }
      if (!wanted(level)) {
        return;
      }
      List<String> methods = enclosingMethods();
      if (methods.isEmpty()) {
        return;
      }
      long traceId = ControlFlowRegistry.INSTANCE.recallThreadLocalTraceId();
      if (traceId < 0) {
        return;
      }
      long time = MonitoringController.getInstance().getTimeSource().getTime();
      LogRegistry.record(traceId, methods, time, text(level, logger, message, throwable));
    } catch (RuntimeException | LinkageError ignored) {
      // monitoring must never change the behaviour of the monitored code
    }
  }

  /**
   * The innermost methods of the application on the stack, as Class#method. Empty when the event
   * comes from the monitoring itself (Kieker logs while it starts, and its registries must not be
   * touched then: they are being initialized by this very call).
   */
  private static List<String> enclosingMethods() {
    return WALKER.walk(frames -> {
      Set<String> methods = new LinkedHashSet<>();
      for (Iterator<StackWalker.StackFrame> iterator = frames.iterator();
          iterator.hasNext() && methods.size() < MAX_CANDIDATES; ) {
        StackWalker.StackFrame frame = iterator.next();
        String className = frame.getClassName();
        if (methods.isEmpty() && className.startsWith("kieker.")) {
          return List.<String>of();
        }
        if (!isInternal(className) && !frame.getMethodName().startsWith("ajc$")) {
          methods.add(className + "#" + frame.getMethodName());
        }
      }
      return new ArrayList<>(methods);
    });
  }

  private static boolean isInternal(String className) {
    for (String prefix : INTERNAL) {
      if (className.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  static String text(String level, String logger, String message, String throwable) {
    String text = level + " " + logger + ": " + clean(String.valueOf(message));
    if (throwable != null) {
      text += " [" + clean(throwable) + "]";
    }
    return text;
  }

  private static String clean(String value) {
    String cleaned = value.replaceAll("[\\t\\r\\n\\u001f]+", " ");
    return cleaned.length() > MAX_MESSAGE ? cleaned.substring(0, MAX_MESSAGE) + "..." : cleaned;
  }

  private static int rank(String level) {
    String name = level == null ? "" : level.trim().toUpperCase(Locale.ROOT);
    return name.equals("OFF") ? OFF : LEVELS.indexOf(name);
  }
}
