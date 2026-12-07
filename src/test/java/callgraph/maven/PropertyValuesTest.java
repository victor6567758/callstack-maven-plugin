package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PropertyValuesTest {
  @Test
  void prependPutsTheAdditionInFrontOfAnExistingArgLine() {
    assertThat(PropertyValues.prepend("-Xmx1g -ea", "-javaagent:x.jar"))
        .isEqualTo("-javaagent:x.jar -Xmx1g -ea");
  }

  @Test
  void prependToNothingOrBlankGivesTheAddition() {
    assertThat(PropertyValues.prepend(null, "-javaagent:x.jar")).isEqualTo("-javaagent:x.jar");
    assertThat(PropertyValues.prepend("  ", "-javaagent:x.jar")).isEqualTo("-javaagent:x.jar");
  }

  @Test
  void appendElementAddsOnceToACommaSeparatedList() {
    assertThat(PropertyValues.appendElement(null, "a.jar")).isEqualTo("a.jar");
    assertThat(PropertyValues.appendElement("b.jar", "a.jar")).isEqualTo("b.jar,a.jar");
    assertThat(PropertyValues.appendElement("b.jar,a.jar", "a.jar")).isEqualTo("b.jar,a.jar");
  }
}
