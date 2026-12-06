package io.quarkus.container.image.deployment;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;

import io.quarkus.builder.BuildChainBuilder;
import io.quarkus.builder.BuildExecutionBuilder;
import io.quarkus.container.spi.ContainerImageFromOutputRequestBuildItem;

/**
 * Turns a custom build into a container image build from the output of an earlier production build.
 */
public class ContainerImageFromOutputCustomizerProducer implements
        Function<Map<String, Object>, Map.Entry<List<Consumer<BuildChainBuilder>>, List<Consumer<BuildExecutionBuilder>>>> {

    public static final String PUSH = "push";

    @Override
    public Map.Entry<List<Consumer<BuildChainBuilder>>, List<Consumer<BuildExecutionBuilder>>> apply(
            Map<String, Object> context) {
        boolean push = Boolean.TRUE.equals(context.get(PUSH));
        return Map.entry(List.of(new ChainCustomizer()), List.of(new ExecutionCustomizer(push)));
    }

    public static class ChainCustomizer implements Consumer<BuildChainBuilder> {
        @Override
        public void accept(BuildChainBuilder builder) {
            builder.addInitial(ContainerImageFromOutputRequestBuildItem.class);
        }
    }

    public static class ExecutionCustomizer implements Consumer<BuildExecutionBuilder> {
        private final boolean push;

        public ExecutionCustomizer(boolean push) {
            this.push = push;
        }

        @Override
        public void accept(BuildExecutionBuilder builder) {
            builder.produce(new ContainerImageFromOutputRequestBuildItem(push));
        }
    }
}
