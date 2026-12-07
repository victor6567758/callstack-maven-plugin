package sample;

import java.util.concurrent.ExecutorService;

public class Starter {
  public void start(ExecutorService executor) {
    executor.submit(new Worker());
  }
}
