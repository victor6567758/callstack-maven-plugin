package sample;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Orders {
  private static final Logger LOG = LoggerFactory.getLogger(Orders.class);

  public int total(int[] amounts) {
    LOG.info("processing {} amounts", amounts.length);
    LOG.debug("amounts are {}", amounts.length);
    int sum = 0;
    for (int amount : amounts) {
      if (amount < 0) {
        LOG.warn("negative amount {}", amount);
      }
      sum += amount;
    }
    return sum;
  }

  /** Logs from a thread the test did not start; the test waits for it. */
  public int totalAsync(int[] amounts) throws Exception {
    ExecutorService executor = Executors.newSingleThreadExecutor(task -> new Thread(task, "orders-worker"));
    try {
      return executor.submit(() -> {
        LOG.info("async work on {} amounts", amounts.length);
        return amounts.length;
      }).get();
    } finally {
      executor.shutdown();
    }
  }

  public void save() {
    try {
      throw new IllegalStateException("db down");
    } catch (IllegalStateException e) {
      LOG.error("cannot save", e);
    }
  }
}
