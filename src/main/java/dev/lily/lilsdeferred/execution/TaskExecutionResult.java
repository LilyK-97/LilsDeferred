package dev.lily.lilsdeferred.execution;

public record TaskExecutionResult(boolean successful, String error) {

    public static TaskExecutionResult success() {
        return new TaskExecutionResult(true, null);
    }

    public static TaskExecutionResult failure(String error) {
        return new TaskExecutionResult(false, error);
    }
}