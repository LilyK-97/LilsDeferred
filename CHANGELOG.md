# Changelog

All notable changes to LilsDeferred will be documented in this file.

The project follows Semantic Versioning.

---

## [1.0.0] - 2026-08-08

### Added

- Persistent scheduled console commands.
- Next-login player actions.
- SQLite persistence using WAL mode.
- Dedicated asynchronous database executor.
- Numbered database schema migrations.
- In-memory priority queue for scheduled actions.
- Automatic scheduled-task retries.
- Manual task retry and cancellation.
- Interrupted-task crash recovery.
- Persistent task execution history.
- Automatic configurable history retention.
- Paginated task listings.
- Interactive MiniMessage task inspection.
- Runtime configuration and message reload support.
- Granular command permissions.

### Performance

- No recurring SQLite polling for scheduled tasks.
- Scheduled actions are maintained in an in-memory priority queue.
- Database work is performed away from Paper's main thread.
- Indexed queries for scheduled tasks, player actions, history cleanup, and task listings.
- Configurable task-processing limits protect against large overdue backlogs.