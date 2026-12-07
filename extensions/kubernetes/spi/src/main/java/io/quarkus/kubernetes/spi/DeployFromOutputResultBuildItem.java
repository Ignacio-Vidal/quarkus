package io.quarkus.kubernetes.spi;

import java.util.Map;

import io.quarkus.builder.item.SimpleBuildItem;

/**
 * The resource that the deployment of an earlier build's manifests created or updated.
 */
public final class DeployFromOutputResultBuildItem extends SimpleBuildItem {

    private final String name;
    private final Map<String, String> labels;

    public DeployFromOutputResultBuildItem(String name, Map<String, String> labels) {
        this.name = name;
        this.labels = labels == null ? Map.of() : Map.copyOf(labels);
    }

    public String getName() {
        return name;
    }

    public Map<String, String> getLabels() {
        return labels;
    }
}
