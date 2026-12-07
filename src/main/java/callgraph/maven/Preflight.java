package callgraph.maven;

import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.jar.Attributes;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Stream;

/** Checks whether the weaver can read the classes that are going to be measured. */
final class Preflight {
  private static final int CLASS_MAGIC = 0xCAFEBABE;
  private static final int FIRST_JAVA_MAJOR = 44;
  private static final int CLASSES_SAMPLED = 50;

  /** Highest class file version (major) per AspectJ release, from the AspectJ release notes. */
  private static final TreeMap<String, Integer> MAX_CLASS_VERSION = new TreeMap<>(
      Comparator.comparing(Preflight::versionParts, Preflight::compareParts));

  static {
    MAX_CLASS_VERSION.put("1.9.7", 60);
    MAX_CLASS_VERSION.put("1.9.8", 61);
    MAX_CLASS_VERSION.put("1.9.9", 62);
    MAX_CLASS_VERSION.put("1.9.19", 64);
    MAX_CLASS_VERSION.put("1.9.21", 65);
    MAX_CLASS_VERSION.put("1.9.22", 66);
    MAX_CLASS_VERSION.put("1.9.24", 68);
  }

  private Preflight() {}

  static int classMajorVersion(Path classFile) throws IOException {
    try (InputStream file = Files.newInputStream(classFile);
        DataInputStream in = new DataInputStream(file)) {
      if (in.readInt() != CLASS_MAGIC) {
        throw new IOException(classFile + " is not a class file");
      }
      in.readUnsignedShort();
      return in.readUnsignedShort();
    }
  }

  /** The highest class file version among the first classes found; 0 if there are none. */
  static int highestMajorVersion(Path classesDirectory) throws IOException {
    if (!Files.isDirectory(classesDirectory)) {
      return 0;
    }
    List<Path> classes;
    try (Stream<Path> files = Files.walk(classesDirectory)) {
      classes = files.filter(p -> p.toString().endsWith(".class")).limit(CLASSES_SAMPLED).toList();
    }
    int highest = 0;
    for (Path classFile : classes) {
      highest = Math.max(highest, classMajorVersion(classFile));
    }
    return highest;
  }

  /** The AspectJ version a jar contains, or null. */
  static String aspectjVersion(Path jar) throws IOException {
    try (JarFile file = new JarFile(jar.toFile())) {
      Manifest manifest = file.getManifest();
      Attributes weaver = manifest == null ? null : manifest.getAttributes("org/aspectj/weaver/");
      if (weaver != null && weaver.getValue("Implementation-Version") != null) {
        return weaver.getValue("Implementation-Version");
      }
      Attributes main = manifest == null ? null : manifest.getMainAttributes();
      if (main == null) {
        return null;
      }
      return main.getValue("Implementation-Version") != null
          ? main.getValue("Implementation-Version") : main.getValue("Bundle-Version");
    }
  }

  /** The highest class file version this AspectJ version reads; 0 when it is older than the table. */
  static int maxSupportedMajor(String aspectjVersion) {
    Map.Entry<String, Integer> entry = MAX_CLASS_VERSION
        .floorEntry(aspectjVersion);
    return entry == null ? 0 : entry.getValue();
  }

  static int javaRelease(int classMajor) {
    return classMajor - FIRST_JAVA_MAJOR;
  }

  /** A warning when the classes are newer than the weaver understands; empty when it should work. */
  static List<String> findings(int projectMajor, String aspectjVersion) {
    if (projectMajor == 0 || aspectjVersion == null) {
      return List.of();
    }
    int supported = maxSupportedMajor(aspectjVersion);
    if (projectMajor <= supported) {
      return List.of();
    }
    return List.of("The classes are Java " + javaRelease(projectMajor) + " (class file "
        + projectMajor + ") but AspectJ " + aspectjVersion + " is only known to read up to Java "
        + javaRelease(supported) + " (class file " + supported + "). Calls may not be recorded."
        + " Use a newer weaver with -Dcallgraph.weaverJar=<aspectjweaver.jar>.");
  }

  private static int[] versionParts(String version) {
    return Arrays.stream(version.split("[.-]")).limit(3).mapToInt(part -> {
      try {
        return Integer.parseInt(part);
      } catch (NumberFormatException e) {
        return 0;
      }
    }).toArray();
  }

  private static int compareParts(int[] a, int[] b) {
    for (int i = 0; i < Math.max(a.length, b.length); i++) {
      int left = i < a.length ? a[i] : 0;
      int right = i < b.length ? b[i] : 0;
      if (left != right) {
        return Integer.compare(left, right);
      }
    }
    return 0;
  }
}
