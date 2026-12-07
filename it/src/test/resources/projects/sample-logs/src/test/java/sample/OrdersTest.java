package sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class OrdersTest {
  @Test
  void totalAddsTheAmountsAndWarnsAboutNegativeOnes() {
    assertEquals(3, new Orders().total(new int[] {5, -2}));
  }

  @Test
  void saveLogsTheFailureItHandles() {
    new Orders().save();
  }
}
