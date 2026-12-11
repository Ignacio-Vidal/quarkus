package io.quarkus.gradle.tasks;

import static io.quarkus.gradle.util.CustomFileSystemOperations.deleteFileIfExists;

import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import javax.inject.Inject;

import org.gradle.api.tasks.CacheableTask;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.LocalState;
import org.gradle.api.tasks.OutputDirectories;
import org.gradle.api.tasks.TaskAction;

import io.quarkus.gradle.QuarkusPlugin;

@CacheableTask
public abstract class QuarkusBuildCacheableAppParts extends QuarkusBuildTask {
    static final String QUARKUS_ARTIFACT_PROPERTIES = "quarkus-artifact.properties";

    @Inject
    public QuarkusBuildCacheableAppParts() {
        super("Quarkus application build with the ability to cache the built artifacts, excluding dependencies." +
                " Do not use this task directly, use '" + QuarkusPlugin.QUARKUS_BUILD_TASK_NAME + "'", true);
    }

    @SuppressWarnings("deprecation") // legacy JAR
    @Internal
    public boolean isCachedByDefault() {
        if (nativeEnabled()) {
            return false;
        }
        return switch (jarType()) {
            case FAST_JAR, LEGACY_JAR, AOT_JAR -> true;
            default -> false;
        };
    }

    /**
     * Points to {@code build/quarkus-build/app} and includes the uber-jar, native runner and "quarkus-app" directory
     * w/o the `lib/` folder.
     */
    @SuppressWarnings("deprecation") // legacy JAR
    @OutputDirectories
    public Map<String, File> getOutputDirectories() {
        Map<String, File> outputs = new HashMap<>();
        if (nativeEnabled()) {
            if (nativeSourcesOnly()) {
                // nothing
            } else {
                outputs.put("app-build-dir", appBuildDir().toFile());
            }
        } else {
            switch (jarType()) {
                case FAST_JAR, LEGACY_JAR, AOT_JAR -> outputs.put("app-build-dir", appBuildDir().toFile());
                case MUTABLE_JAR, UBER_JAR -> {
                }
            }
        }
        return outputs;
    }

    @LocalState
    public Set<File> getLocalStateFiles() {
        return Set.of(
                genBuildDir().toFile(),
                fastJar(),
                gradleBuildDir().resolve("lib").toFile(),
                runnerJar(),
                nativeRunner(),
                nativeSources(),
                gradleBuildDir().resolve(nativeImageSourceJarDirName()).toFile(),
                artifactProperties());
    }

    @SuppressWarnings("deprecation") // legacy JAR
    @TaskAction
    public void performQuarkusBuild() {
        Path appDir = appBuildDir();

        // Caching and "up-to-date" checks depend on the inputs, this 'delete()' should ensure that the up-to-date
        // checks work against "clean" outputs, considering that the outputs depend on the package-type.
        getFileSystemOperations().delete(delete -> delete.delete(appDir));

        if (nativeEnabled()) {
            if (nativeSourcesOnly()) {
                getLogger().info(
                        "Falling back to 'full quarkus application build' for native sources, this task's output is empty for this package type");
            } else {
                fastJarBuild();
            }
        } else {
            switch (jarType()) {
                case FAST_JAR, AOT_JAR -> fastJarBuild();
                case LEGACY_JAR -> legacyJarBuild();
                case MUTABLE_JAR, UBER_JAR -> getLogger().info(
                        "Falling back to 'full quarkus application build' for JAR type {}, this task's output is empty for this package type",
                        jarType());
            }
        }
    }

    private void legacyJarBuild() {
        generateBuild();

        Path genDir = genBuildDir();
        Path appDir = appBuildDir();

        getLogger().info("Synchronizing Quarkus legacy-jar app for JAR type {} into {}", jarType(),
                appDir);

        getFileSystemOperations().syncPreservingTimestamps(sync -> {
            sync.into(appDir);
            sync.from(genDir);
            sync.include("**", QUARKUS_ARTIFACT_PROPERTIES);
            sync.exclude("lib/**");
        });
        getFileSystemOperations().copyPreservingTimestamps(copy -> {
            copy.into(appDir);
            copy.from(genDir);
            copy.include("lib/modified-*");
        });

        if (Files.isRegularFile(appDir.resolve(APP_CDS))) {
            // from the augmentation output, as most of lib/ is not in this task's: its jars keep the times of their source
            recordJarTimestamps(genDir, appDir.resolve(JAR_TIMESTAMPS));
        }
        deleteCopiedBuildOutputs();
    }

    private void fastJarBuild() {
        generateBuild();

        String outputDirectory = outputDirectory();
        Path genDir = genBuildDir();
        Path appDir = appBuildDir();

        if (nativeEnabled()) {
            if (nativeSourcesOnly()) {
                getLogger().info("Synchronizing Quarkus fast-jar-like app for native sources into {}",
                        appDir);
            } else {
                getLogger().info("Synchronizing Quarkus fast-jar-like app for native into {}",
                        appDir);
            }
        } else {
            getLogger().info("Synchronizing Quarkus fast-jar-like app for JAR type {} into {}", jarType(),
                    appDir);
        }

        getFileSystemOperations().syncPreservingTimestamps(sync -> {
            sync.into(appDir);
            sync.from(genDir);
            sync.exclude(outputDirectory + "/lib/**");
        });

        if (Files.isRegularFile(appDir.resolve(outputDirectory).resolve(APP_CDS))) {
            // from the augmentation output, as lib/ is not in this task's: its jars keep the times of their source
            recordJarTimestamps(genDir.resolve(outputDirectory), appDir.resolve(JAR_TIMESTAMPS));
        }
        deleteCopiedBuildOutputs();
    }

    /**
     * Records the modification times of the jars an AppCDS archive was created with, for {@code quarkusBuild} to restore.
     */
    private static void recordJarTimestamps(Path appDir, Path timestampsFile) {
        try (Stream<Path> files = Files.walk(appDir)) {
            List<String> lines = new ArrayList<>();
            for (Path jar : files.filter(f -> f.toString().endsWith(".jar") && Files.isRegularFile(f)).sorted().toList()) {
                String relative = appDir.relativize(jar).toString().replace(File.separatorChar, '/');
                lines.add(relative + "=" + Files.getLastModifiedTime(jar).toMillis());
            }
            Files.write(timestampsFile, lines);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Deletes what the Quarkus build wrote into the outputs of quarkusBuild once it is copied, since Gradle does not
     * store a task in the build cache when its outputs hold files another task wrote.
     */
    private void deleteCopiedBuildOutputs() {
        // read-only, which Gradle's delete does not remove
        deleteFileIfExists(fastJar().toPath().resolve("app-cds.jsa"));
        File genDir = genBuildDir().toFile();
        Object[] written = getLocalStateFiles().stream().filter(file -> !file.equals(genDir)).toArray();
        getFileSystemOperations().delete(delete -> delete.delete(written));
    }
}
