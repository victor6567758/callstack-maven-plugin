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

  /** The probe aspect itself must be inside the weaver scope so that it gets woven too. */
  static String render(List<String> includes, List<String> excludes) {
    StringBuilder sb = new StringBuilder("<aspectj>\n  <weaver>\n");
    sb.append("    <include within=\"callgraph.dynamic.ThrownProbe\"/>\n");
    includes.forEach(pattern -> sb.append("    <include within=\"").append(pattern).append("\"/>\n"));
    excludes.forEach(pattern -> sb.append("    <exclude within=\"").append(pattern).append("\"/>\n"));
    sb.append("  </weaver>\n  <aspects>\n");
    sb.append("    <aspect name=\"callgraph.dynamic.ThrownProbe\"/>\n");
    sb.append("    <concrete-aspect name=\"callgraph.MethodExecutionProbe\"\n");
    sb.append("                     extends=\"kieker.monitoring.probe.aspectj.operationExecution"
        + ".AbstractOperationExecutionAspect\">\n");
    sb.append("      <pointcut name=\"monitoredOperation\" expression=\"execution(* *(..))\"/>\n");
    sb.append("    </concrete-aspect>\n  </aspects>\n</aspectj>\n");
    return sb.toString();
  }
}
