package callgraph.maven;

import java.util.List;

/** The AspectJ load-time weaving configuration: which packages are measured and with which aspects. */
final class AopConfig {
  static final List<String> DEFAULT_INCLUDES =
      List.of("com.dremio..*", "org.apache.calcite..*", "org.apache.arrow..*");
  static final List<String> DEFAULT_EXCLUDES = List.of(
      "org.apache.arrow.memory..*",
      "org.apache.arrow.vector.ValueVector",
      "org.apache.arrow.vector.*Vector",
      "org.apache.arrow.util..*",
      "org.apache.calcite.util..*",
      "org.apache.calcite.linq4j..*",
      "com.dremio.exec.planner.sql.parser.impl..*",
      "org.apache.calcite.sql.parser.impl..*",
      "com.dremio.common.scanner..*",
      "com.dremio.exec.proto..*",
      "com.dremio..proto..*",
      "com.dremio.common.types.TypeProtos*");

  private AopConfig() {}

  /**
   * The probe aspects themselves must be inside the weaver scope so that they get woven too. With
   * logs, Logback's own Logger class is woven as well (its appender call is probed); the method
   * probe leaves Logback out, so that the logging framework does not fill the call trees.
   */
  static String render(List<String> includes, List<String> excludes, boolean logs) {
    StringBuilder sb = new StringBuilder("<aspectj>\n  <weaver>\n");
    sb.append("    <include within=\"callgraph.dynamic.ThrownProbe\"/>\n");
    if (logs) {
      sb.append("    <include within=\"callgraph.dynamic.Slf4jLogProbe\"/>\n");
      sb.append("    <include within=\"callgraph.dynamic.LogbackProbe\"/>\n");
      sb.append("    <include within=\"ch.qos.logback.classic.Logger\"/>\n");
    }
    includes.forEach(pattern -> sb.append("    <include within=\"").append(pattern).append("\"/>\n"));
    excludes.forEach(pattern -> sb.append("    <exclude within=\"").append(pattern).append("\"/>\n"));
    sb.append("  </weaver>\n  <aspects>\n");
    sb.append("    <aspect name=\"callgraph.dynamic.ThrownProbe\"/>\n");
    if (logs) {
      sb.append("    <aspect name=\"callgraph.dynamic.Slf4jLogProbe\"/>\n");
      sb.append("    <aspect name=\"callgraph.dynamic.LogbackProbe\"/>\n");
    }
    sb.append("    <concrete-aspect name=\"callgraph.MethodExecutionProbe\"\n");
    sb.append("                     extends=\"kieker.monitoring.probe.aspectj.operationExecution"
        + ".AbstractOperationExecutionAspect\">\n");
    sb.append("      <pointcut name=\"monitoredOperation\" expression=\"execution(* *(..))"
        + (logs ? " &amp;&amp; !within(ch.qos.logback..*)" : "") + "\"/>\n");
    sb.append("    </concrete-aspect>\n  </aspects>\n</aspectj>\n");
    return sb.toString();
  }
}
