package io.quarkus.container.spi;

import io.quarkus.builder.item.SimpleBuildItem;

/**
 * Requests a container image built from the output of an earlier production build, without building the application
 * again.
 */
public final class ContainerImageFromOutputRequestBuildItem extends SimpleBuildItem {

    private final boolean push;

    public ContainerImageFromOutputRequestBuildItem(boolean push) {
        this.push = push;
    }

    public boolean isPush() {
        return push;
    }
}
