package callgraph;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ArgsTest {
  @Test
  void separatesOptionsFromPositionalArguments() {
    Args args = Args.parse(new String[] {"Foo#bar", "--depth", "4", "Baz", "--flag"});

    assertThat(args.positional(0)).isEqualTo("Foo#bar");
    assertThat(args.positional(1)).isEqualTo("Baz");
    assertThat(args.getInt("depth", 1)).isEqualTo(4);
    assertThat(args.get("flag", "false")).isEqualTo("true");
  }

  @Test
  void usesDefaultsForMissingOptions() {
    Args args = Args.parse(new String[] {});

    assertThat(args.getInt("depth", 3)).isEqualTo(3);
    assertThat(args.get("mode", "direct")).isEqualTo("direct");
  }

  @Test
  void requiredOptionAndPositionalFailWhenMissing() {
    Args args = Args.parse(new String[] {});

    assertThatThrownBy(() -> args.require("root"))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("missing --root");
    assertThatThrownBy(() -> args.positional(0))
        .isInstanceOf(IllegalArgumentException.class).hasMessage("missing argument #1");
  }
}
