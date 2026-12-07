package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LogCaptureTest {
  @Test
  void textHasLevelLoggerAndMessage() {
    assertThat(LogCapture.text("WARN", "a.B", "slow", null)).isEqualTo("WARN a.B: slow");
  }

  @Test
  void anExceptionIsAppendedInBrackets() {
    assertThat(LogCapture.text("ERROR", "a.B", "failed", "IOException: disk"))
        .isEqualTo("ERROR a.B: failed [IOException: disk]");
  }

  @Test
  void tabsAndLineBreaksInTheMessageAreReplacedSoTheFileFormatHolds() {
    assertThat(LogCapture.text("INFO", "a.B", "one\ttwo\nthree", null))
        .isEqualTo("INFO a.B: one two three");
  }

  @Test
  void longMessagesAreCut() {
    String text = LogCapture.text("INFO", "a.B", "x".repeat(400), null);

    assertThat(text).isEqualTo("INFO a.B: " + "x".repeat(300) + "...");
  }

  @Test
  void byDefaultInfoAndAboveAreWanted() {
    assertThat(new boolean[] {LogCapture.wanted("TRACE"), LogCapture.wanted("DEBUG"),
        LogCapture.wanted("INFO"), LogCapture.wanted("WARN"), LogCapture.wanted("ERROR"),
        LogCapture.wanted("nonsense")})
        .containsExactly(false, false, true, true, true, false);
  }
}
