package io.quarkus.maven;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import org.apache.maven.plugin.MojoExecutionException;
import org.apache.maven.plugins.annotations.LifecyclePhase;
import org.apache.maven.plugins.annotations.Mojo;
import org.apache.maven.plugins.annotations.ResolutionScope;

import io.quarkus.bootstrap.app.AugmentAction;
import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.deployment.cmd.DeployCommandActionResultBuildItem;
import io.quarkus.deployment.cmd.DeployCommandDeclarationHandler;
import io.quarkus.deployment.cmd.DeployCommandDeclarationResultBuildItem;
import io.quarkus.deployment.cmd.DeployCommandHandler;

@Mojo(name = "deploy", defaultPhase = LifecyclePhase.PACKAGE, requiresDependencyResolution = ResolutionScope.COMPILE_PLUS_RUNTIME, threadSafe = true)
public class DeployMojo extends AbstractDeploymentMojo {

    private static final String DEPLOY_PACKAGE = "io.quarkus.kubernetes.deployment.";

    @Override
    protected boolean beforeExecute() throws MojoExecutionException {
        return super.beforeExecute();
    }

    @Override
    protected void doExecute() throws MojoExecutionException {
        try (CuratedApplication curatedApplication = bootstrapApplication()) {
            // get list of extensions that support quarkus:deploy
            AtomicReference<List<String>> tooMany = new AtomicReference<>();
            AugmentAction action = curatedApplication.createAugmentor();
            action.performCustomBuild(DeployCommandDeclarationHandler.class.getName(), new Consumer<List<String>>() {
                @Override
                public void accept(List<String> strings) {
                    tooMany.set(strings);
                }
            }, DeployCommandDeclarationResultBuildItem.class.getName());
            String target = System.getProperty("quarkus.deploy.target");
            List<String> targets = tooMany.get();
            if (targets.isEmpty() && target == null) {
                // weave in kubernetes as we have no deploy support from others
                systemProperties = new HashMap<>(systemProperties);
                boolean shouldBuildImage = imageBuild || imageBuilder != null && !imageBuilder.isEmpty();
                systemProperties.put("quarkus." + getDeployer().name() + ".deploy", "true");
                systemProperties.put("quarkus.container-image.build", String.valueOf(shouldBuildImage));
                super.doExecute();
            } else if (targets.size() > 1 && target == null) {
                getLog().error(
                        "Too many installed extensions support quarkus:deploy. You must choose one by setting quarkus.deploy.target.");
                getLog().error("Extensions: " + targets.stream().collect(Collectors.joining(" ")));
            } else if (target != null && !targets.contains(target)) {
                getLog().error(
                        "Unknown quarkus.deploy.target: " + target);
                getLog().error("Extensions: " + targets.stream().collect(Collectors.joining(" ")));
            } else {
                forceDependencies = false;
                if (target == null) {
                    target = targets.get(0);
                }
                AugmentAction deployAction = curatedApplication.createAugmentor();
                getLog().info("Deploy target: " + target);
                System.setProperty("quarkus.deploy.target", target);

                deployAction.performCustomBuild(DeployCommandHandler.class.getName(), new Consumer<Boolean>() {
                    @Override
                    public void accept(Boolean success) {
                    }
                }, DeployCommandActionResultBuildItem.class.getName());
            }
        } finally {

        }
    }

    /**
     * Deploys the application this session already built, or builds and deploys it when that output can't be used.
     */
    @Override
    protected void build(CuratedApplication curatedApplication) throws Exception {
        if (!deployFromBuildOutput()) {
            super.build(curatedApplication);
            return;
        }
        getLog().info("Deploying the application built in " + buildDirectory);
        AugmentAction action = curatedApplication.createAugmentor(
                DEPLOY_PACKAGE + "DeployFromOutputCustomizerProducer", Map.of());
        action.performCustomBuild(DEPLOY_PACKAGE + "DeployFromOutputResultHandler", buildDirectory.toPath(),
                "io.quarkus.kubernetes.spi.DeployFromOutputResultBuildItem",
                AbstractImageMojo.FROM_OUTPUT_RESULT);
    }

    /**
     * Whether the output this session built has the manifests and image builder of the deployment.
     */
    private boolean deployFromBuildOutput() {
        if (!Boolean.TRUE.equals(mavenProject().getContextValue(APPLICATION_BUILT))) {
            return false;
        }
        Deployer deployer = getDeployer();
        // OpenShift builds its image in the cluster, from the full build
        if (deployer == Deployer.openshift) {
            return false;
        }
        // a deployer or image builder that the deployment adds was not part of that build
        boolean hasDeployer = mavenProject().getDependencies().stream()
                .anyMatch(d -> deployer.getExtension().equals(d.getArtifactId()));
        Set<String> builders = ImageBuilder.getProjectBuilder(mavenProject());
        boolean hasBuilder = imageBuilder == null || imageBuilder.isEmpty() ? !builders.isEmpty()
                : builders.contains(imageBuilder);
        return hasDeployer && hasBuilder;
    }
}
