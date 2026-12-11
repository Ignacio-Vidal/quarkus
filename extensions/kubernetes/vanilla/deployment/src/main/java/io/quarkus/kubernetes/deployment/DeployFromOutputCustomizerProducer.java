package io.quarkus.kubernetes.deployment;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildExecutionBuilder;
import io.quarkus.kubernetes.spi.DeployFromOutputRequestBuildItem;

/**
 * Turns a custom build into a deployment of the output of an earlier production build: its image, then its manifests.
 */
public class DeployFromOutputCustomizerProducer implements
        Function<Map<String, Object>, Map.Entry<List<Consumer<BuildChainBuilder>>, List<Consumer<BuildExecutionBuilder>>>> {

    @Override
    public Map.Entry<List<Consumer<BuildChainBuilder>>, List<Consumer<BuildExecutionBuilder>>> apply(
            Map<String, Object> context) {
        return Map.entry(List.of(new ChainCustomizer()), List.of(new ExecutionCustomizer()));
    }

    public static class ChainCustomizer implements Consumer<BuildChainBuilder> {
        @Override
        public void accept(BuildChainBuilder builder) {
            builder.addInitial(DeployFromOutputRequestBuildItem.class);
        }
    }

    public static class ExecutionCustomizer implements Consumer<BuildExecutionBuilder> {
        @Override
        public void accept(BuildExecutionBuilder builder) {
            builder.produce(new DeployFromOutputRequestBuildItem());
        }
    }
}
