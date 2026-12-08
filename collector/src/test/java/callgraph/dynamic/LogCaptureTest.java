package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LogCaptureTest {
  @Test
  void byDefaultInfoAndAboveAreWanted() {
    assertThat(new boolean[] {LogCapture.wanted("TRACE"), LogCapture.wanted("DEBUG"),
        LogCapture.wanted("INFO"), LogCapture.wanted("WARN"), LogCapture.wanted("ERROR"),
        LogCapture.wanted("nonsense")})
        .containsExactly(false, false, true, true, true, false);
  }

  @Test
  void theLogbackProbeMarksTheCallSoTheSlf4jProbeSkipsIt() {
    LogCapture.beginCall();
    assertThat(LogCapture.backendRecorded()).isFalse();

    LogCapture.record("TRACE", "a.B", "main", "below the level, still marks the call", null, true);

    assertThat(LogCapture.backendRecorded()).isTrue();
    LogCapture.beginCall();
    assertThat(LogCapture.backendRecorded()).isFalse();
  }
}
