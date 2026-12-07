package io.quarkus.kubernetes.deployment;

import java.nio.file.Path;
import java.util.function.BiConsumer;

import io.quarkus.builder.BuildResult;
import io.quarkus.container.image.deployment.ContainerImageFromOutputResultHandler;
import io.quarkus.container.spi.ContainerImageFromOutputResultBuildItem;
import io.quarkus.kubernetes.spi.DeployFromOutputResultBuildItem;

/**
 * Records the image a deployment from an earlier build's output used, as an image build from that output does.
 */
public class DeployFromOutputResultHandler implements BiConsumer<Object, BuildResult> {

    @Override
    public void accept(Object outputDirectory, BuildResult result) {
        result.consume(DeployFromOutputResultBuildItem.class);
        ContainerImageFromOutputResultBuildItem image = ContainerImageFromOutputResultHandler.single(result);
        ContainerImageFromOutputResultHandler.write((Path) outputDirectory, image.getType(), image.getMetadata());
    }
}
