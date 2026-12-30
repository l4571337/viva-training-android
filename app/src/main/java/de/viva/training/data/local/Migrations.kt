package de.viva.training.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import java.util.UUID

val VIVA_MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE timer_state ADD COLUMN bootId TEXT NOT NULL DEFAULT ''")
        database.execSQL("ALTER TABLE timer_state ADD COLUMN planRevision INTEGER NOT NULL DEFAULT 0")
        database.execSQL("ALTER TABLE sessions ADD COLUMN planRevision INTEGER NOT NULL DEFAULT 0")
        database.execSQL(
            "UPDATE sessions SET planRevision = " +
                "(SELECT importedAtEpochMillis FROM plans WHERE plans.sessionId = sessions.sessionId)"
        )
        database.execSQL(
            "UPDATE timer_state SET planRevision = COALESCE(" +
                "(SELECT importedAtEpochMillis FROM plans " +
                "WHERE plans.sessionId = timer_state.sessionId), 0)"
        )
    }
}

val VIVA_MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(database: SupportSQLiteDatabase) {
        database.execSQL("ALTER TABLE timer_state ADD COLUMN timerId TEXT NOT NULL DEFAULT ''")
    }
}

val VIVA_MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(database: SupportSQLiteDatabase) {
        createSignalOutbox(database)
        // Vor v4 gibt es keinen verlässlichen Pending-Status. Alte Finishs nicht erneut ausgeben.
        database.execSQL(
            "INSERT INTO timer_signal_outbox " +
                "(timerId, sessionId, planRevision, delivered, cancelled, createdAtEpochMillis) " +
                "SELECT timerId, sessionId, planRevision, 1, 0, updatedAtEpochMillis " +
                "FROM timer_state WHERE status = 'FINISHED' AND timerId <> '' AND sessionId IS NOT NULL"
        )
    }
}

val VIVA_MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(database: SupportSQLiteDatabase) {
        val hadOutbox = database.tableExists("timer_signal_outbox")
        val hasLegacyFlag = database.columnExists("timer_state", "finishSignalPending")
        if (!hadOutbox) createSignalOutbox(database)

        // IDs und Signalstatus werden vor einem etwaigen Rebuild persistent gemacht. INSERT OR IGNORE
        // erhält echte vorhandene Outbox-Einträge, einschließlich tatsächlich pending rows.
        migrateFinishedRows(database, hasLegacyFlag)
        if (hasLegacyFlag) rebuildTimerStateWithoutLegacyFlag(database)
    }
}

private data class LegacyFinishRow(
    val id: Long,
    val sessionId: String,
    val planRevision: Long,
    val timerId: String,
    val updatedAtEpochMillis: Long,
    val signalPending: Boolean
)

private fun migrateFinishedRows(database: SupportSQLiteDatabase, hasLegacyFlag: Boolean) {
    val pendingExpression = if (hasLegacyFlag) "finishSignalPending" else "0"
    val rows = mutableListOf<LegacyFinishRow>()
    database.query(
        "SELECT id, sessionId, planRevision, timerId, updatedAtEpochMillis, " +
            "$pendingExpression AS signalPending FROM timer_state " +
            "WHERE status = 'FINISHED' AND sessionId IS NOT NULL"
    ).use { cursor ->
        val idIndex = cursor.getColumnIndexOrThrow("id")
        val sessionIndex = cursor.getColumnIndexOrThrow("sessionId")
        val revisionIndex = cursor.getColumnIndexOrThrow("planRevision")
        val timerIndex = cursor.getColumnIndexOrThrow("timerId")
        val updatedIndex = cursor.getColumnIndexOrThrow("updatedAtEpochMillis")
        val pendingIndex = cursor.getColumnIndexOrThrow("signalPending")
        while (cursor.moveToNext()) {
            rows += LegacyFinishRow(
                id = cursor.getLong(idIndex),
                sessionId = cursor.getString(sessionIndex),
                planRevision = cursor.getLong(revisionIndex),
                timerId = cursor.getString(timerIndex).orEmpty(),
                updatedAtEpochMillis = cursor.getLong(updatedIndex),
                signalPending = hasLegacyFlag && cursor.getInt(pendingIndex) == 1
            )
        }
    }

    rows.forEach { row ->
        // Auch ein nichtleerer Timerstand darf keine separate leere Legacy-Outbox-ID behalten.
        cancelBlankOutboxIds(database, row.sessionId, row.planRevision)
        // Eine vergebene ID bleibt stabil; eine leere Legacy-ID wird genau einmal erzeugt und gespeichert.
        val timerId = row.timerId.ifBlank { UUID.randomUUID().toString() }
        if (row.timerId.isBlank()) {
            database.execSQL(
                "UPDATE timer_state SET timerId = ? WHERE id = ?",
                arrayOf<Any?>(timerId, row.id)
            )
        }
        database.execSQL(
            "INSERT OR IGNORE INTO timer_signal_outbox " +
                "(timerId, sessionId, planRevision, delivered, cancelled, createdAtEpochMillis) " +
                "VALUES (?, ?, ?, ?, 0, ?)",
            arrayOf<Any?>(
                timerId,
                row.sessionId,
                row.planRevision,
                if (row.signalPending) 0 else 1,
                row.updatedAtEpochMillis
            )
        )
    }
}

