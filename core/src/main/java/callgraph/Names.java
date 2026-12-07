package callgraph;

import com.ibm.wala.classLoader.IMethod;
import com.ibm.wala.core.util.strings.Atom;
import com.ibm.wala.types.Descriptor;
import com.ibm.wala.types.TypeName;
import java.util.StringJoiner;

/** Readable method ids: {@code com.example.Foo#bar(String,int)}. */
final class Names {
  private Names() {}

  static String className(TypeName type) {
    String name = type.toString();
    int start = 0;
    while (name.charAt(start) == '[') {
      start++;
    }
    name = name.substring(start);
    if (name.startsWith("L")) {
      name = name.substring(1);
    }
    return name.replace('/', '.');
  }

  static String methodId(IMethod method) {
    return methodId(method.getDeclaringClass().getName(), method.getName(), method.getDescriptor());
  }

  static String methodId(TypeName owner, Atom name, Descriptor descriptor) {
    return className(owner) + "#" + name + "(" + parameters(descriptor) + ")";
  }

  private static String parameters(Descriptor descriptor) {
    TypeName[] parameters = descriptor.getParameters();
    if (parameters == null) {
      return "";
    }
    StringJoiner joiner = new StringJoiner(",");
    for (TypeName parameter : parameters) {
      joiner.add(simpleType(parameter));
    }
    return joiner.toString();
  }

  private static String simpleType(TypeName type) {
    String name = type.toString();
    int dimensions = 0;
    while (name.charAt(dimensions) == '[') {
      dimensions++;
    }
    String base = name.substring(dimensions);
    String simple;
    switch (base) {
      case "B" -> simple = "byte";
      case "C" -> simple = "char";
      case "D" -> simple = "double";
      case "F" -> simple = "float";
      case "I" -> simple = "int";
      case "J" -> simple = "long";
      case "S" -> simple = "short";
      case "Z" -> simple = "boolean";
      case "V" -> simple = "void";
      default -> {
        String internal = base.startsWith("L") ? base.substring(1) : base;
        simple = internal.substring(internal.lastIndexOf('/') + 1);
      }
    }
    return simple + "[]".repeat(dimensions);
  }

  static String classOf(String methodId) {
    return methodId.substring(0, methodId.indexOf('#'));
  }

  static String signatureOf(String methodId) {
    return methodId.substring(methodId.indexOf('#') + 1);
  }
}
