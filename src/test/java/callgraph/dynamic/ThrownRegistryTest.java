package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ThrownRegistryTest {
  @Test
  void takeReturnsExceptionsOfTheSameCallInTheOrderTheyWereRecorded() {
    ThrownRegistry.record(101, "a.B#run", "IllegalStateException: first");
    ThrownRegistry.record(101, "a.B#run", "IllegalStateException: second");

    assertThat(ThrownRegistry.take(101, "a.B#run")).isEqualTo("IllegalStateException: first");
    assertThat(ThrownRegistry.take(101, "a.B#run")).isEqualTo("IllegalStateException: second");
    assertThat(ThrownRegistry.take(101, "a.B#run")).isNull();
  }

  @Test
  void exceptionsAreKeptApartByTraceAndMethod() {
    ThrownRegistry.record(201, "a.B#run", "AssertionError: x");

    assertThat(ThrownRegistry.take(202, "a.B#run")).isNull();
    assertThat(ThrownRegistry.take(201, "a.B#other")).isNull();
    assertThat(ThrownRegistry.take(201, "a.B#run")).isEqualTo("AssertionError: x");
  }
}
