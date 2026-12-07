package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ThreadApisTest {
  @Test
  void callsThatHandWorkToAnotherThreadAreRecognized() {
    assertThat(ThreadApis.startsThread("java.lang.Thread", "start")).isTrue();
    assertThat(ThreadApis.startsThread("java.util.concurrent.ExecutorService", "submit")).isTrue();
    assertThat(ThreadApis.startsThread("java.util.concurrent.ScheduledExecutorService",
        "scheduleAtFixedRate")).isTrue();
    assertThat(ThreadApis.startsThread("java.util.concurrent.CompletableFuture", "supplyAsync"))
        .isTrue();
  }

  @Test
  void otherCallsOnTheSameClassesAndOtherClassesAreNot() {
    assertThat(ThreadApis.startsThread("java.lang.Thread", "sleep")).isFalse();
    assertThat(ThreadApis.startsThread("java.util.concurrent.ExecutorService", "shutdown")).isFalse();
    assertThat(ThreadApis.startsThread("java.util.concurrent.ConcurrentHashMap", "put")).isFalse();
    assertThat(ThreadApis.startsThread("com.dremio.Foo", "submit")).isFalse();
  }
}
