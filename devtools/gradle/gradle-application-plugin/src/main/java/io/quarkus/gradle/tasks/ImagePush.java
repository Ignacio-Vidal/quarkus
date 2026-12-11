package io.quarkus.gradle.tasks;

import java.io.IOException;

import javax.inject.Inject;

import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

@DisableCachingByDefault(because = "The container image is not a file")
public abstract class ImagePush extends ImageTask {

    @Inject
    public ImagePush() {
        super("Perform an image push", true);
    }

    @TaskAction
    public void imagePush() throws IOException {
        buildImage();
    }
}
