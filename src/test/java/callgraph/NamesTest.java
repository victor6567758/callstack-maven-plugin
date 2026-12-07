package callgraph;

import static org.assertj.core.api.Assertions.assertThat;

import com.ibm.wala.core.util.strings.Atom;
import com.ibm.wala.types.Descriptor;
import com.ibm.wala.types.TypeName;
import org.junit.jupiter.api.Test;

class NamesTest {
  @Test
  void buildsReadableMethodIdWithSimpleParameterTypes() {
    String id = Names.methodId(TypeName.string2TypeName("Lcom/example/Foo"),
        Atom.findOrCreateAsciiAtom("bar"),
        Descriptor.findOrCreateUTF8("(I[Ljava/lang/String;J)V"));

    assertThat(id).isEqualTo("com.example.Foo#bar(int,String[],long)");
  }

  @Test
  void methodWithoutParametersHasEmptyParentheses() {
    String id = Names.methodId(TypeName.string2TypeName("Lcom/example/Foo"),
        Atom.findOrCreateAsciiAtom("run"), Descriptor.findOrCreateUTF8("()V"));

    assertThat(id).isEqualTo("com.example.Foo#run()");
  }

  @Test
  void splitsIdIntoClassAndSignature() {
    assertThat(Names.classOf("com.example.Foo$Inner#bar(int)")).isEqualTo("com.example.Foo$Inner");
    assertThat(Names.signatureOf("com.example.Foo#bar(int)")).isEqualTo("bar(int)");
  }
}
