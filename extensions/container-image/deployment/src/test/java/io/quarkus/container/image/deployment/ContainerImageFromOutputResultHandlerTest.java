package io.quarkus.container.image.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ContainerImageFromOutputResultHandlerTest {

    @Test
    void writesTheImageWithARelativeOutputDirectory(@TempDir Path buildDir) throws IOException {
        Map<String, String> metadata = new LinkedHashMap<>();
        metadata.put("container-image", "acme/app:1.0");
        metadata.put("pull-required", "false");
        metadata.put("output-directory", buildDir.resolve("quarkus-app").toString());

        ContainerImageFromOutputResultHandler.write(buildDir, "jar-container", metadata);

        Properties properties = read(buildDir);
        assertThat(properties).containsEntry("type", "jar-container")
                .containsEntry("metadata.container-image", "acme/app:1.0")
                .containsEntry("metadata.pull-required", "false")
                .containsEntry("metadata.output-directory", "quarkus-app");
    }

    @Test
    void outputDirectoryIsTheBuildDirectory(@TempDir Path buildDir) throws IOException {
        ContainerImageFromOutputResultHandler.write(buildDir, "jar-container",
                Map.of("output-directory", buildDir.toString()));

        assertThat(read(buildDir)).containsEntry("metadata.output-directory", ".");
    }

    private static Properties read(Path buildDir) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(
                buildDir.resolve(ContainerImageFromOutputResultHandler.METADATA_FILE_NAME))) {
            properties.load(reader);
        }
        return properties;
    }
}
