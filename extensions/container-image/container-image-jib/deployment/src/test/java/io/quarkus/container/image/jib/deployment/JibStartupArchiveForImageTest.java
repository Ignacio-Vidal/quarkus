package io.quarkus.container.image.jib.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.deployment.pkg.builditem.JvmStartupOptimizerArchiveType;

class JibStartupArchiveForImageTest {

    @Test
    void archiveIsForJibDefaultPlatform() {
        assertThat(JibProcessor.archivePlatform(Optional.empty())).contains("linux/amd64");
        assertThat(JibProcessor.archivePlatform(Optional.of(Set.of()))).contains("linux/amd64");
    }

    @Test
    void archiveIsForTheOnlyPlatform() {
        assertThat(JibProcessor.archivePlatform(Optional.of(Set.of("linux/arm64")))).contains("linux/arm64");
    }

    @Test
    void noArchiveForSeveralPlatforms() {
        assertThat(JibProcessor.archivePlatform(Optional.of(Set.of("linux/amd64", "linux/arm64")))).isEmpty();
    }

    @Test
    void stagedApplicationKeepsModificationTimesAndDropsTheArchive(@TempDir Path dir) throws IOException {
        Path appDir = dir.resolve("quarkus-app");
        Path runJar = Files.createDirectories(appDir).resolve("quarkus-run.jar");
        Files.writeString(runJar, "run");
        Path bootJar = Files.createDirectories(appDir.resolve("lib/boot")).resolve("boot.jar");
        Files.writeString(bootJar, "boot");
        Files.writeString(appDir.resolve("app-cds.jsa"), "archive");
        Files.writeString(appDir.resolve("app.aot"), "archive");
        Files.writeString(Files.createDirectories(appDir.resolve("app-scc")).resolve("cache"), "archive");
        FileTime time = FileTime.fromMillis(1_000_000_000_000L);
        Files.setLastModifiedTime(runJar, time);
        Files.setLastModifiedTime(bootJar, time);

        Path staged = dir.resolve("staging/quarkus-app");
        JibProcessor.stageApplication(appDir, staged);

        assertThat(staged.resolve("quarkus-run.jar")).hasContent("run");
        assertThat(Files.getLastModifiedTime(staged.resolve("quarkus-run.jar"))).isEqualTo(time);
        assertThat(Files.getLastModifiedTime(staged.resolve("lib/boot/boot.jar"))).isEqualTo(time);
        assertThat(staged.resolve("app-cds.jsa")).doesNotExist();
        assertThat(staged.resolve("app.aot")).doesNotExist();
        assertThat(staged.resolve("app-scc")).doesNotExist();
    }

    @Test
    void archiveTypeIsTheOneTheBuildCreated(@TempDir Path appDir) throws IOException {
        assertThat(JibProcessor.archiveType(appDir)).isEmpty();
        Files.writeString(appDir.resolve("app.aot"), "archive");
        assertThat(JibProcessor.archiveType(appDir)).contains(JvmStartupOptimizerArchiveType.AOT);
    }

    @Test
    void sccArchiveIsADirectory(@TempDir Path appDir) throws IOException {
        Files.createDirectories(appDir.resolve("app-scc"));
        assertThat(JibProcessor.archiveType(appDir)).contains(JvmStartupOptimizerArchiveType.SCC);
    }
}
