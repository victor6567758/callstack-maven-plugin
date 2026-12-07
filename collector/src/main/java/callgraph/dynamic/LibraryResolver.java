package callgraph.dynamic;

import java.net.URISyntaxException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.util.HashMap;
import java.util.Map;

/** Finds the Maven artifact (group:artifact:version) that a class was loaded from. */
public final class LibraryResolver {
  private static final String REPOSITORY = "repository";
  private static final String NONE = "";

  private final Map<String, String> artifactByClass = new HashMap<>();

  /** Resolves the class once; returns null for classes that are not loaded from a jar. */
  String artifactOf(String className) {
    String artifact = artifactByClass.computeIfAbsent(className, this::resolve);
    return artifact.isEmpty() ? null : artifact;
  }

  Map<String, String> resolved() {
    Map<String, String> result = new HashMap<>();
    artifactByClass.forEach((name, artifact) -> {
      if (!artifact.isEmpty()) {
        result.put(name, artifact);
      }
    });
    return result;
  }

  private String resolve(String className) {
    try {
      Class<?> type = Class.forName(className, false, ClassLoader.getSystemClassLoader());
      CodeSource source = type.getProtectionDomain().getCodeSource();
      if (source == null || source.getLocation() == null) {
        return NONE;
      }
      Path location = Paths.get(source.getLocation().toURI());
      return location.toString().endsWith(".jar") ? artifactOfJar(location) : NONE;
    } catch (ClassNotFoundException | LinkageError | URISyntaxException | RuntimeException e) {
      return NONE;
    }
  }

  /** ~/.m2/repository/org/x/lib/1.0/lib-1.0.jar becomes org.x:lib:1.0. */
  public static String artifactOfJar(Path jar) {
    Path version = jar.getParent();
    Path artifact = version == null ? null : version.getParent();
    if (artifact == null) {
      return jar.getFileName().toString();
    }
    StringBuilder group = new StringBuilder();
    boolean inRepository = false;
    for (Path part : artifact.getParent() == null ? artifact : artifact.getParent()) {
      if (inRepository) {
        group.append(group.length() == 0 ? "" : ".").append(part);
      } else if (part.toString().equals(REPOSITORY)) {
        inRepository = true;
      }
    }
    if (!inRepository) {
      return jar.getFileName().toString();
    }
    return group + ":" + artifact.getFileName() + ":" + version.getFileName();
  }
}
