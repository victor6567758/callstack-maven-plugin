package callgraph.dynamic;

import java.lang.reflect.Method;

/** Reads a Logback ILoggingEvent by reflection and hands it to {@link LogCapture}. */
final class LogbackEvents {
  private static volatile Accessors accessors;

  private LogbackEvents() {}

  static void record(Object event) {
    try {
      Accessors found = accessors(event);
      String level = String.valueOf(found.level.invoke(event));
      Object thrown = found.throwable.invoke(event);
      LogCapture.record(level, String.valueOf(found.logger.invoke(event)),
          String.valueOf(found.thread.invoke(event)), String.valueOf(found.message.invoke(event)),
          thrown == null ? null : stackTrace(found, thrown), true);
    } catch (ReflectiveOperationException | RuntimeException e) {
      // monitoring must never change the behaviour of the monitored code
    }
  }

  private static String stackTrace(Accessors found, Object thrown)
      throws ReflectiveOperationException {
    return String.valueOf(found.stackTrace.invoke(null, thrown)).stripTrailing();
  }

  private static Accessors accessors(Object event) throws ReflectiveOperationException {
    Accessors found = accessors;
    if (found == null) {
      ClassLoader loader = event.getClass().getClassLoader();
      Class<?> events = Class.forName("ch.qos.logback.classic.spi.ILoggingEvent", false, loader);
      Class<?> throwables = Class.forName("ch.qos.logback.classic.spi.IThrowableProxy", false, loader);
      Class<?> util = Class.forName("ch.qos.logback.classic.spi.ThrowableProxyUtil", false, loader);
      found = new Accessors(events.getMethod("getLevel"), events.getMethod("getLoggerName"),
          events.getMethod("getThreadName"), events.getMethod("getFormattedMessage"),
          events.getMethod("getThrowableProxy"), util.getMethod("asString", throwables));
      accessors = found;
    }
    return found;
  }

  private static final class Accessors {
    final Method level;
    final Method logger;
    final Method thread;
    final Method message;
    final Method throwable;
    final Method stackTrace;

    Accessors(Method level, Method logger, Method thread, Method message, Method throwable,
        Method stackTrace) {
      this.level = level;
      this.logger = logger;
      this.thread = thread;
      this.message = message;
      this.throwable = throwable;
      this.stackTrace = stackTrace;
    }
  }
}
