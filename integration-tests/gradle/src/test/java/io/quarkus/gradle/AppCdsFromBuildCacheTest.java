package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

/**
 * An AppCDS archive restored from the build cache still works: the JVM checks the modification time of the jars the
 * archive was created from, which a cache restore would otherwise change.
 */
public class AppCdsFromBuildCacheTest extends QuarkusGradleWrapperTestBase {

    private static final String[] APP_CDS = { "--build-cache", "-Dquarkus.package.jar.aot.enabled=true",
            "-Dquarkus.package.jar.aot.type=AppCDS" };

    @Test
    public void appCdsArchiveRestoredFromTheBuildCache() throws Exception {
        File projectDir = getProjectDir("basic-java-application-project");

        BuildResult built = runGradleWrapper(projectDir, withTasks("clean", "quarkusBuild"));
        assertThat(BuildResult.isSuccessful(built.getTasks().get(":quarkusAppPartsBuild"))).isTrue();
        assertStartsWithArchive(projectDir);
        // the dependency jars keep the times of their source, which differ on another machine or after a reinstall
        assertThat(Files.readAllLines(projectDir.toPath().resolve("build/quarkus-build/app/jar-timestamps.properties")))
                .anyMatch(line -> line.startsWith("lib/boot/"))
                .anyMatch(line -> line.startsWith("lib/main/"));

        BuildResult fromCache = runGradleWrapper(projectDir, withTasks("clean", "quarkusBuild"));
        assertThat(fromCache.getTasks().get(":quarkusAppPartsBuild")).isEqualTo(BuildResult.FROM_CACHE);
        assertStartsWithArchive(projectDir);
    }

    private static String[] withTasks(String... tasks) {
        String[] args = new String[tasks.length + APP_CDS.length];
        System.arraycopy(tasks, 0, args, 0, tasks.length);
        System.arraycopy(APP_CDS, 0, args, tasks.length, APP_CDS.length);
        return args;
    }

    // -Xshare:on makes the JVM fail when it cannot use the archive
    private static void assertStartsWithArchive(File projectDir) throws Exception {
        Path appDir = projectDir.toPath().resolve("build/quarkus-app");
        assertThat(appDir.resolve("app-cds.jsa")).exists();
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-Xshare:on", "-XX:SharedArchiveFile=app-cds.jsa",
                "-Dquarkus.http.port=0", "-jar", "quarkus-run.jar")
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
