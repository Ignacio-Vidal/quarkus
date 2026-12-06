package io.quarkus.gradle.tasks;

import static io.quarkus.gradle.tasks.ImageCheckRequirementsTask.QUARKUS_CONTAINER_IMAGE_BUILD;
import static io.quarkus.gradle.tasks.ImageCheckRequirementsTask.QUARKUS_CONTAINER_IMAGE_BUILDER;
import static io.quarkus.gradle.tasks.ImageCheckRequirementsTask.QUARKUS_CONTAINER_IMAGE_PUSH;

import java.io.IOException;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;

import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.util.GradleVersion;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.workers.WorkQueue;

import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.gradle.tasks.worker.ContainerImageFromOutputWorker;

/**
 * Builds the container image from the output of {@code quarkusBuild}, so that the application is built once, and
 * that output can come from the build cache.
 */
@DisableCachingByDefault(because = "The container image is not a file")
public abstract class ImageTask extends QuarkusBuildTask {

    private final boolean push;

    ImageTask(String description, boolean push) {
        super(description, true);
        this.push = push;
    }

    @InputFile
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract RegularFileProperty getBuilderName();

    /**
     * Whether the image is built from the output of {@code quarkusBuild}; otherwise {@code quarkusBuild} builds it.
     */
    public Provider<Boolean> fromBuildOutput() {
        // native sources have no executable to build an image from
        Provider<Boolean> nativeExecutable = getNativeEnabled().zip(getNativeSourcesOnly(),
                (nativeEnabled, sourcesOnly) -> nativeEnabled && !sourcesOnly);
        return nativeExecutable.zip(getJarEnabled(), (nativeImage, jarEnabled) -> nativeImage || jarEnabled);
    }

    void buildImage() throws IOException {
        if (!fromBuildOutput().get()) {
            // quarkusBuild runs after this task and builds the image along with the application
            Map<String, String> forced = getAdditionalForcedProperties().get().getProperties();
            forced.put(QUARKUS_CONTAINER_IMAGE_BUILD, "true");
            if (push) {
                forced.put(QUARKUS_CONTAINER_IMAGE_PUSH, "true");
            } else {
                forced.put(QUARKUS_CONTAINER_IMAGE_BUILDER, Files.readString(getBuilderName().get().getAsFile().toPath()));
            }
            return;
        }
        Map<String, String> forced = new HashMap<>(getAdditionalForcedProperties().get().getProperties());
        forced.put(QUARKUS_CONTAINER_IMAGE_BUILDER, Files.readString(getBuilderName().get().getAsFile().toPath()));

        ApplicationModel appModel = resolveAppModelForBuild();
        Map<String, String> quarkusProperties = effectiveProvider().buildEffectiveConfiguration(appModel, forced)
                .getQuarkusValues();

        WorkQueue workQueue = workQueue(quarkusProperties, getExtensionView().getBuildForkOptions().get());
        workQueue.submit(ContainerImageFromOutputWorker.class, params -> {
            params.getBuildSystemProperties().putAll(buildSystemProperties(appModel.getAppArtifact(), quarkusProperties));
            params.getForkedSystemProperties().putAll(quarkusProperties);
            params.getProcessIsolated().set(isWorkerProcessIsolated());
            params.getBaseName().set(getExtensionView().getFinalName());
            params.getTargetDirectory().set(gradleBuildDir().toFile());
            params.getAppModel().set(appModel);
            params.getGradleVersion().set(GradleVersion.current().getVersion());
            params.getPush().set(push);
        });
        workQueue.await();
    }
}
