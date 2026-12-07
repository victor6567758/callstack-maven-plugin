package callgraph;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Reads the class to Maven artifact files that the aggregating writer leaves in the raw folder. */
final class Libraries {
  private Libraries() {}

  /** Class name to "group:artifact:version"; empty when the raw folder has no such file. */
  static Map<String, String> read(Path raw) throws IOException {
    Map<String, String> artifactByClass = new HashMap<>();
    if (!Files.isDirectory(raw)) {
      return artifactByClass;
    }
    List<Path> files;
    try (Stream<Path> list = Files.list(raw)) {
      files = list.filter(p -> p.getFileName().toString().startsWith("libraries-")).sorted().toList();
    }
    for (Path file : files) {
      for (String line : Files.readAllLines(file)) {
        String[] parts = line.split("\t", 2);
        if (parts.length == 2) {
          artifactByClass.put(parts[0], parts[1]);
        }
      }
    }
    return artifactByClass;
  }
}
