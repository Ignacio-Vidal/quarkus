package io.quarkus.container.image.jib.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JibMainClassTest {

    @Test
    void mainClassOfTheManifest(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, "io.quarkus.runner.GeneratedMain");
        assertThat(JibProcessor.mainClass(jar)).isEqualTo("io.quarkus.runner.GeneratedMain");
    }

    @Test
    void jarWithoutMainClass(@TempDir Path dir) throws IOException {
        Path jar = jar(dir, null);
        assertThatThrownBy(() -> JibProcessor.mainClass(jar)).hasMessageContaining("no Main-Class");
    }

    @Test
    void missingJar(@TempDir Path dir) {
        assertThatThrownBy(() -> JibProcessor.mainClass(dir.resolve("app-runner.jar")))
                .hasMessageContaining("does not exist");
    }

    private static Path jar(Path dir, String mainClass) throws IOException {
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        if (mainClass != null) {
            manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, mainClass);
        }
        Path jar = dir.resolve("app-runner.jar");
        try (OutputStream out = Files.newOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
            return jar;
        }
    }
}
