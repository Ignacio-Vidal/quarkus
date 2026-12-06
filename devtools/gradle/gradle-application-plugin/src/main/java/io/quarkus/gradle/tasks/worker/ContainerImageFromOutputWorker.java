package io.quarkus.gradle.tasks.worker;

import java.util.Map;

import org.gradle.api.GradleException;

import io.quarkus.bootstrap.BootstrapException;
import io.quarkus.bootstrap.app.AugmentAction;
import io.quarkus.bootstrap.app.CuratedApplication;

/**
 * Builds the container image from the output of the Quarkus build, without building the application again.
 */
public abstract class ContainerImageFromOutputWorker extends QuarkusWorker<ContainerImageFromOutputWorkerParams> {

    // in the container image extension, which this plugin does not depend on
    private static final String PACKAGE = "io.quarkus.container.image.deployment.";
    private static final String RESULT = "io.quarkus.container.spi.ContainerImageFromOutputResultBuildItem";

    @Override
    public void execute() {
        ContainerImageFromOutputWorkerParams params = getParameters();
        try (CuratedApplication curatedApplication = createAppCreationContext()) {
            AugmentAction action = curatedApplication.createAugmentor(
                    PACKAGE + "ContainerImageFromOutputCustomizerProducer",
                    Map.of("push", params.getPush().get()));
            action.performCustomBuild(PACKAGE + "ContainerImageFromOutputResultHandler",
                    params.getTargetDirectory().get().getAsFile().toPath(), RESULT);
        } catch (BootstrapException e) {
            throw new GradleException("Failed to build the container image: " + e.getMessage(), e);
        }
    }
}
