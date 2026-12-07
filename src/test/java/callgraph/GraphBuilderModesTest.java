package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Analyzes a small sample application with both static modes. "direct" reads each method's call
 * sites (fast, the default). "cha" builds a class hierarchy call graph from all public methods (the
 * first, slower approach, kept so it can be used again); both must agree on this application.
 */
class GraphBuilderModesTest {
  private static final String GREETER =
      "package com.sample;\n\npublic interface Greeter {\n  String greet();\n}\n";
  private static final String IMPL = String.join("\n",
      "package com.sample;",
      "",
      "public class Impl implements Greeter {",
      "  @Override",
      "  public String greet() {",
      "    return helper();",
      "  }",
      "",
      "  String helper() {",
      "    return \"x\";",
      "  }",
      "}",
      "");
  private static final String CALLER = String.join("\n",
      "package com.sample;",
      "",
      "public class Caller {",
      "  public String run(Greeter greeter) {",
      "    return greeter.greet();",
      "  }",
      "}",
      "");

  @TempDir Path root;

  @BeforeEach
  void compileSampleApplication() throws Exception {
    Path sources = root.resolve("src");
    Path classes = root.resolve("mod/target/classes");
    Files.createDirectories(sources);
    Files.createDirectories(classes);
    Files.writeString(sources.resolve("Greeter.java"), GREETER);
    Files.writeString(sources.resolve("Impl.java"), IMPL);
    Files.writeString(sources.resolve("Caller.java"), CALLER);
    JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
    int status = compiler.run(null, null, null, "-g", "-d", classes.toString(),
        sources.resolve("Greeter.java").toString(), sources.resolve("Impl.java").toString(),
        sources.resolve("Caller.java").toString());
    assertThat(status).isZero();
  }

  @ParameterizedTest(name = "direct={0}")
  @ValueSource(booleans = {true, false})
  void interfaceCallListsTheImplementationItCanReach(boolean direct) throws Exception {
    CallIndex.Site site = site(analyze(direct), "com.sample.Caller#run(Greeter)",
        "com.sample.Greeter#greet()");

    assertThat(site.kind()).isEqualTo("interface");
    assertThat(site.lines()).containsExactly(5);
    assertThat(site.impls()).contains("com.sample.Impl#greet()");
  }

  @ParameterizedTest(name = "direct={0}")
  @ValueSource(booleans = {true, false})
  void callWithinAClassIsRecordedWithItsLine(boolean direct) throws Exception {
    CallIndex.Site site = site(analyze(direct), "com.sample.Impl#greet()",
        "com.sample.Impl#helper()");

    assertThat(site.kind()).isEqualTo("virtual");
    assertThat(site.lines()).containsExactly(6);
    assertThat(site.impls()).containsExactly("com.sample.Impl#helper()");
  }

  @ParameterizedTest(name = "direct={0}")
  @ValueSource(booleans = {true, false})
  void methodsCarryModuleSourceFileAndFirstLine(boolean direct) throws Exception {
    assertThat(analyze(direct).info.get("com.sample.Caller#run(Greeter)"))
        .isEqualTo(new CallIndex.Info("mod", "Caller.java", 5));
  }

  @ParameterizedTest(name = "direct={0}")
  @ValueSource(booleans = {true, false})
  void callsIntoClassesOutsideTheProjectAreLeftOut(boolean direct) throws Exception {
    List<String> declared = analyze(direct).sites.stream().map(CallIndex.Site::declared).toList();

    assertThat(declared).isNotEmpty().allMatch(id -> id.startsWith("com.sample."));
  }

  @ParameterizedTest(name = "direct={0}")
  @ValueSource(booleans = {true, false})
  void bothModesFindTheSameCalls(boolean direct) throws Exception {
    List<String> calls = analyze(direct).sites.stream()
        .map(s -> s.caller() + " -> " + s.declared() + " [" + s.kind() + "] " + s.lines())
        .sorted()
        .toList();

    assertThat(calls).containsExactly(
        "com.sample.Caller#run(Greeter) -> com.sample.Greeter#greet() [interface] [5]",
        "com.sample.Impl#greet() -> com.sample.Impl#helper() [virtual] [6]");
  }

  private CallIndex analyze(boolean direct) throws Exception {
    ProjectScanner.Scan scan = ProjectScanner.scan(root);
    Filter filter = new Filter("com.sample", "x^", true, "");
    return new GraphBuilder(scan, filter, 100, direct).build();
  }

  private static CallIndex.Site site(CallIndex index, String caller, String declared) {
    return index.sites.stream()
        .filter(s -> s.caller().equals(caller) && s.declared().equals(declared))
        .findFirst()
        .orElseThrow(() -> new AssertionError("no call " + caller + " -> " + declared
            + " in " + index.sites));
  }
}
