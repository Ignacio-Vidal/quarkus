package io.quarkus.test.junit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class IntegrationTestUtilContainerImageTest {

    @Test
    void imageBuiltFromTheOutputReplacesTheJar(@TempDir Path buildDir) throws IOException {
        Path artifact = write(buildDir.resolve("quarkus-artifact.properties"), "type=jar\npath=quarkus-app/quarkus-run.jar\n",
                1_000);
        write(buildDir.resolve(IntegrationTestUtil.CONTAINER_IMAGE_PROPERTIES),
                "type=jar-container\nmetadata.container-image=acme/app\\:1.0\n", 2_000);

        Properties properties = load(artifact);
        IntegrationTestUtil.addContainerImage(artifact, properties);

        assertThat(properties).containsEntry("type", "jar-container")
                .containsEntry("metadata.container-image", "acme/app:1.0")
                .containsEntry("path", "quarkus-app/quarkus-run.jar");
    }

    @Test
    void imageOlderThanTheOutputIsIgnored(@TempDir Path buildDir) throws IOException {
        write(buildDir.resolve(IntegrationTestUtil.CONTAINER_IMAGE_PROPERTIES), "type=jar-container\n", 1_000);
        Path artifact = write(buildDir.resolve("quarkus-artifact.properties"), "type=jar\n", 2_000);

        Properties properties = load(artifact);
        IntegrationTestUtil.addContainerImage(artifact, properties);

        assertThat(properties).containsEntry("type", "jar");
    }

    @Test
    void noImage(@TempDir Path buildDir) throws IOException {
        Path artifact = write(buildDir.resolve("quarkus-artifact.properties"), "type=jar\n", 1_000);

        Properties properties = load(artifact);
        IntegrationTestUtil.addContainerImage(artifact, properties);

        assertThat(properties).containsOnlyKeys("type");
    }

    private static Path write(Path file, String content, long seconds) throws IOException {
        Files.writeString(file, content);
        Files.setLastModifiedTime(file, FileTime.fromMillis(seconds * 1000));
        return file;
    }

    private static Properties load(Path file) throws IOException {
        Properties properties = new Properties();
        try (var reader = Files.newBufferedReader(file)) {
            properties.load(reader);
        }
        return properties;
    }
}