private fun cancelBlankOutboxIds(
    database: SupportSQLiteDatabase,
    sessionId: String,
    planRevision: Long
) {
    val blankIds = mutableListOf<String>()
    database.query(
        "SELECT timerId FROM timer_signal_outbox WHERE sessionId = ? AND planRevision = ?",
        arrayOf<Any?>(sessionId, planRevision)
    ).use { cursor ->
        while (cursor.moveToNext()) blankIds += cursor.getString(0).orEmpty()
    }
    blankIds.filter { it.isBlank() }.forEach { timerId ->
        // Den tatsächlichen Wert binden: SQL nur mit '' würde Whitespace-IDs übersehen.
        database.execSQL(
            "UPDATE timer_signal_outbox SET cancelled = 1 WHERE timerId = ?",
            arrayOf<Any?>(timerId)
        )
    }
}

private fun createSignalOutbox(database: SupportSQLiteDatabase) {
    database.execSQL(
        "CREATE TABLE IF NOT EXISTS timer_signal_outbox (" +
            "timerId TEXT NOT NULL, sessionId TEXT NOT NULL, planRevision INTEGER NOT NULL, " +
            "delivered INTEGER NOT NULL DEFAULT 0, cancelled INTEGER NOT NULL DEFAULT 0, " +
            "createdAtEpochMillis INTEGER NOT NULL, PRIMARY KEY(timerId))"
    )
}

private fun rebuildTimerStateWithoutLegacyFlag(database: SupportSQLiteDatabase) {
    database.execSQL(
        "CREATE TABLE timer_state_new (" +
            "id INTEGER NOT NULL, sessionId TEXT, mode TEXT, status TEXT NOT NULL, " +
            "durationSeconds INTEGER NOT NULL, remainingSeconds INTEGER NOT NULL, " +
            "endElapsedRealtime INTEGER, endWallClockMillis INTEGER, " +
            "updatedElapsedRealtime INTEGER NOT NULL, updatedAtEpochMillis INTEGER NOT NULL, " +
            "bootId TEXT NOT NULL DEFAULT '', planRevision INTEGER NOT NULL DEFAULT 0, " +
            "timerId TEXT NOT NULL DEFAULT '', PRIMARY KEY(id))"
    )
    database.execSQL(
        "INSERT INTO timer_state_new " +
            "(id, sessionId, mode, status, durationSeconds, remainingSeconds, endElapsedRealtime, " +
            "endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis, bootId, planRevision, timerId) " +
            "SELECT id, sessionId, mode, status, durationSeconds, remainingSeconds, endElapsedRealtime, " +
            "endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis, bootId, planRevision, timerId " +
            "FROM timer_state"
    )
    database.execSQL("DROP TABLE timer_state")
    database.execSQL("ALTER TABLE timer_state_new RENAME TO timer_state")
}

private fun SupportSQLiteDatabase.tableExists(table: String): Boolean =
    query("SELECT name FROM sqlite_master WHERE type = 'table' AND name = '$table' LIMIT 1").use {
        it.moveToFirst()
    }

private fun SupportSQLiteDatabase.columnExists(table: String, column: String): Boolean =
    query("PRAGMA table_info($table)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (cursor.getString(nameIndex) == column) return true
        }
        false
    }
