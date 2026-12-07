package callgraph;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Minimal "--key value" parser; tokens that are not options are positional. */
final class Args {
  private final Map<String, String> options = new HashMap<>();
  private final List<String> positional = new ArrayList<>();

  static Args parse(String[] argv) {
    Args args = new Args();
    for (int i = 0; i < argv.length; i++) {
      String token = argv[i];
      if (token.startsWith("--")) {
        String key = token.substring(2);
        if (i + 1 < argv.length && !argv[i + 1].startsWith("--")) {
          args.options.put(key, argv[++i]);
        } else {
          args.options.put(key, "true");
        }
      } else {
        args.positional.add(token);
      }
    }
    return args;
  }

  String get(String key, String defaultValue) {
    return options.getOrDefault(key, defaultValue);
  }

  String require(String key) {
    String value = options.get(key);
    if (value == null) {
      throw new IllegalArgumentException("missing --" + key);
    }
    return value;
  }

  int getInt(String key, int defaultValue) {
    String value = options.get(key);
    return value == null ? defaultValue : Integer.parseInt(value);
  }

  String positional(int index) {
    if (index >= positional.size()) {
      throw new IllegalArgumentException("missing argument #" + (index + 1));
    }
    return positional.get(index);
  }
}
