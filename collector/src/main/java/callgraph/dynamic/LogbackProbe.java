package callgraph.dynamic;

import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.annotation.Before;

/**
 * Records the events Logback delivers to its appenders: the formatted message and the exception, for
 * every logger, also the ones that are not in the measured packages. Logback is only named in the
 * pointcut and read by reflection, so this runs where Logback is not on the classpath.
 */
@Aspect
public class LogbackProbe {
  @Before("execution(* ch.qos.logback.classic.Logger.callAppenders(..)) && args(event)")
  public void beforeAppenders(Object event) {
    LogbackEvents.record(event);
  }
}
