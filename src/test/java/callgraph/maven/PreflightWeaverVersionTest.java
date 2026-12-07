package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PreflightWeaverVersionTest {
  @TempDir Path directory;

  @Test
  void aWeaverWithOnlyABundleVersionIsStillRecognized() throws IOException {
    Manifest manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().putValue("Bundle-Version", "1.9.22.1");
    Path jar = directory.resolve("weaver.jar");
    try (OutputStream out = Files.newOutputStream(jar);
        JarOutputStream jarOut = new JarOutputStream(out, manifest)) {
      jarOut.flush();
    }

    String version = Preflight.aspectjVersion(jar);

    assertThat(version).isEqualTo("1.9.22.1");
    assertThat(Preflight.maxSupportedMajor(version)).isEqualTo(66);
    assertThat(Preflight.findings(65, version)).isEmpty();
  }
}
