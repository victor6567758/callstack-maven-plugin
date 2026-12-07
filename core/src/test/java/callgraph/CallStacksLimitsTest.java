package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class CallStacksLimitsTest {
  @Test
  void negativeDepthFollowsTheChainToItsEntryPoint() {
    CallIndex index = chain(15);

    List<CallStacks.Stack> unbounded = CallStacks.find(index, "m14", -1, 10);
    List<CallStacks.Stack> cut = CallStacks.find(index, "m14", 10, 10);

    assertThat(unbounded).hasSize(1);
    assertThat(unbounded.get(0).frames()).hasSize(15);
    assertThat(unbounded.get(0).open()).isFalse();
    assertThat(cut.get(0).frames()).hasSize(10);
    assertThat(cut.get(0).open()).isTrue();
  }

  @Test
  void negativeCountReturnsEveryStack() {
    CallIndex index = new CallIndex();
    for (int i = 0; i < 12; i++) {
      index.sites.add(site("entry" + i, "target"));
    }
    index.buildLookups();

    assertThat(CallStacks.find(index, "target", 10, -1)).hasSize(12);
    assertThat(CallStacks.find(index, "target", 10, 5)).hasSize(5);
  }

  @Test
  void whenTheSearchRunsOutOfStepsTheShortestUnfinishedPathIsReturnedAsOpen() {
    CallIndex index = chain(4);

    List<CallStacks.Stack> stacks = CallStacks.find(index, "m3", -1, 3, 1);

    assertThat(stacks).hasSize(1);
    assertThat(stacks.get(0).open()).isTrue();
    assertThat(stacks.get(0).frames()).extracting(CallStacks.Frame::method)
        .containsExactly("m2", "m3");
  }

  @Test
  void negativeStepsMeansTheSearchIsNotCapped() {
    CallIndex index = chain(15);

    List<CallStacks.Stack> stacks = CallStacks.find(index, "m14", -1, -1, -1);

    assertThat(stacks).hasSize(1);
    assertThat(stacks.get(0).frames()).hasSize(15);
  }

  /** m0 calls m1, m1 calls m2, and so on; m0 has no caller. */
  private static CallIndex chain(int length) {
    CallIndex index = new CallIndex();
    List<CallIndex.Site> sites = new ArrayList<>();
    for (int i = 0; i < length - 1; i++) {
      sites.add(site("m" + i, "m" + (i + 1)));
    }
    index.sites.addAll(sites);
    index.buildLookups();
    return index;
  }

  private static CallIndex.Site site(String caller, String callee) {
    return new CallIndex.Site(caller, "static", callee, List.of(1), List.of(), 0);
  }
}
