package io.quarkus.gradle.tasks;

import java.io.IOException;

import javax.inject.Inject;

import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

@DisableCachingByDefault(because = "The container image is not a file")
public abstract class ImageBuild extends ImageTask {

    @Inject
    public ImageBuild() {
        super("Perform an image build", false);
    }

    @TaskAction
    public void imageBuild() throws IOException {
        buildImage();
    }
}
