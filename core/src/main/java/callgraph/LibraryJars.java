package callgraph;

import callgraph.dynamic.LibraryResolver;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** Finds the library artifact (group:artifact:version) that provides each of the given classes. */
final class LibraryJars {
  private LibraryJars() {}

  /** Classes that no jar of {@code libraryPath} contains are left out. */
  static Map<String, String> artifactsOf(Set<String> classNames, String libraryPath) {
    Map<String, String> artifactByClass = new HashMap<>();
    if (classNames.isEmpty()) {
      return artifactByClass;
    }
    for (String jar : libraryPath.split(File.pathSeparator)) {
      if (jar.endsWith(".jar")) {
        addClassesOf(jar, classNames, artifactByClass);
      }
    }
    return artifactByClass;
  }

  private static void addClassesOf(String jar, Set<String> wanted, Map<String, String> result) {
    String artifact = null;
    try (ZipFile zip = new ZipFile(jar)) {
      Enumeration<? extends ZipEntry> entries = zip.entries();
      while (entries.hasMoreElements()) {
        String name = entries.nextElement().getName();
        if (!name.endsWith(".class")) {
          continue;
        }
        String className = name.substring(0, name.length() - ".class".length()).replace('/', '.');
        if (wanted.contains(className) && !result.containsKey(className)) {
          artifact = artifact == null ? LibraryResolver.artifactOfJar(Path.of(jar)) : artifact;
          result.put(className, artifact);
        }
      }
    } catch (IOException | RuntimeException e) {
      // an unreadable jar only means its classes get no version
    }
  }
}
