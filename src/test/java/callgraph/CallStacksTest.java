package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import callgraph.CallStacks.Frame;
import callgraph.CallStacks.Stack;
import java.util.List;
import org.junit.jupiter.api.Test;

class CallStacksTest {
  @Test
  void stackRunsFromEntryPointToTargetWithCallLines() {
    CallIndex index = index(site("A#entry", "B#middle", 10), site("B#middle", "C#target", 20));

    List<Stack> stacks = CallStacks.find(index, "C#target", 10, 10);

    assertThat(stacks).containsExactly(new Stack(List.of(
        new Frame("A#entry", List.of(10), null),
        new Frame("B#middle", List.of(20), null),
        new Frame("C#target", List.of(), null)), false));
  }

  @Test
  void everyCallerGetsItsOwnStackShortestFirst() {
    CallIndex index = index(
        site("A#one", "C#target", 1),
        site("A#two", "B#middle", 2),
        site("B#middle", "C#target", 3));

    List<Stack> stacks = CallStacks.find(index, "C#target", 10, 10);

    assertThat(stacks).extracting(stack -> stack.frames().size()).containsExactly(2, 3);
  }

  @Test
  void depthLimitMarksStackAsOpen() {
    CallIndex index = index(site("A#entry", "B#middle", 10), site("B#middle", "C#target", 20));

    List<Stack> stacks = CallStacks.find(index, "C#target", 2, 10);

    assertThat(stacks).containsExactly(new Stack(List.of(
        new Frame("B#middle", List.of(20), null),
        new Frame("C#target", List.of(), null)), true));
  }

  @Test
  void recursionDoesNotLoopForever() {
    CallIndex index = index(site("B#loop", "C#target", 5), site("C#target", "B#loop", 6));

    List<Stack> stacks = CallStacks.find(index, "C#target", 10, 10);

    assertThat(stacks).containsExactly(new Stack(List.of(
        new Frame("B#loop", List.of(5), null),
        new Frame("C#target", List.of(), null)), true));
  }

  @Test
  void callThroughInterfaceRecordsDeclaredTarget() {
    CallIndex.Site site = new CallIndex.Site("A#entry", "interface", "I#run", List.of(7),
        List.of("Impl#run"), 1);

    List<Stack> stacks = CallStacks.find(index(site), "Impl#run", 10, 10);

    assertThat(stacks).containsExactly(new Stack(List.of(
        new Frame("A#entry", List.of(7), "I#run"),
        new Frame("Impl#run", List.of(), null)), false));
  }

  private static CallIndex.Site site(String caller, String callee, int line) {
    return new CallIndex.Site(caller, "static", callee, List.of(line), List.of(), 0);
  }

  private static CallIndex index(CallIndex.Site... sites) {
    CallIndex index = new CallIndex();
    index.sites.addAll(List.of(sites));
    index.buildLookups();
    return index;
  }
}
