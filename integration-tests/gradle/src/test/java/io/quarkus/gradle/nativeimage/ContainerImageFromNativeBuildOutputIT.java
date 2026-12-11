package io.quarkus.gradle.nativeimage;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import io.quarkus.gradle.BuildResult;

/**
 * The container image of a native executable is built from the executable quarkusBuild restored from the build cache.
 */
public class ContainerImageFromNativeBuildOutputIT extends QuarkusNativeGradleITBase {

    @Test
    public void jibImageOfCachedNativeExecutable() throws Exception {
        File projectDir = getProjectDir("container-image-from-build-output-jib");
        // the executable is built for the Docker host, so the image is for its platform too
        String platform = "linux/" + (System.getProperty("os.arch").matches("aarch64|arm64") ? "arm64" : "amd64");
        String[] args = { "--build-cache", "-Dquarkus.native.enabled=true", "-Dquarkus.package.jar.enabled=false",
                "-Dquarkus.package.jar.aot.enabled=false", "-Dquarkus.jib.platforms=" + platform };

        runGradleWrapper(projectDir, withTasks(args, "clean", "quarkusBuild"));
        BuildResult fromCache = runGradleWrapper(projectDir, withTasks(args, "clean", "imageBuild"));
        assertThat(fromCache.getTasks().get(":quarkusBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertThat(BuildResult.isSuccessful(fromCache.getTasks().get(":imageBuild"))).isTrue();

        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(projectDir.toPath().resolve("build/quarkus-container-image.properties"))) {
            properties.load(reader);
        }
        assertThat(properties).containsEntry("type", "native-container");
        String image = properties.getProperty("metadata.container-image");
        try {
            String container = docker("run", "-d", image);
            try {
                String logs = "";
                for (int i = 0; i < 60 && !logs.contains("started in"); i++) {
                    Thread.sleep(1000);
                    logs = docker("logs", container);
                }
                assertThat(logs).contains("started in");
            } finally {
                docker("rm", "-f", container);
            }
        } finally {
            docker("rmi", "-f", image);
        }
    }

    private static String[] withTasks(String[] args, String... tasks) {
        List<String> all = new ArrayList<>(List.of(tasks));
        all.addAll(List.of(args));
        return all.toArray(String[]::new);
    }

    private static String docker(String... args) throws IOException {
        List<String> command = new ArrayList<>();
        command.add("docker");
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        try {
            String output = new String(process.getInputStream().readAllBytes());
            process.waitFor(2, TimeUnit.MINUTES);
            return output.trim();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
