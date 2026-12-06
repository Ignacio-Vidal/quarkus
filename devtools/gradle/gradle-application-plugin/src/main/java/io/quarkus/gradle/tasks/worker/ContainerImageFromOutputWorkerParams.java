package io.quarkus.gradle.tasks.worker;

import org.gradle.api.provider.Property;

public interface ContainerImageFromOutputWorkerParams extends QuarkusParams {

    Property<Boolean> getPush();
}
