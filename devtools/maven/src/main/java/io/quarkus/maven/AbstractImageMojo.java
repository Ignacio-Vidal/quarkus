package io.quarkus.maven;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.Parameter;

import io.quarkus.bootstrap.app.AugmentAction;
import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.maven.dependency.Dependency;
import io.quarkus.runtime.LaunchMode;

/**
 * Base class for Image related mojos.
 */
public class AbstractImageMojo extends BuildMojo {

    // in the container image extension, which this plugin does not depend on
    private static final String FROM_OUTPUT_PACKAGE = "io.quarkus.container.image.deployment.";
    private static final String FROM_OUTPUT_RESULT = "io.quarkus.container.spi.ContainerImageFromOutputResultBuildItem";

    @Parameter(property = "quarkus.container-image.builder")
    String builderName;

    @Parameter(property = "quarkus.container-image.dry-run")
    boolean dryRun;

    public ImageBuilder getBuilder() {
        return ImageBuilder.getBuilder(builderName, mavenProject()).orElse(ImageBuilder.docker);
    }

    @Override
    protected boolean beforeExecute() throws MojoExecutionException {
        systemProperties.put("quarkus.container-image.builder", getBuilder().name());
        return super.beforeExecute();
    }

    @Override
    protected void doExecute() throws MojoExecutionException {
        if (dryRun) {
            getLog().info("Container image configuration:");
            systemProperties.entrySet().stream()
                    .filter(e -> e.getKey().contains("quarkus.container-image"))
                    .forEach(e -> getLog().info(" - " + e.getKey() + ": " + e.getValue()));
        } else {
            super.doExecute();
        }
    }

    /**
     * Builds the image from the application this session already built, or builds both when it has not.
     */
    @Override
    protected void build(CuratedApplication curatedApplication) throws Exception {
        if (!Boolean.TRUE.equals(mavenProject().getContextValue(APPLICATION_BUILT))) {
            super.build(curatedApplication);
            return;
        }
        getLog().info("Building the container image from the application built in " + buildDirectory);
        AugmentAction action = curatedApplication.createAugmentor(
                FROM_OUTPUT_PACKAGE + "ContainerImageFromOutputCustomizerProducer", Map.of("push", push()));
        action.performCustomBuild(FROM_OUTPUT_PACKAGE + "ContainerImageFromOutputResultHandler",
                buildDirectory.toPath(), FROM_OUTPUT_RESULT);
    }

    protected boolean push() {
        return false;
    }

    @Override
    protected List<Dependency> forcedDependencies(LaunchMode mode) {
        List<Dependency> dependencies = new ArrayList<>();
        getBuilder().getExtensionArtifact(mavenProject()).ifPresent(dependencies::add);
        return dependencies;
    }
}
