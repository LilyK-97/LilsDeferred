package dev.lily.lilsdeferred.model;

import dev.lily.lilsdeferred.action.ActionType;

import java.time.Instant;
import java.util.UUID;

public record NewDeferredTask(

        TriggerType triggerType,

        UUID targetUuid,
        String targetName,

        ActionType actionType,
        String payload,

        Instant executeAfter,
        Instant createdAt
) {
}