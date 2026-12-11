package io.quarkus.container.image.deployment.util;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.deployment.pkg.builditem.NativeImageBuildItem;

class NativeBinaryUtilTest {

    @Test
    void nativeExecutableOfTheOutput(@TempDir Path dir) throws IOException {
        Path runner = Files.write(dir.resolve("app-runner"), new byte[] { 0x7f, 'E', 'L', 'F' });

        NativeImageBuildItem nativeImage = NativeBinaryUtil.nativeImageFromOutput(runner);

        assertThat(nativeImage.getPath()).isEqualTo(runner);
        assertThat(nativeImage.isReused()).isTrue();
        assertThat(NativeBinaryUtil.nativeIsLinuxBinary(nativeImage)).isTrue();
    }

    @Test
    void outputWithoutNativeExecutable(@TempDir Path dir) {
        assertThatThrownBy(() -> NativeBinaryUtil.nativeImageFromOutput(dir.resolve("app-runner")))
                .hasMessageContaining("does not exist");
    }
}
