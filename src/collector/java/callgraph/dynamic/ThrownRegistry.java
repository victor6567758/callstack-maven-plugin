package callgraph.dynamic;

import java.util.Deque;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedDeque;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Hands exceptions from the weaving advice to the writer. The advice runs on the monitored thread,
 * the writer on Kieker's writer thread; both identify a call by trace id and method id.
 */
public final class ThrownRegistry {
  private static final int MAX_EVENTS = 100_000;
  private static final Map<String, Deque<String>> EVENTS = new ConcurrentHashMap<>();
  private static final AtomicInteger SIZE = new AtomicInteger();

  private ThrownRegistry() {}

  public static void record(long traceId, String methodId, String text) {
    if (SIZE.get() >= MAX_EVENTS) {
      return;
    }
    EVENTS.computeIfAbsent(key(traceId, methodId), k -> new ConcurrentLinkedDeque<>()).add(text);
    SIZE.incrementAndGet();
  }

  /** Returns the oldest exception recorded for this call, or null. */
  public static String take(long traceId, String methodId) {
    String key = key(traceId, methodId);
    Deque<String> queue = EVENTS.get(key);
    if (queue == null) {
      return null;
    }
    String text = queue.pollFirst();
    if (text != null) {
      SIZE.decrementAndGet();
    }
    EVENTS.computeIfPresent(key, (k, v) -> v.isEmpty() ? null : v);
    return text;
  }

  private static String key(long traceId, String methodId) {
    return traceId + "|" + methodId;
  }
}
