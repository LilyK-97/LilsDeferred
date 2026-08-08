package dev.lily.lilsdeferred.model;

import dev.lily.lilsdeferred.action.ActionType;

import java.time.Instant;
import java.util.UUID;

public record DeferredTask(

        long id,

        TriggerType triggerType,
        TaskStatus status,

        UUID targetUuid,
        String targetName,

        ActionType actionType,
        String payload,

        Instant executeAfter,

        Instant createdAt,
        Instant startedAt,
        Instant completedAt,

        int attempts,
        String lastError
) {
}