package io.quarkus.kubernetes.spi;

import io.quarkus.builder.item.SimpleBuildItem;

/**
 * Requests the deployment of the manifests an earlier build of the application wrote, without building it again.
 */
public final class DeployFromOutputRequestBuildItem extends SimpleBuildItem {
}
