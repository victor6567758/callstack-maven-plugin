package callgraph;

import java.util.Set;

/** JDK calls that hand work to another thread; they are kept in the graph as leaf entries. */
final class ThreadApis {
  private static final Set<String> CLASSES = Set.of(
      "java.lang.Thread",
      "java.util.concurrent.Executor",
      "java.util.concurrent.ExecutorService",
      "java.util.concurrent.ScheduledExecutorService",
      "java.util.concurrent.ThreadPoolExecutor",
      "java.util.concurrent.ScheduledThreadPoolExecutor",
      "java.util.concurrent.ForkJoinPool",
      "java.util.concurrent.CompletableFuture",
      "java.util.Timer");
  private static final Set<String> METHODS = Set.of(
      "start", "execute", "submit", "schedule", "scheduleAtFixedRate", "scheduleWithFixedDelay",
      "invokeAll", "invokeAny", "supplyAsync", "runAsync", "thenRunAsync", "thenApplyAsync",
      "thenAcceptAsync", "thenComposeAsync", "whenCompleteAsync", "handleAsync");

  private ThreadApis() {}

  static boolean startsThread(String className, String methodName) {
    return CLASSES.contains(className) && METHODS.contains(methodName);
  }
}
