package sample.app;

import sample.lib.Greeter;

public class Welcome {
  private final Greeter greeter = new Greeter();

  public String welcome(String name) {
    return greeter.greet(name).toUpperCase();
  }
}
