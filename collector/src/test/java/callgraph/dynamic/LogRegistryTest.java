package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class LogRegistryTest {
  @Test
  void aCallTakesTheEventsLoggedDuringItsTimeSpan() {
    LogRegistry.record(1, List.of("a.A#run"), 150, "INFO a.A: inside");

    assertThat(LogRegistry.take(1, "a.A#run", 100, 200)).containsExactly("INFO a.A: inside");
  }

  @Test
  void anEventIsTakenOnlyOnceEvenWhenItIsFiledUnderSeveralMethods() {
    LogRegistry.record(2, List.of("a.Inner#go", "a.Outer#run"), 150, "WARN a.Inner: x");

    assertThat(LogRegistry.take(2, "a.Inner#go", 100, 200)).containsExactly("WARN a.Inner: x");
    assertThat(LogRegistry.take(2, "a.Outer#run", 50, 300)).isEmpty();
  }

  @Test
  void eventsOfALaterCallOfTheSameMethodAreLeftForThatCall() {
    LogRegistry.record(3, List.of("a.A#run"), 150, "INFO a.A: first");
    LogRegistry.record(3, List.of("a.A#run"), 450, "INFO a.A: second");

    assertThat(LogRegistry.take(3, "a.A#run", 100, 200)).containsExactly("INFO a.A: first");
    assertThat(LogRegistry.take(3, "a.A#run", 400, 500)).containsExactly("INFO a.A: second");
  }

  @Test
  void otherTracesAndOtherMethodsDoNotSeeTheEvent() {
    LogRegistry.record(4, List.of("a.A#run"), 150, "INFO a.A: x");

    assertThat(LogRegistry.take(5, "a.A#run", 100, 200)).isEmpty();
    assertThat(LogRegistry.take(4, "a.B#run", 100, 200)).isEmpty();
    assertThat(LogRegistry.take(4, "a.A#run", 100, 200)).containsExactly("INFO a.A: x");
  }

  @Test
  void eventsAreReturnedOldestFirst() {
    LogRegistry.record(6, List.of("a.A#run"), 110, "INFO a.A: one");
    LogRegistry.record(6, List.of("a.A#run"), 120, "INFO a.A: two");

    assertThat(LogRegistry.take(6, "a.A#run", 100, 200)).containsExactly("INFO a.A: one", "INFO a.A: two");
  }
}
