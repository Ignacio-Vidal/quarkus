package io.quarkus.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;

/**
 * The {@code deploy} task deploys the output of {@code quarkusBuild}, rather than building the application again.
 */
public class DeployFromBuildOutputTest extends QuarkusGradleWrapperTestBase {

    private static final Pattern CREATED_IMAGE = Pattern.compile("Created container image (\\S+)");

    @Test
    public void deployUsesTheOutputOfQuarkusBuild() throws Exception {
        File projectDir = getProjectDir("deploy-from-build-output");

        // no cluster listens there, so the deployment fails after the image is built from the output
        BuildResult result = runGradleWrapper(true, projectDir, "clean", "deploy", "--info",
                "-Dquarkus.kubernetes-client.api-server-url=http://localhost:12345");
        try {
            assertThat(BuildResult.isSuccessful(result.getTasks().get(":quarkusBuild"))).isTrue();
            assertThat(result.getOutput()).contains("Deploying the application built in")
                    .contains("KubernetesDeployer#deployFromOutput");
            assertThat(projectDir.toPath().resolve("build/kubernetes/kubernetes.yml")).exists();
        } finally {
            Matcher image = CREATED_IMAGE.matcher(result.getOutput());
            if (image.find()) {
                new ProcessBuilder("docker", "rmi", "-f", image.group(1)).start().waitFor(30, TimeUnit.SECONDS);
            }
        }
    }
}
