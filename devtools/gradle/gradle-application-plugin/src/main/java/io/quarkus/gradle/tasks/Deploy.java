package io.quarkus.gradle.tasks;

import static io.quarkus.gradle.tasks.ImageCheckRequirementsTask.QUARKUS_CONTAINER_IMAGE_BUILDER;
import static io.quarkus.gradle.tasks.QuarkusBuild.QUARKUS_IGNORE_LEGACY_DEPLOY_BUILD;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import javax.inject.Inject;

import org.gradle.api.GradleException;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.provider.ProviderFactory;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.options.Option;
import org.gradle.util.GradleVersion;
import org.gradle.work.DisableCachingByDefault;
import org.gradle.workers.WorkQueue;

import io.quarkus.bootstrap.BootstrapException;
import io.quarkus.bootstrap.app.AugmentAction;
import io.quarkus.bootstrap.app.CuratedApplication;
import io.quarkus.bootstrap.app.QuarkusBootstrap;
import io.quarkus.bootstrap.model.ApplicationModel;
import io.quarkus.deployment.cmd.DeployCommandActionResultBuildItem;
import io.quarkus.deployment.cmd.DeployCommandDeclarationHandler;
import io.quarkus.deployment.cmd.DeployCommandDeclarationResultBuildItem;
import io.quarkus.deployment.cmd.DeployCommandHandler;
import io.quarkus.deployment.util.DeploymentUtil;
import io.quarkus.gradle.tasks.worker.ContainerImageFromOutputWorker;
import io.quarkus.maven.dependency.ArtifactCoords;

@DisableCachingByDefault(because = "Not cacheable")
public abstract class Deploy extends QuarkusBuildTask {

    public enum Deployer {

        kubernetes("quarkus-kubernetes", "quarkus-container-image-docker", "quarkus-container-image-jib",
                "quarkus-container-image-buildpack"),
        minikube("quarkus-minikube", "quarkus-container-image-docker", "quarkus-container-image-jib",
                "quarkus-container-image-buildpack"),
        kind("quarkus-kind", "quarkus-container-image-docker", "quarkus-container-image-jib",
                "quarkus-container-image-buildpack"),
        knative("quarkus-kubernetes", "quarkus-container-image-docker", "quarkus-container-image-jib",
                "quarkus-container-image-buildpack"),
        openshift("quarkus-openshift");

        private final String extension;
        private final String[] requiresOneOf;

        Deployer(String extension, String... requiresOneOf) {
            this.extension = extension;
            this.requiresOneOf = requiresOneOf;
        }

        public String getExtension() {
            return extension;
        }

        public String[] getRequiresOneOf() {
            return requiresOneOf;
        }
    }

    @Input
    Optional<String> deployer = Optional.empty();
    boolean imageBuild = false;
    Optional<String> imageBuilder = Optional.empty();

    public Optional<String> getDeployer() {
        return deployer;
    }

    @Option(option = "deployer", description = "The deployer to use")
    public void setDeployer(String deployer) {
        this.deployer = Optional.ofNullable(deployer);
    }

    @Option(option = "image-build", description = "Perform an image build before deployment")
    public void setImageBuild(boolean imageBuild) {
        this.imageBuild = imageBuild;
    }

    @Option(option = "image-builder", description = "Perform an image build using the selected builder before deployment")
    public void setImageBuilder(String imageBuilder) {
        this.imageBuilder = Optional.ofNullable(imageBuilder);
        this.imageBuild = true;
    }

    @Inject
    public Deploy() {
        super("Deploy", false);
    }

    /**
     * Whether a dependency of the application is the OpenShift extension, which builds its image in the cluster.
     */
    @Internal
    public abstract Property<Boolean> getDependsOnOpenshift();

    /**
     * Whether a dependency of the application is the Kubernetes extension, which a deployment from the output needs.
     */
    @Internal
    public abstract Property<Boolean> getDependsOnKubernetes();

    /**
     * Whether the deployment uses the output of {@code quarkusBuild}; otherwise {@code quarkusBuild} deploys.
     */
    public Provider<Boolean> fromBuildOutput() {
        // otherwise the deployment fails before quarkusBuild runs, or a deploy target takes over
        Provider<Boolean> canDeploy = getDependsOnKubernetes().zip(
                getProviderFactory().systemProperty("quarkus.deploy.target").map(target -> false).orElse(true),
                (kubernetes, noTarget) -> kubernetes && noTarget);
        return hasImageOutput().zip(openshift(), (fromOutput, isOpenshift) -> fromOutput && !isOpenshift)
                .zip(canDeploy, (fromOutput, deployable) -> fromOutput && deployable);
    }

