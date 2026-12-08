package callgraph.dynamic;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.dynamic.LogEntries.Entry;
import org.junit.jupiter.api.Test;

class LogEntriesTest {
  @Test
  void anEventSurvivesFormatAndParse() {
    String line = LogEntries.format(123L, 456L, "main", "WARN", "a.B", "a.B#run", "slow", "");

    Entry entry = LogEntries.parse(line);

    assertThat(entry.time).isEqualTo(123L);
    assertThat(entry.wallMillis).isEqualTo(456L);
    assertThat(new String[] {entry.thread, entry.level, entry.logger, entry.method, entry.message,
        entry.throwable}).containsExactly("main", "WARN", "a.B", "a.B#run", "slow", "");
  }

  @Test
  void tabsLineBreaksAndBackslashesInTextDoNotBreakTheLine() {
    String stack = "java.io.IOException: disk\n\tat a.B.run(B.java:3)\r\nC:\\temp";

    String line = LogEntries.format(1, 2, "t", "ERROR", "l", "m", "a\tb\nc", stack);
    Entry entry = LogEntries.parse(line);

    assertThat(line).doesNotContain("\n").doesNotContain("\r");
    assertThat(line.split("\t", -1)).hasSize(8);
    assertThat(entry.message).isEqualTo("a\tb\nc");
    assertThat(entry.throwable).isEqualTo(stack);
  }

  @Test
  void notesAndBrokenLinesAreNotEvents() {
    assertThat(LogEntries.parse("#\ttruncated after 5 events")).isNull();
    assertThat(LogEntries.parse("not an event")).isNull();
    assertThat(LogEntries.parse("x\ty\tt\tl\tg\tm\ttext\t")).isNull();
  }
}
