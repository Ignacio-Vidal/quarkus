package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledForJreRange;
import org.junit.jupiter.api.condition.JRE;

/**
 * The container image is built from the output of the Quarkus build, whether that output was built, is up to date or
 * comes from the build cache.
 */
public class ContainerImageFromBuildOutputTest extends QuarkusGradleWrapperTestBase {

    private final List<String> images = new ArrayList<>();

    @Test
    public void dockerImageFromCachedAndUpToDateOutput() throws Exception {
        File projectDir = getProjectDir("container-image-from-build-output-docker");

        // a build without an image stores the application in the build cache
        BuildResult build = runGradleWrapper(projectDir, "clean", "quarkusBuild", "--build-cache");
        assertThat(BuildResult.isSuccessful(build.getTasks().get(":quarkusAppPartsBuild"))).isTrue();

        BuildResult fromCache = runGradleWrapper(projectDir, "clean", "imageBuild", "--build-cache");
        assertThat(fromCache.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertThat(BuildResult.isSuccessful(fromCache.getTasks().get(":imageBuild"))).isTrue();
        String image = builtImage(projectDir, "docker");
        removeImage(image);

        BuildResult upToDate = runGradleWrapper(projectDir, "imageBuild", "--build-cache");
        assertThat(upToDate.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.UPTODATE_OUTCOME);
        assertThat(BuildResult.isSuccessful(upToDate.getTasks().get(":imageBuild"))).isTrue();
        assertThat(builtImage(projectDir, "docker")).isEqualTo(image);

        // @QuarkusIntegrationTest runs the image built from the output
        BuildResult intTest = runGradleWrapper(projectDir, "quarkusIntTest", "--build-cache");
        assertThat(BuildResult.isSuccessful(intTest.getTasks().get(":quarkusIntTest"))).isTrue();
        assertThat(projectDir.toPath().resolve("build/test-results/quarkusIntTest/TEST-org.acme.ExampleResourceIT.xml"))
                .content().contains("docker run").contains(image);
    }

    @Test
    public void imageOfNativeSourcesFailsAlsoWhenTheBuildIsUpToDate() throws Exception {
        File projectDir = getProjectDir("container-image-from-build-output-docker");
        List<String> nativeSources = List.of("-Dquarkus.native.enabled=true", "-Dquarkus.native.sources-only=true",
                "-Dquarkus.package.jar.enabled=false");

        runGradleWrapper(projectDir, withTasks(nativeSources, "clean", "quarkusBuild"));
        // an image of native sources fails when the build runs, so it also fails when the build would not run
        BuildResult upToDate = runGradleWrapper(true, projectDir, withTasks(nativeSources, "imageBuild"));
        assertThat(upToDate.getOutput()).contains("incompatible with the 'native-sources' package type");
        assertThat(upToDate.getTasks()).doesNotContainKey(":quarkusBuild");
    }

    @Test
    public void jibImageWithAppCdsArchiveOfTheBaseImageJvm() throws Exception {
        // -Xshare:on makes the JVM fail when it cannot use the archive
        jibImageWithArchiveOfTheBaseImageJvm("AppCDS", "-XX:SharedArchiveFile=", "-Xshare:on");
    }

    @Test
    @EnabledForJreRange(min = JRE.JAVA_25, disabledReason = "Leyden AOT caches are created with JDK 25 or newer")
    public void jibImageWithAotCacheOfTheBaseImageJvm() throws Exception {
        // -XX:AOTMode=on makes the JVM fail when it cannot use the cache
        jibImageWithArchiveOfTheBaseImageJvm("AOT", "-XX:AOTCache=", "-XX:AOTMode=on",
                "-Dquarkus.package.jar.aot.type=AOT", "-Dquarkus.package.jar.aot.phase=build");
    }

    private void jibImageWithArchiveOfTheBaseImageJvm(String type, String archiveFlag, String strictFlag,
            String... properties) throws Exception {
        File projectDir = getProjectDir("container-image-from-build-output-jib");
        List<String> args = new ArrayList<>(List.of(properties));
        args.add("--build-cache");
        // the archive only works on the platform it was created on, which is the platform of the Docker host
        args.add("-Dquarkus.jib.platforms=" + hostPlatform());

        runGradleWrapper(projectDir, withTasks(args, "clean", "quarkusBuild"));
        BuildResult fromCache = runGradleWrapper(projectDir, withTasks(args, "clean", "imageBuild"));
        assertThat(fromCache.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertThat(BuildResult.isSuccessful(fromCache.getTasks().get(":imageBuild"))).isTrue();
        assertThat(fromCache.getOutput()).contains("Creating the " + type + " archive with the JVM of the base image");
        String image = builtImage(projectDir, "jib");

        String toolOptions = docker("image", "inspect", image, "--format",
                "{{range .Config.Env}}{{println .}}{{end}}").lines()
                .filter(env -> env.startsWith("JAVA_TOOL_OPTIONS="))
                .map(env -> env.substring("JAVA_TOOL_OPTIONS=".length()))
                .findFirst().orElseThrow();
        assertThat(toolOptions).contains(archiveFlag);
        assertStarts("-e", "JAVA_TOOL_OPTIONS=" + toolOptions + " " + strictFlag, image);
    }

    @Test
    public void jibImageOfUberJarFromCachedOutput() throws Exception {
        // quarkusBuild builds an uber-jar, and the project caches it with cacheLargeArtifacts
        jibImageOfJarFromCachedOutput("uber-jar", ":quarkusBuild");
    }

    @Test
    public void jibImageOfLegacyJarFromCachedOutput() throws Exception {
        jibImageOfJarFromCachedOutput("legacy-jar", ":quarkusAppPartsBuild");
    }

    private void jibImageOfJarFromCachedOutput(String jarType, String buildTask) throws Exception {
        File projectDir = getProjectDir("container-image-from-build-output-jib");
        List<String> args = List.of("--build-cache", "-Dquarkus.package.jar.type=" + jarType,
                "-Dquarkus.package.jar.aot.enabled=false", "-Dquarkus.jib.platforms=" + hostPlatform());

        runGradleWrapper(projectDir, withTasks(args, "clean", "quarkusBuild"));
        BuildResult fromCache = runGradleWrapper(projectDir, withTasks(args, "clean", "imageBuild"));
        assertThat(fromCache.getTasks().get(buildTask)).isEqualTo(BuildResult.FROM_CACHE);
        assertThat(BuildResult.isSuccessful(fromCache.getTasks().get(":imageBuild"))).isTrue();
        assertStarts(builtImage(projectDir, "jib"));
    }

    private static void assertStarts(String... runArgs) throws Exception {
        List<String> command = new ArrayList<>(List.of("run", "-d"));
        command.addAll(List.of(runArgs));
        String container = docker(command.toArray(String[]::new));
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
    }

    private static String hostPlatform() {
        return "linux/" + (System.getProperty("os.arch").matches("aarch64|arm64") ? "arm64" : "amd64");
    }

    private static String[] withTasks(List<String> args, String... tasks) {
        List<String> all = new ArrayList<>(List.of(tasks));
        all.addAll(args);
        return all.toArray(String[]::new);
    }

    private String builtImage(File projectDir, String builder) throws IOException {
        Properties properties = new Properties();
        try (Reader reader = Files.newBufferedReader(projectDir.toPath().resolve("build/quarkus-container-image.properties"))) {
            properties.load(reader);
        }
        assertThat(properties).containsEntry("type", "jar-container");
        String image = properties.getProperty("metadata.container-image");
        assertThat(image).contains("from-build-output-" + builder);
        images.add(image);
        assertThat(docker("images", "-q", image)).as("image %s", image).isNotBlank();
        return image;
    }

    private void removeImage(String image) throws Exception {
        docker("rmi", "-f", image);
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

    @AfterEach
    void removeImages() throws Exception {
        for (String image : images) {
            removeImage(image);
        }
    }
}
