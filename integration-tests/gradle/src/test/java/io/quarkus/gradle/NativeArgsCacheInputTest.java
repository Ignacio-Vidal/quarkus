package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

/**
 * The {@code nativeArgs} of {@code quarkusBuild} are an input of the build, and survive the configuration cache.
 * Native sources show the arguments without building a native executable.
 */
public class NativeArgsCacheInputTest extends QuarkusGradleWrapperTestBase {

    private static final String[] NATIVE_SOURCES = { "-Dquarkus.native.enabled=true",
            "-Dquarkus.native.sources-only=true", "-Dquarkus.package.jar.enabled=false" };

    @Test
    public void changedNativeArgsBuildAgain() throws Exception {
        File projectDir = getProjectDir("native-args-cache-input");

        BuildResult first = build(projectDir, "-H:+First", "clean");
        assertThat(BuildResult.isSuccessful(first.getTasks().get(":quarkusBuild"))).isTrue();
        assertThat(nativeImageArgs(projectDir)).content().contains("-H:+First");

        BuildResult same = build(projectDir, "-H:+First");
        assertThat(same.getTasks().get(":quarkusBuild")).isEqualTo(BuildResult.UPTODATE_OUTCOME);

        BuildResult changed = build(projectDir, "-H:+Second");
        assertThat(changed.getTasks().get(":quarkusBuild")).isEqualTo(BuildResult.SUCCESS_OUTCOME);
        assertThat(nativeImageArgs(projectDir)).content().contains("-H:+Second").doesNotContain("-H:+First");
    }

    @Test
    public void nativeArgsSurviveTheConfigurationCache() throws Exception {
        File projectDir = getProjectDir("native-args-cache-input");

        // the second build reuses the configuration cache entry of the first one
        build(projectDir, "-H:+Cached", "clean");
        BuildResult reused = build(projectDir, "-H:+Cached", "clean");
        assertThat(reused.getOutput()).contains("Reusing configuration cache");
        assertThat(nativeImageArgs(projectDir)).content().contains("-H:+Cached");
    }

    private BuildResult build(File projectDir, String nativeBuildArgs, String... tasks) throws Exception {
        String[] args = new String[tasks.length + NATIVE_SOURCES.length + 2];
        System.arraycopy(tasks, 0, args, 0, tasks.length);
        args[tasks.length] = "quarkusBuild";
        System.arraycopy(NATIVE_SOURCES, 0, args, tasks.length + 1, NATIVE_SOURCES.length);
        args[args.length - 1] = "-PnativeBuildArgs=" + nativeBuildArgs;
        return runGradleWrapper(projectDir, args);
    }

    private static Path nativeImageArgs(File projectDir) {
        return projectDir.toPath().resolve("build/native-sources/native-image.args");
    }
}
