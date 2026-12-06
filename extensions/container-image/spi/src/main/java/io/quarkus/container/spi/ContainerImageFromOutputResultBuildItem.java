package io.quarkus.container.spi;

import java.util.Map;

import io.quarkus.builder.item.MultiBuildItem;

/**
 * The container image built for a {@link ContainerImageFromOutputRequestBuildItem}, with the metadata integration tests read.
 * Multi, so that two container image extensions fail on the usual check rather than on the build chain.
 */
public final class ContainerImageFromOutputResultBuildItem extends MultiBuildItem {

    private final String type;
    private final Map<String, String> metadata;

    public ContainerImageFromOutputResultBuildItem(String type, Map<String, String> metadata) {
        this.type = type;
        this.metadata = Map.copyOf(metadata);
    }

    public String getType() {
        return type;
    }

    public Map<String, String> getMetadata() {
        return metadata;
    }
}