    /**
     * Whether {@code quarkusBuild} runs after the deployment: OpenShift deploys from it, and a failed check disables it.
     */
    public Provider<Boolean> finalizedByQuarkusBuild() {
        return hasImageOutput().zip(fromBuildOutput(), (output, fromOutput) -> output && !fromOutput);
    }

    /**
     * Whether the build has an output that an image can be built from: a jar or a native executable.
     */
    private Provider<Boolean> hasImageOutput() {
        // native sources have no executable to build an image from
        Provider<Boolean> nativeExecutable = getNativeEnabled().zip(getNativeSourcesOnly(),
                (nativeEnabled, sourcesOnly) -> nativeEnabled && !sourcesOnly);
        return nativeExecutable.zip(getJarEnabled(), (nativeImage, jarEnabled) -> nativeImage || jarEnabled);
    }

    private Provider<Boolean> openshift() {
        return getDependsOnOpenshift()
                .map(dependency -> dependency || deployer.map(Deployer.openshift.name()::equals).orElse(false));
    }

    private void deployFromBuildOutput(ApplicationModel appModel, Deployer deployer) {
        if (deployer == Deployer.openshift) {
            abort(String.format("Task: %s can't deploy the output of quarkusBuild to OpenShift. Aborting.", getName()));
        }
        Map<String, String> forced = forcedProperties();
        forced.put("quarkus." + deployer.name() + ".deploy", "true");
        imageBuilder.ifPresent(b -> forced.put(QUARKUS_CONTAINER_IMAGE_BUILDER, b));
        Map<String, String> quarkusProperties = effectiveProvider().buildEffectiveConfiguration(appModel, forced)
                .getQuarkusValues();
        getLogger().info("Deploying the application built in {}", gradleBuildDir());

        WorkQueue workQueue = workQueue(quarkusProperties, getExtensionView().getBuildForkOptions().get());
        workQueue.submit(ContainerImageFromOutputWorker.class, params -> {
            params.getBuildSystemProperties().putAll(buildSystemProperties(appModel.getAppArtifact(), quarkusProperties));
            params.getForkedSystemProperties().putAll(quarkusProperties);
            params.getProcessIsolated().set(isWorkerProcessIsolated());
            params.getBaseName().set(getExtensionView().getFinalName());
            params.getTargetDirectory().set(gradleBuildDir().toFile());
            params.getAppModel().set(appModel);
            params.getGradleVersion().set(GradleVersion.current().getVersion());
            params.getPush().set(false);
            params.getDeploy().set(true);
        });
        workQueue.await();
    }

    @Inject
    protected abstract ProviderFactory getProviderFactory();

