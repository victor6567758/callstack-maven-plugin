package callgraph.dynamic;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import kieker.monitoring.core.controller.MonitoringController;

/**
 * Appends the log events of the measured JVM to a file of the output directory, one line each (see
 * {@link LogEntries}). Nothing is aggregated; the file is written in the order of the events.
 */
final class LogFile {
  private static final int MAX_EVENTS = 1_000_000;
  private static final int FLUSH_EVERY = 200;
  private static final Object LOCK = new Object();

  private static BufferedWriter writer;
  private static long count;
  private static boolean failed;

  private LogFile() {}

  /** Appends an event stamped now; does nothing when no output directory is configured. */
  static void append(String thread, String level, String logger, String method, String message,
      String throwable) {
    String directory = System.getProperty(AggregatingWriter.OUT_PROPERTY);
    if (directory == null) {
      return;
    }
    synchronized (LOCK) {
      if (failed || count > MAX_EVENTS) {
        return;
      }
      try {
        if (writer == null) {
          open(Path.of(directory));
        }
        if (count == MAX_EVENTS) {
          writer.write("#\ttruncated after " + MAX_EVENTS + " events");
          writer.newLine();
          count++;
          return;
        }
        long time = MonitoringController.getInstance().getTimeSource().getTime();
        writer.write(LogEntries.format(time, System.currentTimeMillis(), thread, level, logger,
            method, message, throwable));
        writer.newLine();
        if (++count % FLUSH_EVERY == 0) {
          writer.flush();
        }
      } catch (IOException | RuntimeException e) {
        failed = true;
      }
    }
  }

  static void flush() {
    synchronized (LOCK) {
      try {
        if (writer != null) {
          writer.flush();
        }
      } catch (IOException e) {
        failed = true;
      }
    }
  }

  private static void open(Path directory) throws IOException {
    Files.createDirectories(directory);
    Path file = directory.resolve(
        "logs-" + ProcessHandle.current().pid() + "-" + System.currentTimeMillis() + ".tsv");
    writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
    Runtime.getRuntime().addShutdownHook(new Thread(LogFile::flush, "callgraph-log-flush"));
  }
}
