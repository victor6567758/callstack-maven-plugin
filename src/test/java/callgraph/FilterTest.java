package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class FilterTest {
  private final Filter filter =
      new Filter("com.dremio", "\\.legacy\\.", true, "org.apache.calcite,org.apache.arrow");

  @Test
  void acceptsOnlyIncludedPackagesAndDropsExcludedOnes() {
    assertThat(filter.acceptsClass("com.dremio.exec.Foo")).isTrue();
    assertThat(filter.acceptsClass("com.dremio.legacy.Foo")).isFalse();
    assertThat(filter.acceptsClass("org.other.Foo")).isFalse();
  }

  @Test
  void hidesStaticInitializersOnlyWhenAsked() {
    Filter showing = new Filter("com.dremio", "x^", false, "");

    assertThat(filter.acceptsMethod("com.dremio.Foo", "<clinit>")).isFalse();
    assertThat(filter.acceptsMethod("com.dremio.Foo", "run")).isTrue();
    assertThat(showing.acceptsMethod("com.dremio.Foo", "<clinit>")).isTrue();
  }

  @Test
  void externalLibrariesAreAcceptedExceptNoisyArrowMemoryAndVectors() {
    assertThat(filter.acceptsExternal("org.apache.calcite.tools.RelBuilder")).isTrue();
    assertThat(filter.acceptsExternal("org.apache.arrow.memory.BufferAllocator")).isFalse();
    assertThat(filter.acceptsExternal("org.apache.arrow.vector.IntVector")).isFalse();
    assertThat(filter.acceptsExternal("java.util.List")).isFalse();
  }
}
