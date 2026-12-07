package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class AgentSettingsTest {
  private static final Path WEAVER = Path.of("/m2/aspectjweaver.jar");
  private static final Path AOP = Path.of("/t/callgraph/dynamic/kieker.aop.xml");
  private static final Path RAW = Path.of("/t/callgraph/dynamic/raw");

  @Test
  void theWeaverIsTheAgentAndKiekerWritesIntoOurWriter() {
    AgentSettings settings = new AgentSettings(WEAVER, AOP, RAW, 5, false, "INFO");

    assertThat(settings.arguments()).isEqualTo(List.of(
        "-javaagent:/m2/aspectjweaver.jar",
        "-Dorg.aspectj.weaver.loadtime.configuration=file:/t/callgraph/dynamic/kieker.aop.xml",
        "-Dkieker.monitoring.writer=callgraph.dynamic.AggregatingWriter",
        "-Dkieker.callgraph.out=/t/callgraph/dynamic/raw",
        "-Dkieker.callgraph.logLevel=INFO",
        "-Dkieker.monitoring.core.controller.WriterController.RecordQueueFQN="
            + "java.util.concurrent.ArrayBlockingQueue",
        "-Dkieker.monitoring.core.controller.WriterController.RecordQueueSize=5"));
  }

  @Test
  void theLogLevelGoesToTheRecorder() {
    assertThat(new AgentSettings(WEAVER, AOP, RAW, 5, false, "DEBUG").arguments())
        .contains("-Dkieker.callgraph.logLevel=DEBUG");
  }

  @Test
  void javaLangIsOpenedToTheWeaverFirstWhenAsked() {
    AgentSettings settings = new AgentSettings(WEAVER, AOP, RAW, 5, true, "INFO");

    assertThat(settings.arguments().get(0))
        .isEqualTo("--add-opens=java.base/java.lang=ALL-UNNAMED");
    assertThat(settings.arguments().get(1)).isEqualTo("-javaagent:/m2/aspectjweaver.jar");
  }

  @Test
  void noOpenOptionForJvmsThatDoNotKnowIt() {
    assertThat(new AgentSettings(WEAVER, AOP, RAW, 5, false, "INFO").argLine())
        .doesNotContain("--add-opens");
  }

  @Test
  void argLineJoinsTheArgumentsWithSpaces() {
    AgentSettings settings = new AgentSettings(WEAVER, AOP, RAW, 5, true, "INFO");

    assertThat(settings.argLine()).isEqualTo(String.join(" ", settings.arguments()));
  }
}
