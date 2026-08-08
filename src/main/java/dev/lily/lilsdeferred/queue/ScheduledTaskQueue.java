package dev.lily.lilsdeferred.queue;

import dev.lily.lilsdeferred.model.DeferredTask;
import dev.lily.lilsdeferred.model.TaskStatus;
import dev.lily.lilsdeferred.model.TriggerType;

import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;

public final class ScheduledTaskQueue {

    private static final Comparator<DeferredTask> TASK_ORDER =
            Comparator
                    .comparing(DeferredTask::executeAfter)
                    .thenComparingLong(DeferredTask::id);

    private final PriorityQueue<DeferredTask> queue = new PriorityQueue<>(TASK_ORDER);

    private final Map<Long, DeferredTask> activeTasks = new HashMap<>();

    public synchronized void load(Collection<DeferredTask> tasks) {

        clear();

        for (DeferredTask task : tasks) add(task);
    }

    public synchronized void add(DeferredTask task) {

        validateScheduledTask(task);

        activeTasks.put(task.id(), task);

        queue.add(task);
    }

    public synchronized boolean remove(long taskId) {

        return activeTasks.remove(taskId) != null;
    }

    public synchronized Optional<DeferredTask> peek() {

        discardStaleEntries();

        return Optional.ofNullable(queue.peek());
    }

    public synchronized Optional<DeferredTask> pollDue(Instant now) {

        while (true) {

            discardStaleEntries();

            DeferredTask task = queue.peek();

            if (task == null) return Optional.empty();

            if (task.executeAfter().isAfter(now)) return Optional.empty();

            queue.poll();

            DeferredTask current = activeTasks.get(task.id());

            if (current != task) continue;

            activeTasks.remove(task.id());

            return Optional.of(task);
        }
    }

    public synchronized int size() {
        return activeTasks.size();
    }

    public synchronized boolean isEmpty() {
        return activeTasks.isEmpty();
    }

    public synchronized void clear() {

        queue.clear();
        activeTasks.clear();
    }

    private void discardStaleEntries() {

        while (!queue.isEmpty()) {

            DeferredTask queued = queue.peek();

            DeferredTask current = activeTasks.get(queued.id());

            if (current == queued) return;

            queue.poll();
        }
    }

    private void validateScheduledTask(DeferredTask task) {

        if (task.triggerType() != TriggerType.SCHEDULED) throw new IllegalArgumentException("Only SCHEDULED tasks may be added to the scheduled queue.");

        if (task.status() != TaskStatus.PENDING) throw new IllegalArgumentException("Only PENDING tasks may be added to the scheduled queue.");

        if (task.executeAfter() == null) throw new IllegalArgumentException("Scheduled tasks must have an execution time.");
    }
}