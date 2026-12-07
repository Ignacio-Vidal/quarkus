package io.quarkus.gradle.tasks.worker;

import org.gradle.api.provider.Property;

public interface ContainerImageFromOutputWorkerParams extends QuarkusParams {

    Property<Boolean> getPush();

    /**
     * Whether the image is deployed along with the manifests of the build, which then decides the push.
     */
    Property<Boolean> getDeploy();
}
