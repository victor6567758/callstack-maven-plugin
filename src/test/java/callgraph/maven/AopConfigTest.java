package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;

class AopConfigTest {
  @Test
  void rendersIncludesExcludesAndTheProbeAspects() {
    String xml = AopConfig.render(List.of("a..*"), List.of("a.b..*"));

    assertThat(xml).isEqualTo(String.join("\n",
        "<aspectj>",
        "  <weaver>",
        "    <include within=\"callgraph.dynamic.ThrownProbe\"/>",
        "    <include within=\"a..*\"/>",
        "    <exclude within=\"a.b..*\"/>",
        "  </weaver>",
        "  <aspects>",
        "    <aspect name=\"callgraph.dynamic.ThrownProbe\"/>",
        "    <concrete-aspect name=\"callgraph.MethodExecutionProbe\"",
        " ".repeat(21) + "extends=\"kieker.monitoring.probe.aspectj.operationExecution"
            + ".AbstractOperationExecutionAspect\">",
        "      <pointcut name=\"monitoredOperation\" expression=\"execution(* *(..))\"/>",
        "    </concrete-aspect>",
        "  </aspects>",
        "</aspectj>",
        ""));
  }

  @Test
  void defaultConfigurationIsWellFormedXml() throws Exception {
    String xml = AopConfig.render(AopConfig.DEFAULT_INCLUDES, AopConfig.DEFAULT_EXCLUDES);

    assertThat(DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)))
        .getDocumentElement().getTagName()).isEqualTo("aspectj");
  }
}
