package sample;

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

  public void save() {
    try {
      throw new IllegalStateException("db down");
    } catch (IllegalStateException e) {
      LOG.error("cannot save", e);
    }
  }
}