    @TaskAction
    public void checkRequiredExtensions() {
        ApplicationModel appModel = resolveAppModelForBuild();
        Properties sysProps = new Properties();
        sysProps.putAll(effectiveProvider().buildEffectiveConfiguration(appModel, Map.of()).getQuarkusValues());
        try (CuratedApplication curatedApplication = QuarkusBootstrap.builder()
                .setBaseClassLoader(getClass().getClassLoader())
                .setExistingModel(appModel)
                .setTargetDirectory(buildDir.toPath())
                .setBaseName(getExtensionView().getFinalName().get())
                .setBuildSystemProperties(sysProps)
                .setAppArtifact(appModel.getAppArtifact())
                .setLocalProjectDiscovery(false)
                .setIsolateDeployment(true)
                .build().bootstrap()) {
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
                if (!hasImageOutput().get()) {
                    // as the build fails when it deploys, also when its output is up to date or comes from the cache
                    throw new GradleException(getNativeSourcesOnly().get()
                            ? "The Container Image extensions are incompatible with the 'native-sources' package type."
                            : "The build has neither a jar nor a native executable to build a container image from.");
                }
                // Currently forcedDependencies() is not implemented for gradle.
                // So, let's give users a meaningful warning message.
                Deployer deployer = getDeployerFromDependencies(appModel);
                extension().forcedPropertiesProperty().convention(
                        getProviderFactory().provider(() -> {
                            Map<String, String> props = new HashMap<>();
                            props.put("quarkus." + deployer.name() + ".deploy", "true");
                            props.put("quarkus.container-image.build", String.valueOf(imageBuilder.isPresent() || imageBuild));
                            imageBuilder.ifPresent(b -> props.put("quarkus.container-image.builder", b));
                            return props;
                        }));
                String requiredDeployerExtension = deployer.getExtension();
                Optional<String> requiredContainerImageExtension = requiredContainerImageExtension(appModel);

                List<String> projectDependencies = appModel.getDependencies().stream()
                        .map(ArtifactCoords::getArtifactId)
                        .toList();

                if (!projectDependencies.contains(requiredDeployerExtension)) {
                    abort(String.format("Task: %s requires extensions: %s\n" +
                            "To add the extensions to the project you can run the following command:\n" +
                            "\tgradle addExtension --extensions=%s",
                            getName(), requiredDeployerExtension,
                            requiredDeployerExtension));
                } else if (!requiredContainerImageExtension.map(b -> projectDependencies.stream().anyMatch(d -> d.equals(b)))
                        .orElse(true)) {
                    abort(String.format(
                            "Task: %s using: %s is explicitly configured with missing container image builder extension: %s. Aborting.",
                            getName(), deployer.name(), requiredContainerImageExtension.get()));
                } else if (imageBuild && deployer.getRequiresOneOf().length > 0) {
                    List<String> unsatisfied = Arrays.stream(deployer.requiresOneOf)
                            .filter(r -> !projectDependencies.stream().anyMatch(d -> d.equals(r)))
                            .collect(Collectors.toList());
                    if (unsatisfied.size() == deployer.getRequiresOneOf().length) {
                        abort(String.format(
                                "Task: %s using: %s requires one of the following container image extensions: %s. Aborting.",
                                getName(),
                                deployer.name(), unsatisfied.stream().collect(Collectors.joining(", ", "[", "]"))));
                    }
                }
                if (fromBuildOutput().get()) {
                    deployFromBuildOutput(appModel, deployer);
                }
                return;
            } else if (targets.size() > 1 && target == null) {
                abort(
                        "Too many installed extensions support quarkus:deploy.  You must choose one by setting quarkus.deploy.target."
                                + " Extensions: " + targets.stream().collect(Collectors.joining(" ")));
            } else if (target != null && !targets.contains(target)) {
                abort(
                        "Unknown quarkus.deploy.target: " + target + " Extensions: "
                                + targets.stream().collect(Collectors.joining(" ")));
            } else {
                extension().forcedPropertiesProperty().convention(
                        getProviderFactory().provider(() -> {
                            Map<String, String> props = new HashMap<>();
                            props.put(QUARKUS_IGNORE_LEGACY_DEPLOY_BUILD, "true");
                            return props;
                        }));
                if (target == null) {
                    target = targets.get(0);
                }
                AugmentAction deployAction = curatedApplication.createAugmentor();
                getLogger().info("Deploy target: " + target);
                System.setProperty("quarkus.deploy.target", target);

                deployAction.performCustomBuild(DeployCommandHandler.class.getName(), new Consumer<Boolean>() {
                    @Override
                    public void accept(Boolean success) {
                    }
                }, DeployCommandActionResultBuildItem.class.getName());
            }
        } catch (BootstrapException ex) {
            abort("Failed to run deploy", ex);
        }
    }

    public Deployer getDeployerFromDependencies(ApplicationModel appModel) {
        return getDeployerFromDependencies(appModel, Deployer.kubernetes);
    }

    public Deployer getDeployerFromDependencies(ApplicationModel appModel, Deployer defaultDeployer) {
        return deployer
                .or(DeploymentUtil::getEnabledDeployer)
                .or(() -> getProjectDeployers(appModel).stream().findFirst())
                .map(Deployer::valueOf)
                .orElse(defaultDeployer);
    }

    public Optional<String> requiredContainerImageExtension(ApplicationModel appModel) {
        return imageBuilder.map(b -> "quarkus-container-image-" + b)
                .or(() -> imageBuild ? Arrays.stream(getDeployerFromDependencies(appModel).requiresOneOf).findFirst()
                        : Optional.empty());
    }

    private Set<String> getProjectDeployers(ApplicationModel appModel) {
        return appModel.getRuntimeDependencies().stream()
                .map(ArtifactCoords::getArtifactId)
                .filter(d -> Arrays.stream(Deployer.values()).map(Deployer::getExtension).anyMatch(d::equals))
                .map(d -> d.replaceAll("^quarkus\\-", ""))
                .collect(Collectors.toSet());
    }

}
