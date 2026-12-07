package callgraph.maven;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PreflightTest {
  @TempDir Path directory;

  @Test
  void classFileVersionIsReadFromTheHeader() throws IOException {
    assertThat(Preflight.classMajorVersion(classFile("A.class", 65))).isEqualTo(65);
  }

  @Test
  void aFileThatIsNotAClassIsRejected() throws IOException {
    Path text = directory.resolve("A.class");
    Files.writeString(text, "not a class file at all");

    assertThatThrownBy(() -> Preflight.classMajorVersion(text)).isInstanceOf(IOException.class);
  }

  @Test
  void highestVersionAmongTheClassesInAFolder() throws IOException {
    classFile("classes/p/A.class", 55);
    classFile("classes/p/B.class", 61);

    assertThat(Preflight.highestMajorVersion(directory.resolve("classes"))).isEqualTo(61);
  }

  @Test
  void missingOrEmptyFolderHasNoVersion() throws IOException {
    Files.createDirectories(directory.resolve("empty"));

    assertThat(Preflight.highestMajorVersion(directory.resolve("missing"))).isZero();
    assertThat(Preflight.highestMajorVersion(directory.resolve("empty"))).isZero();
  }

  @Test
  void aspectjVersionComesFromTheWeaverSectionOfTheManifest() throws IOException {
    Manifest manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    Attributes section = new Attributes();
    section.put(new Attributes.Name("Implementation-Version"), "1.9.7");
    manifest.getEntries().put("org/aspectj/weaver/", section);

    assertThat(Preflight.aspectjVersion(jar("kieker.jar", manifest))).isEqualTo("1.9.7");
  }

  @Test
  void aspectjVersionOfAStandaloneWeaverIsTheMainVersion() throws IOException {
    Manifest manifest = new Manifest();
    manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
    manifest.getMainAttributes().put(Attributes.Name.IMPLEMENTATION_VERSION, "1.9.22");

    assertThat(Preflight.aspectjVersion(jar("weaver.jar", manifest))).isEqualTo("1.9.22");
  }

  @Test
  void newestClassFileVersionPerAspectjRelease() {
    assertThat(Preflight.maxSupportedMajor("1.9.6")).isZero();
    assertThat(Preflight.maxSupportedMajor("1.9.7")).isEqualTo(60);
    assertThat(Preflight.maxSupportedMajor("1.9.8")).isEqualTo(61);
    assertThat(Preflight.maxSupportedMajor("1.9.20")).isEqualTo(64);
    assertThat(Preflight.maxSupportedMajor("1.9.21")).isEqualTo(65);
    assertThat(Preflight.maxSupportedMajor("1.9.22.1")).isEqualTo(66);
    assertThat(Preflight.maxSupportedMajor("1.9.25")).isEqualTo(68);
  }

  @Test
  void classFileVersionMapsToTheJavaRelease() {
    assertThat(Preflight.javaRelease(55)).isEqualTo(11);
    assertThat(Preflight.javaRelease(65)).isEqualTo(21);
  }

  @Test
  void classesNewerThanTheWeaverReadsGiveOneWarningWithTheRemedy() {
    List<String> findings = Preflight.findings(65, "1.9.7");

    assertThat(findings).hasSize(1);
    assertThat(findings.get(0)).contains("Java 21 (class file 65)", "AspectJ 1.9.7",
        "Java 16 (class file 60)", "-Dcallgraph.weaverJar");
  }

  @Test
  void supportedUnknownOrMissingInformationGivesNoWarning() {
    assertThat(Preflight.findings(55, "1.9.7")).isEmpty();
    assertThat(Preflight.findings(0, "1.9.7")).isEmpty();
    assertThat(Preflight.findings(65, null)).isEmpty();
  }

  private Path classFile(String name, int major) throws IOException {
    Path file = directory.resolve(name);
    Files.createDirectories(file.getParent());
    try (OutputStream out = Files.newOutputStream(file);
        DataOutputStream data = new DataOutputStream(out)) {
      data.writeInt(0xCAFEBABE);
      data.writeShort(0);
      data.writeShort(major);
    }
    return file;
  }

  private Path jar(String name, Manifest manifest) throws IOException {
    Path file = directory.resolve(name);
    try (OutputStream out = Files.newOutputStream(file);
        JarOutputStream jar = new JarOutputStream(out, manifest)) {
      jar.flush();
    }
    return file;
  }
}
