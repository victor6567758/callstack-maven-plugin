package sample;

public class Service {
  private final Calculator calculator = new Calculator();

  public int total(int[] values) {
    int sum = 0;
    for (int value : values) {
      sum = calculator.add(sum, value);
    }
    return sum;
  }

  public int share(int total, int people) {
    return calculator.divide(total, people);
  }
}
