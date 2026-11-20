package com.neo4jlabs.nams.reasoning;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Tool Call recording input. The triggering message and the touched Entities are REST only: the bridge transport
 * fails the future with {@link com.neo4jlabs.nams.exception.NotSupportedException} when either is given.
 *
 * @param error the tool's error message, or null
 * @param messageId the message that triggered the call, or null
 * @param touchedEntityIds an immutable list of the Entities the call touched, which the service records from its
 *     step and skips when one names no Entity; empty for none
 */
public record NewToolCall(
        String toolName,
        String input,
        String output,
        ToolCallStatus status,
        Duration duration,
        String error,
        UUID messageId,
        List<UUID> touchedEntityIds) {
    public NewToolCall {
        touchedEntityIds = touchedEntityIds == null ? List.of() : List.copyOf(touchedEntityIds);
    }

    public NewToolCall(String toolName, String input, String output, ToolCallStatus status, Duration duration) {
        this(toolName, input, output, status, duration, null);
    }

    public NewToolCall(
            String toolName, String input, String output, ToolCallStatus status, Duration duration, String error) {
        this(toolName, input, output, status, duration, error, null, null);
    }

    private NewToolCall(Builder builder) {
        this(
                builder.toolName,
                builder.input,
                builder.output,
                builder.status,
                builder.duration,
                builder.error,
                builder.messageId,
                builder.touchedEntityIds);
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

    public Optional<UUID> getMessageId() {
        return Optional.ofNullable(messageId);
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
        private UUID messageId;
        private List<UUID> touchedEntityIds;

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
         * Sets the message that triggered the call; null leaves it absent. REST only.
         *
         * @param messageId the message, or null
         * @return this builder
         */
        public Builder messageId(UUID messageId) {
            this.messageId = messageId;
            return this;
        }

        /**
         * Sets the Entities the call touched; null or empty leaves them absent. REST only.
         *
         * @param touchedEntityIds the Entities, or null
         * @return this builder
         */
        public Builder touchedEntityIds(List<UUID> touchedEntityIds) {
            this.touchedEntityIds = touchedEntityIds;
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
