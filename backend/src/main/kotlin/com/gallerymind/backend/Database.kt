package com.gallerymind.backend

import java.io.File
import java.sql.Connection
import java.sql.DriverManager
import java.sql.Types

/**
 * Parameterized SQLite JDBC store for GalleryMind AI backend sync.
 * Thread-safe via synchronized access on connection operations.
 */
class BackendDatabase(private val dbPath: String) : AutoCloseable {
    private val connection: Connection

    init {
        if (dbPath != ":memory:") {
            File(dbPath).parentFile?.mkdirs()
        }
        connection = DriverManager.getConnection("jdbc:sqlite:$dbPath")
        connection.createStatement().use { stmt ->
            stmt.execute("PRAGMA foreign_keys = ON;")
            stmt.execute("PRAGMA journal_mode = WAL;")
        }
        initSchema()
    }

    private fun initSchema() = synchronized(this) {
        connection.createStatement().use { stmt ->
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS devices (
                    device_id TEXT PRIMARY KEY,
                    display_name TEXT NOT NULL DEFAULT '',
                    role TEXT NOT NULL DEFAULT 'Student',
                    created_at INTEGER NOT NULL,
                    last_seen_at INTEGER NOT NULL
                )
                """.trimIndent()
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS tasks (
                    id INTEGER NOT NULL,
                    device_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    category TEXT NOT NULL DEFAULT 'Education',
                    priority TEXT NOT NULL DEFAULT 'Medium',
                    due_date_millis INTEGER,
                    has_time INTEGER NOT NULL DEFAULT 1,
                    is_completed INTEGER NOT NULL DEFAULT 0,
                    is_pinned INTEGER NOT NULL DEFAULT 0,
                    reminder_label TEXT NOT NULL DEFAULT 'None',
                    notes TEXT NOT NULL DEFAULT '',
                    is_deleted INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (device_id, id),
                    FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            stmt.execute(
                """
                CREATE TABLE IF NOT EXISTS events (
                    id INTEGER NOT NULL,
                    device_id TEXT NOT NULL,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    category TEXT NOT NULL DEFAULT 'Meetings',
                    start_millis INTEGER NOT NULL,
                    end_millis INTEGER NOT NULL,
                    location TEXT NOT NULL DEFAULT '',
                    is_deleted INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    PRIMARY KEY (device_id, id),
                    FOREIGN KEY (device_id) REFERENCES devices(device_id) ON DELETE CASCADE
                )
                """.trimIndent()
            )
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_tasks_device_updated ON tasks(device_id, updated_at)")
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_events_device_start ON events(device_id, start_millis)")
        }
    }

    fun isHealthy(): Boolean = synchronized(this) {
        runCatching {
            connection.createStatement().use { stmt ->
                stmt.executeQuery("SELECT 1").use { it.next() }
            }
        }.getOrDefault(false)
    }

    fun upsertDevice(deviceId: String, displayName: String, role: String, now: Long = System.currentTimeMillis()) =
        synchronized(this) {
            val sql = """
                INSERT INTO devices (device_id, display_name, role, created_at, last_seen_at)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT(device_id) DO UPDATE SET
                    display_name = excluded.display_name,
                    role = excluded.role,
                    last_seen_at = excluded.last_seen_at
            """.trimIndent()
            connection.prepareStatement(sql).use { ps ->
                ps.setString(1, deviceId)
                ps.setString(2, displayName.take(80))
                ps.setString(3, if (role == "Professional") "Professional" else "Student")
                ps.setLong(4, now)
                ps.setLong(5, now)
                ps.executeUpdate()
            }
        }

    fun listTasks(deviceId: String, updatedAfter: Long = -1L, includeDeleted: Boolean = false): List<TaskDto> =
        synchronized(this) {
            val sql = buildString {
                append("SELECT * FROM tasks WHERE device_id = ? AND updated_at > ? ")
                if (!includeDeleted) append("AND is_deleted = 0 ")
                append("ORDER BY updated_at DESC")
            }
            connection.prepareStatement(sql).use { ps ->
                ps.setString(1, deviceId)
                ps.setLong(2, updatedAfter)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<TaskDto>()
                    while (rs.next()) {
                        val dueRaw = rs.getLong("due_date_millis")
                        val due = if (rs.wasNull()) null else dueRaw
                        list.add(
                            TaskDto(
                                id = rs.getLong("id"),
                                title = rs.getString("title"),
                                description = rs.getString("description"),
                                category = rs.getString("category"),
                                priority = rs.getString("priority"),
                                dueDateMillis = due,
                                hasTime = rs.getInt("has_time") != 0,
                                isCompleted = rs.getInt("is_completed") != 0,
                                isPinned = rs.getInt("is_pinned") != 0,
                                reminderLabel = rs.getString("reminder_label"),
                                notes = rs.getString("notes"),
                                isDeleted = rs.getInt("is_deleted") != 0,
                                updatedAt = rs.getLong("updated_at")
                            )
                        )
                    }
                    list
                }
            }
        }

    fun upsertTaskLastWriteWins(deviceId: String, task: TaskDto): Boolean = synchronized(this) {
        val sql = """
            INSERT INTO tasks (id, device_id, title, description, category, priority, due_date_millis,
                has_time, is_completed, is_pinned, reminder_label, notes, is_deleted, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(device_id, id) DO UPDATE SET
                title = excluded.title,
                description = excluded.description,
                category = excluded.category,
                priority = excluded.priority,
                due_date_millis = excluded.due_date_millis,
                has_time = excluded.has_time,
                is_completed = excluded.is_completed,
                is_pinned = excluded.is_pinned,
                reminder_label = excluded.reminder_label,
                notes = excluded.notes,
                is_deleted = excluded.is_deleted,
                updated_at = excluded.updated_at
            WHERE excluded.updated_at >= tasks.updated_at
        """.trimIndent()
        connection.prepareStatement(sql).use { ps ->
            ps.setLong(1, task.id)
            ps.setString(2, deviceId)
            ps.setString(3, task.title.trim().take(160))
            ps.setString(4, task.description.take(2000))
            ps.setString(5, task.category.take(40))
            ps.setString(6, if (task.priority in setOf("Low", "Medium", "High")) task.priority else "Medium")
            if (task.dueDateMillis != null) ps.setLong(7, task.dueDateMillis) else ps.setNull(7, Types.INTEGER)
            ps.setInt(8, if (task.hasTime) 1 else 0)
            ps.setInt(9, if (task.isCompleted) 1 else 0)
            ps.setInt(10, if (task.isPinned) 1 else 0)
            ps.setString(11, task.reminderLabel.take(40))
            ps.setString(12, task.notes.take(2000))
            ps.setInt(13, if (task.isDeleted) 1 else 0)
            ps.setLong(14, task.updatedAt)
            ps.executeUpdate() > 0
        }
    }

    fun deleteTask(deviceId: String, taskId: Long, now: Long = System.currentTimeMillis()): Boolean =
        synchronized(this) {
            val sql = "UPDATE tasks SET is_deleted = 1, updated_at = ? WHERE device_id = ? AND id = ?"
            connection.prepareStatement(sql).use { ps ->
                ps.setLong(1, now)
                ps.setString(2, deviceId)
                ps.setLong(3, taskId)
                ps.executeUpdate() > 0
            }
        }

    fun listEvents(deviceId: String, updatedAfter: Long = -1L, includeDeleted: Boolean = false): List<EventDto> =
        synchronized(this) {
            val sql = buildString {
                append("SELECT * FROM events WHERE device_id = ? AND updated_at > ? ")
                if (!includeDeleted) append("AND is_deleted = 0 ")
                append("ORDER BY start_millis ASC")
            }
            connection.prepareStatement(sql).use { ps ->
                ps.setString(1, deviceId)
                ps.setLong(2, updatedAfter)
                ps.executeQuery().use { rs ->
                    val list = mutableListOf<EventDto>()
                    while (rs.next()) {
                        list.add(
                            EventDto(
                                id = rs.getLong("id"),
                                title = rs.getString("title"),
                                description = rs.getString("description"),
                                category = rs.getString("category"),
                                startMillis = rs.getLong("start_millis"),
                                endMillis = rs.getLong("end_millis"),
                                location = rs.getString("location"),
                                isDeleted = rs.getInt("is_deleted") != 0,
                                updatedAt = rs.getLong("updated_at")
                            )
                        )
                    }
                    list
                }
            }
        }

    fun upsertEventLastWriteWins(deviceId: String, event: EventDto): Boolean = synchronized(this) {
        val sql = """
            INSERT INTO events (id, device_id, title, description, category, start_millis, end_millis,
                location, is_deleted, updated_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT(device_id, id) DO UPDATE SET
                title = excluded.title,
                description = excluded.description,
                category = excluded.category,
                start_millis = excluded.start_millis,
                end_millis = excluded.end_millis,
                location = excluded.location,
                is_deleted = excluded.is_deleted,
                updated_at = excluded.updated_at
            WHERE excluded.updated_at >= events.updated_at
        """.trimIndent()
        connection.prepareStatement(sql).use { ps ->
            ps.setLong(1, event.id)
            ps.setString(2, deviceId)
            ps.setString(3, event.title.trim().take(160))
            ps.setString(4, event.description.take(2000))
            ps.setString(5, event.category.take(40))
            ps.setLong(6, event.startMillis)
            ps.setLong(7, event.endMillis)
            ps.setString(8, event.location.take(160))
            ps.setInt(9, if (event.isDeleted) 1 else 0)
            ps.setLong(10, event.updatedAt)
            ps.executeUpdate() > 0
        }
    }

    fun deleteEvent(deviceId: String, eventId: Long, now: Long = System.currentTimeMillis()): Boolean =
        synchronized(this) {
            val sql = "UPDATE events SET is_deleted = 1, updated_at = ? WHERE device_id = ? AND id = ?"
            connection.prepareStatement(sql).use { ps ->
                ps.setLong(1, now)
                ps.setString(2, deviceId)
                ps.setLong(3, eventId)
                ps.executeUpdate() > 0
            }
        }

    fun sync(deviceId: String, req: SyncRequest, now: Long = System.currentTimeMillis()): SyncResponse =
        synchronized(this) {
            var mergedTasks = 0
            var mergedEvents = 0
            connection.autoCommit = false
            try {
                req.tasks.forEach { t ->
                    if (t.title.isNotBlank() && upsertTaskLastWriteWins(deviceId, t)) mergedTasks++
                }
                req.events.forEach { e ->
                    if (e.title.isNotBlank() && e.endMillis > e.startMillis && upsertEventLastWriteWins(deviceId, e)) mergedEvents++
                }
                connection.commit()
            } catch (e: Exception) {
                runCatching { connection.rollback() }
                throw e
            } finally {
                connection.autoCommit = true
            }
            val serverTasks = listTasks(deviceId, updatedAfter = req.lastSyncedAtMillis - 1L, includeDeleted = true)
            val serverEvents = listEvents(deviceId, updatedAfter = req.lastSyncedAtMillis - 1L, includeDeleted = true)
            SyncResponse(
                serverTimeMillis = now,
                tasks = serverTasks,
                events = serverEvents,
                mergedTaskCount = mergedTasks,
                mergedEventCount = mergedEvents
            )
        }

    override fun close() = synchronized(this) {
        runCatching { connection.close() }
        Unit
    }
}
