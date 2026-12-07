package sample.app;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class WelcomeTest {
  @Test
  void welcomesInCapitals() {
    assertEquals("HELLO, WORLD", new Welcome().welcome("World"));
  }
}
