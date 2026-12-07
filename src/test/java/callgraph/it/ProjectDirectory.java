package callgraph.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the plugin project from wherever the tests are started (Maven, IDE, any working folder). */
final class ProjectDirectory {
  private static final String ARTIFACT = "<artifactId>callgraph-maven-plugin</artifactId>";
  private static final Pattern VERSION =
      Pattern.compile("<artifactId>callgraph-maven-plugin</artifactId>\\s*<version>([^<]+)</version>");

  private static final Path ROOT = find();

  private ProjectDirectory() {}

  static Path root() {
    return ROOT;
  }

  /** The version in the pom of the plugin project; the plugin is built from these sources. */
  static String pluginVersion() {
    try {
      Matcher matcher = VERSION.matcher(Files.readString(ROOT.resolve("pom.xml")));
      if (!matcher.find()) {
        throw new IllegalStateException("no plugin version in " + ROOT.resolve("pom.xml"));
      }
      return matcher.group(1).trim();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static Path find() {
    for (Path directory = Path.of(System.getProperty("user.dir")).toAbsolutePath();
        directory != null; directory = directory.getParent()) {
      Path pom = directory.resolve("pom.xml");
      try {
        if (Files.isRegularFile(pom) && Files.readString(pom).contains(ARTIFACT)) {
          return directory;
        }
      } catch (IOException e) {
        throw new IllegalStateException(e);
      }
    }
    throw new IllegalStateException("the plugin project (pom.xml of callgraph-maven-plugin) is not"
        + " above " + System.getProperty("user.dir"));
  }
}
