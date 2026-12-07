package callgraph;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Finds call stacks that lead to a method, from entry points (no callers) down to the target. */
final class CallStacks {
  static final int DEFAULT_MAX_STEPS = 200_000;
  private static final int MAX_UNFINISHED = 10;

  private CallStacks() {}

  /** One method on a stack; {@code lines} are the lines where it calls the next frame. */
  record Frame(String method, List<Integer> lines, String via) {}

  /** Frames run from the outermost caller to the target; {@code open} if more callers exist above. */
  record Stack(List<Frame> frames, boolean open) {}

  static List<Stack> find(CallIndex index, String target, int maxDepth, int maxStacks) {
    return find(index, target, maxDepth, maxStacks, DEFAULT_MAX_STEPS);
  }

  /**
   * Returns up to {@code maxStacks} stacks, shortest first, each at most {@code maxDepth} frames.
   * A negative limit means no bound. The search stops after {@code maxSteps} expansions; the
   * shortest unfinished paths then fill the remaining places and are marked open.
   */
  static List<Stack> find(CallIndex index, String target, int maxDepth, int maxStacks,
      int maxSteps) {
    int depthLimit = maxDepth < 0 ? Integer.MAX_VALUE : maxDepth;
    int stackLimit = maxStacks < 0 ? Integer.MAX_VALUE : maxStacks;
    long stepLimit = maxSteps < 0 ? Long.MAX_VALUE : maxSteps;
    List<Stack> stacks = new ArrayList<>();
    Deque<Partial> queue = new ArrayDeque<>();
    queue.add(new Partial(null, target, null));
    long steps = 0;
    while (!queue.isEmpty() && stacks.size() < stackLimit && steps++ < stepLimit) {
      Partial current = queue.poll();
      List<CallIndex.Site> callers = callersOf(index, current);
      if (callers.isEmpty()) {
        stacks.add(current.toStack(!directCallers(index, current.method).isEmpty()));
      } else if (current.length() >= depthLimit) {
        stacks.add(current.toStack(true));
      } else {
        callers.forEach(site -> queue.add(new Partial(current, site.caller(), site)));
      }
    }
    int unfinished = 0;
    while (!queue.isEmpty() && stacks.size() < stackLimit && unfinished++ < MAX_UNFINISHED) {
      stacks.add(queue.poll().toStack(true));
    }
    return stacks;
  }

  /** Callers that are not already on the path, one site per caller. */
  private static List<CallIndex.Site> callersOf(CallIndex index, Partial current) {
    List<CallIndex.Site> result = new ArrayList<>();
    for (CallIndex.Site site : directCallers(index, current.method)) {
      if (!current.contains(site.caller())) {
        result.add(site);
      }
    }
    return result;
  }

  private static List<CallIndex.Site> directCallers(CallIndex index, String method) {
    Map<String, CallIndex.Site> byCaller = new LinkedHashMap<>();
    for (CallIndex.Site site : index.byCallee.getOrDefault(method, List.of())) {
      byCaller.putIfAbsent(site.caller(), site);
    }
    return new ArrayList<>(byCaller.values());
  }

  /** Path from the target upwards, linked so that sibling paths share their tail. */
  private record Partial(Partial child, String method, CallIndex.Site siteToChild) {
    int length() {
      int length = 0;
      for (Partial p = this; p != null; p = p.child) {
        length++;
      }
      return length;
    }

    boolean contains(String id) {
      for (Partial p = this; p != null; p = p.child) {
        if (p.method.equals(id)) {
          return true;
        }
      }
      return false;
    }

    Stack toStack(boolean open) {
      List<Frame> frames = new ArrayList<>();
      for (Partial p = this; p != null; p = p.child) {
        CallIndex.Site site = p.siteToChild;
        frames.add(new Frame(p.method,
            site == null ? List.of() : site.lines().stream().filter(line -> line > 0).toList(),
            site == null || site.declared().equals(p.child.method) ? null : site.declared()));
      }
      return new Stack(frames, open);
    }
  }
}
