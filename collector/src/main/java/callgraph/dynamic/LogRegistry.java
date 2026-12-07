package callgraph.dynamic;

import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hands log events from the probes to the writer. A probe runs on the monitored thread inside a
 * monitored method; the writer sees that method's record later, on Kieker's writer thread. An event
 * is filed under the methods on the stack at that moment (the innermost first) and taken by the
 * first finished call of one of those methods whose time span contains the event.
 */
public final class LogRegistry {
  private static final int MAX_EVENTS = 50_000;
  private static final Map<String, Deque<Event>> EVENTS = new ConcurrentHashMap<>();
  private static final AtomicInteger SIZE = new AtomicInteger();

  private LogRegistry() {}

  public static void record(long traceId, List<String> methodIds, long time, String text) {
    if (SIZE.get() >= MAX_EVENTS) {
      return;
    }
    Event event = new Event(time, text);
    for (String methodId : methodIds) {
      EVENTS.computeIfAbsent(key(traceId, methodId), k -> new ConcurrentLinkedDeque<>()).add(event);
    }
    SIZE.incrementAndGet();
  }

  /** The events logged during the call [from, to] of this method, oldest first. */
  public static List<String> take(long traceId, String methodId, long from, long to) {
    String key = key(traceId, methodId);
    Deque<Event> queue = EVENTS.get(key);
    if (queue == null) {
      return List.of();
    }
    List<String> texts = new ArrayList<>();
    for (Iterator<Event> events = queue.iterator(); events.hasNext(); ) {
      Event event = events.next();
      if (event.taken.get()) {
        events.remove();
      } else if (event.time < from) {
        // logged before this call started and not taken by an earlier one: nobody will take it
        events.remove();
      } else if (event.time <= to && event.taken.compareAndSet(false, true)) {
        texts.add(event.text);
        events.remove();
        SIZE.decrementAndGet();
      }
    }
    EVENTS.computeIfPresent(key, (k, v) -> v.isEmpty() ? null : v);
    return texts;
  }

  private static String key(long traceId, String methodId) {
    return traceId + "|" + methodId;
  }

  private static final class Event {
    final long time;
    final String text;
    final AtomicBoolean taken = new AtomicBoolean();

    Event(long time, String text) {
      this.time = time;
      this.text = text;
    }
  }
}
