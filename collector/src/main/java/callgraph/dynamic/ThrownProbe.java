package callgraph.dynamic;

import kieker.monitoring.core.registry.ControlFlowRegistry;
import org.aspectj.lang.JoinPoint;
import org.aspectj.lang.annotation.AfterThrowing;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.DeclarePrecedence;

/**
 * Remembers which monitored calls ended with an exception. It must run before Kieker's own advice
 * closes the call, so it is declared with lower precedence than the Kieker probe.
 */
@Aspect
@DeclarePrecedence("callgraph.MethodExecutionProbe, callgraph.dynamic.ThrownProbe")
public class ThrownProbe {
  private static final int MAX_MESSAGE = 160;

  @AfterThrowing(
      pointcut = "execution(* *(..)) && !within(callgraph..*) && !within(kieker..*)"
          + " && !within(ch.qos.logback..*)",
      throwing = "thrown")
  public void afterThrowing(JoinPoint joinPoint, Throwable thrown) {
    try {
      long traceId = ControlFlowRegistry.INSTANCE.recallThreadLocalTraceId();
      if (traceId < 0) {
        return;
      }
      String methodId = AggregatedTree.simplify(joinPoint.getSignature().toLongString());
      ThrownRegistry.record(traceId, methodId, describe(thrown));
    } catch (RuntimeException ignored) {
      // monitoring must never change the behaviour of the monitored code
    }
  }

  private static String describe(Throwable thrown) {
    String message = String.valueOf(thrown.getMessage()).replaceAll("[\\t\\r\\n\\u001f]+", " ");
    if (message.length() > MAX_MESSAGE) {
      message = message.substring(0, MAX_MESSAGE) + "...";
    }
    return thrown.getClass().getSimpleName() + ": " + message;
  }
}
