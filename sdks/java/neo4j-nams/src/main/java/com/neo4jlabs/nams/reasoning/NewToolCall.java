package com.neo4jlabs.nams.reasoning;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Tool Call recording input.
 *
 * @param error the tool's error message, or null
 */
public record NewToolCall(
        String toolName, String input, String output, ToolCallStatus status, Duration duration, String error) {
    public NewToolCall(String toolName, String input, String output, ToolCallStatus status, Duration duration) {
        this(toolName, input, output, status, duration, null);
    }

    private NewToolCall(Builder builder) {
        this(builder.toolName, builder.input, builder.output, builder.status, builder.duration, builder.error);
    }

    public Optional<String> getError() {
        return Optional.ofNullable(error);
    }

    public Optional<String> getOutput() {
        return Optional.ofNullable(output);
    }

    public Optional<Duration> getDuration() {
        return Optional.ofNullable(duration);
    }

    /**
     * Starts a builder with the required tool name and input. The status defaults to
     * {@link ToolCallStatus#SUCCESS}. Performs no I/O.
     *
     * @param toolName the name of the tool invoked
     * @param input the opaque string input of the invocation
     * @return a new builder
     */
    public static Builder builder(String toolName, String input) {
        return new Builder(toolName, input);
    }

    /** Builds a {@link NewToolCall}; obtain one from {@link NewToolCall#builder(String, String)}. */
    public static final class Builder {
        private final String toolName;
        private final String input;
        private String output;
        private ToolCallStatus status = ToolCallStatus.SUCCESS;
        private Duration duration;
        private String error;

        private Builder(String toolName, String input) {
            this.toolName = toolName;
            this.input = input;
        }

        /**
         * Sets the opaque string output; null leaves it absent.
         *
         * @param output the output, or null
         * @return this builder
         */
        public Builder output(String output) {
            this.output = output;
            return this;
        }

        /**
         * Sets the completion status.
         *
         * @param status the status
         * @return this builder
         * @throws NullPointerException if the status is null
         */
        public Builder status(ToolCallStatus status) {
            this.status = Objects.requireNonNull(status, "status");
            return this;
        }

        /**
         * Sets how long the call took; null leaves it absent.
         *
         * @param duration the duration, or null
         * @return this builder
         */
        public Builder duration(Duration duration) {
            this.duration = duration;
            return this;
        }

        /**
         * Sets the tool's error message; null leaves it absent.
         *
         * @param error the error message, or null
         * @return this builder
         */
        public Builder error(String error) {
            this.error = error;
            return this;
        }

        /**
         * Creates the {@link NewToolCall} from the values set so far.
         *
         * @return the Tool Call input
         */
        public NewToolCall build() {
            return new NewToolCall(this);
        }
    }
}
