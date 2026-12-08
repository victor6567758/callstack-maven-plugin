package callgraph;

import callgraph.dynamic.LogEntries;
import callgraph.dynamic.LogEntries.Entry;
import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Writes one log file per class from the recorded log events and the time span in which the class
 * ran (its first entry call to its last). An event goes into the file of every class whose span
 * contains it, whatever thread logged it; the events outside every span go to one more file.
 */
final class LogReports {
  private static final int FLUSH_CHARS = 4_000_000;
  private static final DateTimeFormatter TIME =
      DateTimeFormatter.ofPattern("HH:mm:ss.SSS").withZone(ZoneId.systemDefault());

  private LogReports() {}

  /** Lines (events) written per class, the events outside every class, and whether the recording was cut. */
  record Result(Map<String, Long> eventsByClass, long unattached, boolean truncated) {}

  /** Writes the files: class name to its log file; events that fit no class go to the other file. */
  static Result write(Path raw, Map<String, Path> files, Path unattachedFile) throws IOException {
    Map<String, long[]> windows = readWindows(raw);
    List<Target> targets = new ArrayList<>();
    files.forEach((name, file) -> {
      long[] window = windows.get(name);
      if (window != null) {
        targets.add(new Target(name, window[0], window[1], file));
      }
    });
    Target unattached = new Target("", 0, 0, unattachedFile);
    boolean truncated = false;
    long pending = 0;
    for (Path file : logFiles(raw)) {
      try (BufferedReader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
        String line;
        while ((line = reader.readLine()) != null) {
          truncated |= line.startsWith("#\ttruncated");
          Entry entry = LogEntries.parse(line);
          if (entry == null) {
            continue;
          }
          String text = render(entry);
          boolean attached = false;
          for (Target target : targets) {
            if (target.first <= entry.time && entry.time <= target.last) {
              target.add(text);
              attached = true;
            }
          }
          if (!attached) {
            unattached.add(text);
          }
          pending += text.length();
          if (pending >= FLUSH_CHARS) {
            flushAll(targets, unattached);
            pending = 0;
          }
        }
      }
    }
    flushAll(targets, unattached);
    Map<String, Long> byClass = new LinkedHashMap<>();
    targets.stream().filter(target -> target.events > 0)
        .forEach(target -> byClass.put(target.name, target.events));
    return new Result(byClass, unattached.events, truncated);
  }

  private static void flushAll(List<Target> targets, Target unattached) throws IOException {
    for (Target target : targets) {
      target.flush();
    }
    unattached.flush();
  }

  /** Per class: the start of the first entry call and the end of the last, over all JVMs. */
  static Map<String, long[]> readWindows(Path raw) throws IOException {
    Map<String, long[]> windows = new LinkedHashMap<>();
    for (Path file : filesStartingWith(raw, "windows-")) {
      for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
        String[] parts = line.split("\t");
        if (parts.length == 3) {
          windows.merge(parts[0], new long[] {Long.parseLong(parts[1]), Long.parseLong(parts[2])},
              (known, added) -> new long[] {Math.min(known[0], added[0]), Math.max(known[1], added[1])});
        }
      }
    }
    return windows;
  }

  static List<Path> logFiles(Path raw) throws IOException {
    return filesStartingWith(raw, "logs-");
  }

  private static List<Path> filesStartingWith(Path raw, String prefix) throws IOException {
    if (!Files.isDirectory(raw)) {
      return List.of();
    }
    try (Stream<Path> files = Files.list(raw)) {
      return files.filter(path -> path.getFileName().toString().startsWith(prefix)).sorted().toList();
    }
  }

  /** One line per event: time, level, thread, logger, the method that logged, the message and the stack trace. */
  static String render(Entry entry) {
    StringBuilder text = new StringBuilder();
    text.append(TIME.format(Instant.ofEpochMilli(entry.wallMillis))).append(' ')
        .append(String.format("%-5s", entry.level)).append(" [").append(entry.thread).append("] ")
        .append(entry.logger);
    if (!entry.method.isEmpty()) {
      text.append(" (").append(entry.method).append(')');
    }
    text.append(" - ").append(entry.message).append('\n');
    if (!entry.throwable.isEmpty()) {
      text.append(entry.throwable).append('\n');
    }
    return text.toString();
  }

  /** A file being written: the span of a class (or all time for the events of no class). */
  private static final class Target {
    final String name;
    final long first;
    final long last;
    final Path file;
    final StringBuilder pending = new StringBuilder();
    long events;
    boolean started;

    Target(String name, long first, long last, Path file) {
      this.name = name;
      this.first = first;
      this.last = last;
      this.file = file;
    }

    void add(String text) {
      pending.append(text);
      events++;
    }

    void flush() throws IOException {
      if (pending.length() == 0) {
        return;
      }
      Files.createDirectories(file.getParent());
      Files.writeString(file, pending, StandardCharsets.UTF_8, StandardOpenOption.CREATE,
          started ? StandardOpenOption.APPEND : StandardOpenOption.TRUNCATE_EXISTING);
      started = true;
      pending.setLength(0);
    }
  }
}
