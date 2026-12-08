package callgraph.dynamic;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.slf4j.Logger;
import org.slf4j.helpers.FormattingTuple;
import org.slf4j.helpers.MessageFormatter;

/**
 * Records the calls to SLF4J loggers in the measured code, whatever the logging backend is. When
 * the backend is Logback its own probe has already recorded the event, and this one adds nothing.
 */
@Aspect
public class Slf4jLogProbe {
  private static final Map<String, Method> ENABLED_CHECKS = new ConcurrentHashMap<>();

  @Around("(call(* org.slf4j.Logger.trace(..)) || call(* org.slf4j.Logger.debug(..))"
      + " || call(* org.slf4j.Logger.info(..)) || call(* org.slf4j.Logger.warn(..))"
      + " || call(* org.slf4j.Logger.error(..)))"
      + " && !within(callgraph..*) && !within(kieker..*)")
  public Object around(ProceedingJoinPoint joinPoint) throws Throwable {
    LogCapture.beginCall();
    Object result = joinPoint.proceed();
    try {
      afterCall(joinPoint.getTarget(), joinPoint.getSignature().getName(), joinPoint.getArgs());
    } catch (RuntimeException ignored) {
      // monitoring must never change the behaviour of the monitored code
    }
    return result;
  }

  private static void afterCall(Object target, String method, Object[] arguments) {
    String level = method.toUpperCase(Locale.ROOT);
    if (LogCapture.backendRecorded() || !LogCapture.wanted(level) || !(target instanceof Logger)
        || !enabled(target, method)) {
      return;
    }
    int template = templateIndex(arguments);
    if (template < 0) {
      return;
    }
    FormattingTuple formatted =
        MessageFormatter.arrayFormat((String) arguments[template], parameters(arguments, template));
    Throwable thrown = formatted.getThrowable();
    LogCapture.record(level, ((Logger) target).getName(), Thread.currentThread().getName(),
        formatted.getMessage(), thrown == null ? null : stackTrace(thrown), false);
  }

  private static String stackTrace(Throwable thrown) {
    StringWriter text = new StringWriter();
    thrown.printStackTrace(new PrintWriter(text));
    return text.toString().stripTrailing();
  }

  /** The message is the first String argument; a Marker may come before it. */
  private static int templateIndex(Object[] arguments) {
    for (int i = 0; i < arguments.length && i < 2; i++) {
      if (arguments[i] instanceof String) {
        return i;
      }
    }
    return -1;
  }

  /** The arguments after the message; the varargs form arrives as one array. */
  private static Object[] parameters(Object[] arguments, int template) {
    int count = arguments.length - template - 1;
    if (count == 1 && arguments[template + 1] instanceof Object[]) {
      return (Object[]) arguments[template + 1];
    }
    Object[] rest = new Object[count];
    System.arraycopy(arguments, template + 1, rest, 0, count);
    return rest;
  }

  /** Asks the logger whether the level is on: isInfoEnabled() and the like. */
  private static boolean enabled(Object logger, String method) {
    try {
      Method check = ENABLED_CHECKS.get(method);
      if (check == null) {
        String name = "is" + Character.toUpperCase(method.charAt(0)) + method.substring(1) + "Enabled";
        check = Logger.class.getMethod(name);
        ENABLED_CHECKS.put(method, check);
      }
      return (Boolean) check.invoke(logger);
    } catch (ReflectiveOperationException | RuntimeException e) {
      return true;
    }
  }
}
