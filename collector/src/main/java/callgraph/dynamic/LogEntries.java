package callgraph.dynamic;

/**
 * The file format of the recorded log events: one line per event, tab separated, with tabs, line
 * breaks and backslashes in the fields escaped. Lines that start with {@code #} are notes.
 *
 * <pre>
 *   kiekerTime  wallMillis  thread  level  logger  method  message  throwable
 * </pre>
 *
 * {@code kiekerTime} is on the clock of the call records, so an event can be placed in the time a
 * call or a test class ran; {@code wallMillis} is the clock time for people; {@code method} is the
 * innermost application method on the stack, as Class#method; {@code throwable} is the stack trace
 * text, empty if there is none.
 */
public final class LogEntries {
  private static final String SEPARATOR = "\t";

  private LogEntries() {}

  public static String format(long time, long wallMillis, String thread, String level,
      String logger, String method, String message, String throwable) {
    return time + SEPARATOR + wallMillis + SEPARATOR + escape(thread) + SEPARATOR + escape(level)
        + SEPARATOR + escape(logger) + SEPARATOR + escape(method) + SEPARATOR + escape(message)
        + SEPARATOR + escape(throwable);
  }

  /** The event of a line, or null for a note or a line that is not an event. */
  public static Entry parse(String line) {
    if (line.startsWith("#")) {
      return null;
    }
    String[] parts = line.split(SEPARATOR, -1);
    if (parts.length != 8) {
      return null;
    }
    try {
      return new Entry(Long.parseLong(parts[0]), Long.parseLong(parts[1]), unescape(parts[2]),
          unescape(parts[3]), unescape(parts[4]), unescape(parts[5]), unescape(parts[6]),
          unescape(parts[7]));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static String escape(String value) {
    if (value == null) {
      return "";
    }
    StringBuilder escaped = new StringBuilder(value.length() + 16);
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      switch (c) {
        case '\\':
          escaped.append("\\\\");
          break;
        case '\t':
          escaped.append("\\t");
          break;
        case '\n':
          escaped.append("\\n");
          break;
        case '\r':
          escaped.append("\\r");
          break;
        default:
          escaped.append(c);
      }
    }
    return escaped.toString();
  }

  static String unescape(String value) {
    if (value.indexOf('\\') < 0) {
      return value;
    }
    StringBuilder text = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (c != '\\' || i == value.length() - 1) {
        text.append(c);
        continue;
      }
      char next = value.charAt(++i);
      switch (next) {
        case 't':
          text.append('\t');
          break;
        case 'n':
          text.append('\n');
          break;
        case 'r':
          text.append('\r');
          break;
        default:
          text.append(next);
      }
    }
    return text.toString();
  }

  /** A recorded log event. */
  public static final class Entry {
    public final long time;
    public final long wallMillis;
    public final String thread;
    public final String level;
    public final String logger;
    public final String method;
    public final String message;
    public final String throwable;

    Entry(long time, long wallMillis, String thread, String level, String logger, String method,
        String message, String throwable) {
      this.time = time;
      this.wallMillis = wallMillis;
      this.thread = thread;
      this.level = level;
      this.logger = logger;
      this.method = method;
      this.message = message;
      this.throwable = throwable;
    }
  }
}
