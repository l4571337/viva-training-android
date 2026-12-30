package de.viva.training.timer

import androidx.room.withTransaction
import de.viva.training.data.local.PlanDao
import de.viva.training.data.local.TimerSignalDao
import de.viva.training.data.local.TimerSignalEntity
import de.viva.training.data.local.VivaDatabase
import de.viva.training.data.local.cancelBlankForGeneration

/** Dauerhafte, von der aktuellen Timerzeile unabhängige Finish-Signal-Outbox. */
class TimerSignalDelivery(
    private val database: VivaDatabase,
    private val emitter: TimerSignalEmitter
) {
    private val planDao: PlanDao = database.planDao()
    private val signalDao: TimerSignalDao = database.timerSignalDao()

    /** Muss in derselben Room-Transaktion wie der Finish-Zustand aufgerufen werden. */
    suspend fun ensureSignalOutbox(identity: TimerIdentity, nowWall: Long) {
        require(identity.timerId.isNotBlank()) { "Die Timer-ID darf nicht leer sein." }
        val existing = signalDao.get(identity.timerId)
        if (existing == null) {
            signalDao.upsert(
                TimerSignalEntity(
                    timerId = identity.timerId,
                    sessionId = identity.sessionId,
                    planRevision = identity.planRevision,
                    createdAtEpochMillis = nowWall
                )
            )
        } else {
            require(
                existing.sessionId == identity.sessionId &&
                    existing.planRevision == identity.planRevision
            ) { "Die Signal-ID gehört zu einer anderen Timer-Generation." }
        }
    }

    suspend fun cancelForSession(sessionId: String) {
        signalDao.cancelForSession(sessionId)
    }

    /**
     * Prüft Planrevision, gibt das Signal aus und bestätigt es in einer serialisierten Transaktion.
     * Bei einem Abbruch vor dem Commit bleibt der Auftrag pending; nach Ton vor Commit ist eine
     * Wiederholung möglich und wird bewusst nicht als genau-einmal versprochen.
     */
    suspend fun deliverPendingSignals() {
        while (true) {
            val next = signalDao.nextPending() ?: return
            database.withTransaction {
                val current = signalDao.get(next.timerId) ?: return@withTransaction
                if (current.delivered || current.cancelled) return@withTransaction
                if (current.timerId.isBlank()) {
                    // Auch ein manipulierter oder alter Whitespace-Eintrag darf niemals tönen.
                    signalDao.cancelBlankForGeneration(current.sessionId, current.planRevision)
                    return@withTransaction
                }
                val revision = planDao.getRevision(current.sessionId)
                if (revision != current.planRevision) {
                    // Nur die veraltete Plangeneration stornieren; ein neuer Timer derselben
                    // sessionId darf seinen eigenen Finish-Auftrag behalten.
                    signalDao.cancelForGeneration(current.sessionId, current.planRevision)
                    return@withTransaction
                }
                emitter.signal()
                check(signalDao.markDelivered(current.timerId) == 1) {
                    "Der Signalauftrag wurde zwischenzeitlich verändert."
                }
            }
        }
    }
}
