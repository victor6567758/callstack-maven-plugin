package callgraph;

import java.io.File;
import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Finds compiled module classes, library jars and the module each class belongs to. */
final class ProjectScanner {
  record Scan(String app, String lib, Map<String, String> moduleByClass, int appDirs, int libJars) {}

  private ProjectScanner() {}

  static Scan scan(Path root) throws IOException {
    List<Path> classDirs = findClassDirs(root);
    Map<String, String> moduleByClass = new HashMap<>();
    for (Path classes : classDirs) {
      String module = moduleName(root, classes);
      try (Stream<Path> files = Files.walk(classes)) {
        files.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
          String relative = classes.relativize(p).toString();
          String className = relative.substring(0, relative.length() - ".class".length())
              .replace(File.separatorChar, '.');
          moduleByClass.putIfAbsent(className, module);
        });
      }
    }
    List<String> jars = findLibraryJars(root, classDirs);
    return new Scan(
        classDirs.stream().map(Path::toString).collect(Collectors.joining(File.pathSeparator)),
        String.join(File.pathSeparator, jars),
        moduleByClass,
        classDirs.size(),
        jars.size());
  }

  private static String moduleName(Path root, Path classesDir) {
    String module = root.relativize(classesDir.getParent().getParent()).toString();
    return module.isEmpty() ? "_root" : module;
  }

  private static List<Path> findClassDirs(Path root) throws IOException {
    List<Path> dirs = new ArrayList<>();
    Files.walkFileTree(root, new SimpleFileVisitor<>() {
      @Override
      public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
        String name = dir.getFileName().toString();
        if (name.equals("node_modules") || name.equals(".git") || name.equals("callgraph-out")) {
          return FileVisitResult.SKIP_SUBTREE;
        }
        if (name.equals("target")) {
          Path classes = dir.resolve("classes");
          if (Files.isDirectory(classes)) {
            dirs.add(classes);
          }
          return FileVisitResult.SKIP_SUBTREE;
        }
        return FileVisitResult.CONTINUE;
      }
    });
    return dirs;
  }

  /** Jars from each module's target/classpath.txt (mvn dependency:build-classpath) plus the distribution. */
  private static List<String> findLibraryJars(Path root, List<Path> classDirs) throws IOException {
    Set<String> jars = new TreeSet<>();
    for (Path classes : classDirs) {
      Path file = classes.getParent().resolve("classpath.txt");
      if (!Files.isRegularFile(file)) {
        continue;
      }
      for (String entry : Files.readString(file).trim().split(File.pathSeparator)) {
        if (entry.endsWith(".jar") && !isModuleJar(entry) && Files.exists(Path.of(entry))) {
          jars.add(entry);
        }
      }
    }
    jars.addAll(distributionJars(root));
    return new ArrayList<>(jars);
  }

  private static boolean isModuleJar(String entry) {
    return Path.of(entry).getFileName().toString().startsWith("dremio-");
  }

  private static List<String> distributionJars(Path root) throws IOException {
    Path target = root.resolve("distribution/server/target");
    if (!Files.isDirectory(target)) {
      return List.of();
    }
    try (Stream<Path> paths = Files.walk(target, 4)) {
      Optional<Path> jars = paths
          .filter(p -> p.getFileName().toString().equals("jars") && Files.isDirectory(p))
          .findFirst();
      if (jars.isEmpty()) {
        return List.of();
      }
      try (Stream<Path> files = Files.list(jars.get())) {
        return files
            .filter(p -> p.getFileName().toString().endsWith(".jar"))
            .filter(p -> !p.getFileName().toString().startsWith("dremio-"))
            .map(Path::toString)
            .sorted()
            .toList();
      }
    }
  }
}
