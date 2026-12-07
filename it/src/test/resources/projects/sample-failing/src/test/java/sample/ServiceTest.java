package sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ServiceTest {
  private final Service service = new Service();

  @Test
  void totalAddsAllValues() {
    assertEquals(6, service.total(new int[] {1, 2, 3}));
  }

  @Test
  void shareByZeroIsNotHandled() {
    assertEquals(1, service.share(10, 0));
  }
}
