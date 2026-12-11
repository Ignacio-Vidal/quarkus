package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/**
 * An AppCDS archive restored from the build cache still works: the JVM checks the modification time of the jars the
 * archive was created from, which a cache restore would otherwise change.
 */
public class AppCdsFromBuildCacheTest extends QuarkusGradleWrapperTestBase {

    private static final String[] APP_CDS = { "--build-cache", "-Dquarkus.package.jar.aot.enabled=true",
            "-Dquarkus.package.jar.aot.type=AppCDS" };

    @Test
    public void fastJarArchiveRestoredFromTheBuildCache() throws Exception {
        File projectDir = getProjectDir("basic-java-application-project");

        BuildResult built = runGradleWrapper(projectDir, withTasks("fast-jar", "clean", "quarkusBuild"));
        assertThat(BuildResult.isSuccessful(built.getTasks().get(":quarkusAppPartsBuild"))).isTrue();
        assertStartsWithArchive(projectDir.toPath().resolve("build/quarkus-app"));
        // the dependency jars keep the times of their source, which differ on another machine or after a reinstall
        assertThat(Files.readAllLines(projectDir.toPath().resolve("build/quarkus-build/app/jar-timestamps.properties")))
                .anyMatch(line -> line.startsWith("lib/boot/"))
                .anyMatch(line -> line.startsWith("lib/main/"));

        BuildResult fromCache = runGradleWrapper(projectDir, withTasks("fast-jar", "clean", "quarkusBuild"));
        assertThat(fromCache.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertStartsWithArchive(projectDir.toPath().resolve("build/quarkus-app"));
    }

    @Test
    public void legacyJarArchiveRestoredFromTheBuildCache() throws Exception {
        File projectDir = getProjectDir("basic-java-application-project");

        runGradleWrapper(projectDir, withTasks("legacy-jar", "clean", "quarkusBuild"));
        assertStartsWithArchive(projectDir.toPath().resolve("build"));
        assertThat(Files.readAllLines(projectDir.toPath().resolve("build/quarkus-build/app/jar-timestamps.properties")))
                .anyMatch(line -> line.startsWith("lib/") && !line.startsWith("lib/modified-"));

        BuildResult fromCache = runGradleWrapper(projectDir, withTasks("legacy-jar", "clean", "quarkusBuild"));
        assertThat(fromCache.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertStartsWithArchive(projectDir.toPath().resolve("build"));
    }

    @Test
    public void uberJarArchiveIsNotRestoredFromTheBuildCache() throws Exception {
        File projectDir = getProjectDir("basic-java-application-project");

        runGradleWrapper(projectDir, withTasks("uber-jar", "clean", "quarkusBuild"));
        assertStartsWithArchive(projectDir.toPath().resolve("build"));

        // quarkusBuild creates the archive of an uber-jar, and a restore would change the runner jar it is bound to
        BuildResult rebuilt = runGradleWrapper(projectDir, withTasks("uber-jar", "clean", "quarkusBuild"));
        assertThat(rebuilt.getTasks().get(":quarkusBuild")).isEqualTo(BuildResult.SUCCESS_OUTCOME);
        assertStartsWithArchive(projectDir.toPath().resolve("build"));
    }

    private static String[] withTasks(String jarType, String... tasks) {
        List<String> args = new ArrayList<>(List.of(tasks));
        args.addAll(List.of(APP_CDS));
        args.add("-Dquarkus.package.jar.type=" + jarType);
        return args.toArray(String[]::new);
    }

    // -Xshare:on makes the JVM fail when it cannot use the archive
    private static void assertStartsWithArchive(Path appDir) throws Exception {
        assertThat(appDir.resolve("app-cds.jsa")).exists();
        String jar;
        try (Stream<Path> files = Files.list(appDir)) {
            jar = files.map(f -> f.getFileName().toString())
                    .filter(f -> f.equals("quarkus-run.jar") || f.endsWith("-runner.jar")).findFirst().orElseThrow();
        }
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-Xshare:on", "-XX:SharedArchiveFile=app-cds.jsa",
                "-Dquarkus.http.port=0", "-jar", jar)
                .directory(appDir.toFile()).redirectErrorStream(true).start();
        StringBuffer output = new StringBuffer();
        Thread reader = new Thread(() -> read(process.getInputStream(), output));
        reader.start();
        try {
            for (int i = 0; i < 60 && process.isAlive() && !output.toString().contains("started in"); i++) {
                Thread.sleep(500);
            }
            assertThat(output.toString()).contains("started in");
        } finally {
            process.destroy();
            process.waitFor(10, TimeUnit.SECONDS);
            reader.join(TimeUnit.SECONDS.toMillis(10));
        }
    }

    private static void read(InputStream in, StringBuffer output) {
        try (in) {
            byte[] buffer = new byte[4096];
            for (int n; (n = in.read(buffer)) >= 0;) {
                output.append(new String(buffer, 0, n, StandardCharsets.UTF_8));
            }
        } catch (IOException ignored) {
            // the process was destroyed
        }
    }
}
