package de.viva.training

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.viva.training.data.local.VIVA_MIGRATION_1_2
import de.viva.training.data.local.VIVA_MIGRATION_2_3
import de.viva.training.data.local.VIVA_MIGRATION_3_4
import de.viva.training.data.local.VIVA_MIGRATION_4_5
import de.viva.training.data.local.VivaDatabase
import de.viva.training.timer.TimerSignalDelivery
import de.viva.training.timer.TimerSignalEmitter
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(AndroidJUnit4::class)
class MigrationInstrumentedTest {
    @get:Rule
    val helper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        VivaDatabase::class.java
    )

    @Test
    fun migration1Zu5ValidiertSchemaUndTimerDefaults() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "viva-migration-${System.nanoTime()}.db"
        try {
            val before = helper.createDatabase(databaseName, 1)
            insertPlan(before)
            before.execSQL(
                "INSERT INTO sessions (sessionId, status, startedAt, endedAt, durationSeconds, rpe, note, " +
                    "currentExerciseIndex, currentSetIndex, updatedAtEpochMillis) VALUES " +
                    "('migration-session', 'IN_PROGRESS', '2026-01-12T17:30:00+01:00', NULL, NULL, NULL, '', 0, 0, 1000)"
            )
            before.execSQL(
                "INSERT INTO timer_state (id, sessionId, mode, status, durationSeconds, remainingSeconds, " +
                    "endElapsedRealtime, endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis) VALUES " +
                    "(1, 'migration-session', 'WORK', 'RUNNING', 60, 60, 1000, 2000, 500, 1000)"
            )
            before.close()

            val migrated = helper.runMigrationsAndValidate(
                databaseName,
                5,
                true,
                VIVA_MIGRATION_1_2,
                VIVA_MIGRATION_2_3,
                VIVA_MIGRATION_3_4,
                VIVA_MIGRATION_4_5
            )
            assertEquals(12345L, migrated.longValue("SELECT planRevision FROM sessions"))
            assertEquals(12345L, migrated.longValue("SELECT planRevision FROM timer_state"))
            assertEquals("", migrated.stringValue("SELECT bootId FROM timer_state"))
            assertEquals("", migrated.stringValue("SELECT timerId FROM timer_state"))
            assertEquals(0L, migrated.longValue("SELECT COUNT(*) FROM timer_signal_outbox"))
            assertEquals(false, migrated.hasColumn("timer_state", "finishSignalPending"))
            migrated.close()
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    @Test
    fun migration4Zu5ErhältAlleLegacyIdUndSignalKombinationen() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        listOf(false, true).forEach { blankId ->
            listOf(false, true).forEach { pending ->
                val databaseName = "viva-migration-v4-${System.nanoTime()}.db"
                try {
                    val before = helper.createDatabase(databaseName, 4)
                    // Echte Flag-only-v4: keine Outbox-Tabelle und genau eine FINISHED-Timerzeile.
                    before.execSQL("DROP TABLE timer_signal_outbox")
                    before.execSQL(
                        "ALTER TABLE timer_state ADD COLUMN finishSignalPending INTEGER NOT NULL DEFAULT 0"
                    )
                    insertPlan(before)
                    val timerId = if (blankId) "" else "timer-legacy"
                    before.execSQL(
                        "INSERT INTO timer_state (id, sessionId, mode, status, durationSeconds, remainingSeconds, " +
                            "endElapsedRealtime, endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis, " +
                            "bootId, planRevision, timerId, finishSignalPending) VALUES " +
                            "(1, 'migration-session', 'WORK', 'FINISHED', 60, 0, NULL, NULL, 500, 1000, " +
                            "'boot', 12345, '$timerId', ${if (pending) 1 else 0})"
                    )
                    before.close()

                    val migrated = helper.runMigrationsAndValidate(
                        databaseName,
                        5,
                        true,
                        VIVA_MIGRATION_4_5
                    )
                    val storedId = migrated.stringValue("SELECT timerId FROM timer_state")
                    assertTrue(storedId.isNotBlank())
                    assertEquals(
                        if (pending) 0L else 1L,
                        migrated.longValue("SELECT delivered FROM timer_signal_outbox WHERE timerId = '$storedId'")
                    )
                    assertEquals(false, migrated.hasColumn("timer_state", "finishSignalPending"))
                    migrated.close()

                    // Pending=1 darf genau einmal ausgegeben werden; bestätigte Altstände niemals.
                    assertEquals(if (pending) 1 else 0, countSignals(context, databaseName))
                } finally {
                    context.deleteDatabase(databaseName)
                }
            }
        }
    }

    @Test
    fun migration4Zu5StorniertLeereLegacyOutboxId() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        listOf(false, true).forEach { pending ->
            val databaseName = "viva-migration-blank-outbox-${System.nanoTime()}.db"
            try {
                val before = helper.createDatabase(databaseName, 4)
                before.execSQL(
                    "ALTER TABLE timer_state ADD COLUMN finishSignalPending INTEGER NOT NULL DEFAULT 0"
                )
                insertPlan(before)
                before.execSQL(
                    "INSERT INTO timer_state (id, sessionId, mode, status, durationSeconds, remainingSeconds, " +
                        "endElapsedRealtime, endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis, " +
                        "bootId, planRevision, timerId, finishSignalPending) VALUES " +
                        "(1, 'migration-session', 'WORK', 'FINISHED', 60, 0, NULL, NULL, 500, 1000, " +
                        "'boot', 12345, '', ${if (pending) 1 else 0})"
                )
                before.execSQL(
                    "INSERT INTO timer_signal_outbox " +
                        "(timerId, sessionId, planRevision, delivered, cancelled, createdAtEpochMillis) VALUES " +
                        "('', 'migration-session', 12345, 0, 0, 1000)"
                )
                before.close()
                val migrated = helper.runMigrationsAndValidate(databaseName, 5, true, VIVA_MIGRATION_4_5)
                val storedId = migrated.stringValue("SELECT timerId FROM timer_state")
                assertTrue(storedId.isNotBlank())
                assertEquals(1L, migrated.longValue("SELECT cancelled FROM timer_signal_outbox WHERE timerId = ''"))
                assertEquals(
                    if (pending) 0L else 1L,
                    migrated.longValue("SELECT delivered FROM timer_signal_outbox WHERE timerId = '$storedId'")
                )
                migrated.close()
                assertEquals(if (pending) 1 else 0, countSignals(context, databaseName))
            } finally {
                context.deleteDatabase(databaseName)
            }
        }
    }

    @Test
    fun migration4Zu5StorniertBlankOutboxIdsBeiJedemTimerstand() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val cases = listOf(
            Triple("timer-legacy", "", false),
            Triple("timer-legacy", " \t", false),
            Triple(" \t", " \t", false),
            Triple("timer-legacy", "", true)
        )
        cases.forEach { case ->
            val (timerId, outboxId, pending) = case
            val databaseName = "viva-migration-blank-cases-${System.nanoTime()}.db"
            try {
                val before = helper.createDatabase(databaseName, 4)
                before.execSQL(
                    "ALTER TABLE timer_state ADD COLUMN finishSignalPending INTEGER NOT NULL DEFAULT 0"
                )
                insertPlan(before)
                before.execSQL(
                    "INSERT INTO timer_state (id, sessionId, mode, status, durationSeconds, remainingSeconds, " +
                        "endElapsedRealtime, endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis, " +
                        "bootId, planRevision, timerId, finishSignalPending) VALUES " +
                        "(1, 'migration-session', 'WORK', 'FINISHED', 60, 0, NULL, NULL, 500, 1000, " +
                        "'boot', 12345, '$timerId', ${if (pending) 1 else 0})"
                )
                if (timerId.isNotBlank()) {
                    // Der eigene gültige Auftrag ist bereits bestätigt; nur die Blank-Duplikate
                    // dürfen nicht zusätzlich auslösen.
                    before.execSQL(
                        "INSERT INTO timer_signal_outbox " +
                            "(timerId, sessionId, planRevision, delivered, cancelled, createdAtEpochMillis) VALUES " +
                            "('$timerId', 'migration-session', 12345, 1, 0, 900)"
                    )
                }
                before.execSQL(
                    "INSERT INTO timer_signal_outbox " +
                        "(timerId, sessionId, planRevision, delivered, cancelled, createdAtEpochMillis) VALUES " +
                        "('$outboxId', 'migration-session', 12345, 0, 0, 1000)"
                )
                before.close()
                val migrated = helper.runMigrationsAndValidate(databaseName, 5, true, VIVA_MIGRATION_4_5)
                val storedId = migrated.stringValue("SELECT timerId FROM timer_state")
                assertTrue(storedId.isNotBlank())
                assertEquals(
                    1L,
                    migrated.longValue("SELECT cancelled FROM timer_signal_outbox WHERE timerId = '$outboxId'")
                )
                migrated.close()
                assertEquals(0, countSignals(context, databaseName))
            } finally {
                context.deleteDatabase(databaseName)
            }
        }
    }

    @Test
    fun direkterLegacyFinishWirdNichtErneutSignalisiert() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val databaseName = "viva-migration-legacy-${System.nanoTime()}.db"
        try {
            val before = helper.createDatabase(databaseName, 1)
            insertPlan(before)
            before.execSQL(
                "INSERT INTO timer_state (id, sessionId, mode, status, durationSeconds, remainingSeconds, " +
                    "endElapsedRealtime, endWallClockMillis, updatedElapsedRealtime, updatedAtEpochMillis) VALUES " +
                    "(1, 'migration-session', 'WORK', 'FINISHED', 60, 0, NULL, NULL, 500, 1000)"
            )
            before.close()
            val migrated = helper.runMigrationsAndValidate(
                databaseName,
                5,
                true,
                VIVA_MIGRATION_1_2,
                VIVA_MIGRATION_2_3,
                VIVA_MIGRATION_3_4,
                VIVA_MIGRATION_4_5
            )
            val storedId = migrated.stringValue("SELECT timerId FROM timer_state")
            assertTrue(storedId.isNotBlank())
            assertEquals(
                1L,
                migrated.longValue("SELECT delivered FROM timer_signal_outbox WHERE timerId = '$storedId'")
            )
            migrated.close()
            assertEquals(0, countSignals(context, databaseName))
        } finally {
            context.deleteDatabase(databaseName)
        }
    }

    private fun insertPlan(database: SupportSQLiteDatabase) {
        database.execSQL(
            "INSERT INTO plans (sessionId, date, location, unit, programWeek, title, note, importedAtEpochMillis) " +
                "VALUES ('migration-session', '2026-01-12', 'Studio', 'A', 1, 'Alt', '', 12345)"
        )
    }

    private fun countSignals(context: Context, databaseName: String): Int = runBlocking {
        val database = Room.databaseBuilder(context, VivaDatabase::class.java, databaseName)
            .addMigrations(VIVA_MIGRATION_1_2, VIVA_MIGRATION_2_3, VIVA_MIGRATION_3_4, VIVA_MIGRATION_4_5)
            .build()
        try {
            val emitter = MigrationEmitter()
            TimerSignalDelivery(database, emitter).deliverPendingSignals()
            emitter.count
        } finally {
            database.close()
        }
    }
}

private class MigrationEmitter : TimerSignalEmitter {
    var count: Int = 0
    override fun signal() {
        count += 1
    }
}

private fun SupportSQLiteDatabase.longValue(sql: String): Long = query(sql).use { cursor ->
    check(cursor.moveToFirst())
    cursor.getLong(0)
}

private fun SupportSQLiteDatabase.stringValue(sql: String): String = query(sql).use { cursor ->
    check(cursor.moveToFirst())
    cursor.getString(0)
}

private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean =
    query("PRAGMA table_info($table)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (cursor.getString(nameIndex) == column) return true
        }
        false
    }
