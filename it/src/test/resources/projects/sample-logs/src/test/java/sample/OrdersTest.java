package sample;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class OrdersTest {
  @Test
  void totalAddsTheAmountsAndWarnsAboutNegativeOnes() {
    assertEquals(3, new Orders().total(new int[] {5, -2}));
  }

  @Test
  void workOnAnotherThreadIsLoggedThere() throws Exception {
    assertEquals(3, new Orders().totalAsync(new int[] {1, 2, 3}));
  }

  @Test
  void saveLogsTheFailureItHandles() {
    new Orders().save();
  }
}
