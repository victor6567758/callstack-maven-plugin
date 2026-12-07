package sample;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ServiceTest {
  private final Service service = new Service();

  @Test
  void totalAddsAllValues() {
    assertEquals(6, service.total(new int[] {1, 2, 3}));
  }

  @Test
  void shareByZeroFails() {
    assertThrows(ArithmeticException.class, () -> service.share(10, 0));
  }
}
