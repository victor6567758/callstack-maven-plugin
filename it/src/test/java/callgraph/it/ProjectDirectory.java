package callgraph.it;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the integration test module from wherever the tests are started (Maven, IDE, any working folder). */
final class ProjectDirectory {
  private static final String ARTIFACT = "<artifactId>callgraph-it</artifactId>";
  private static final Pattern VERSION =
      Pattern.compile("<artifactId>callgraph-parent</artifactId>\\s*<version>([^<]+)</version>");

  private static final Path ROOT = find();

  private ProjectDirectory() {}

  /** The folder of the integration test module. */
  static Path root() {
    return ROOT;
  }

  /** The folder of the parent project: the other modules are built from it. */
  static Path repository() {
    return ROOT.getParent();
  }

  /** The version this module inherits from the parent pom; the modules are built from these sources. */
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
      for (Path module : new Path[] {directory, directory.resolve("it")}) {
        Path pom = module.resolve("pom.xml");
        try {
          if (Files.isRegularFile(pom) && Files.readString(pom).contains(ARTIFACT)) {
            return module;
          }
        } catch (IOException e) {
          throw new IllegalStateException(e);
        }
      }
    }
    throw new IllegalStateException("the integration test module (pom.xml of callgraph-it) is not"
        + " above " + System.getProperty("user.dir"));
  }
}
