package callgraph.it;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Documents the requirement that Maven runs the plugin on Java 21. */
class MavenOnOlderJavaIT extends AbstractPluginIT {
  @Test
  void mavenOnJava17CannotLoadThePluginAndSaysWhy() throws Exception {
    Path project = prepare("sample-unit", "maven-on-java17");

    MavenResult result = mvnOn(PluginContainer.JAVA_17, project, "callgraph:static");

    assertThat(result.exitCode()).as(result.output()).isNotZero();
    assertThat(result.output()).contains("class file version 65");
  }
}
