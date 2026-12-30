package de.viva.training.timer

import de.viva.training.data.local.TimerEntity

object TimerEntityMapper {
    fun toEntity(
        state: TimerState,
        nowElapsed: Long,
        nowWallClock: Long,
        bootId: String = TimerBoot.currentBootId()
    ): TimerEntity = TimerEntity(
        id = 1,
        sessionId = state.sessionId,
        mode = state.mode?.name,
        status = state.status.name,
        durationSeconds = state.durationSeconds,
        remainingSeconds = state.remainingSeconds,
        endElapsedRealtime = if (state.status == TimerStatus.RUNNING) state.endElapsedRealtime else null,
        endWallClockMillis = if (state.status == TimerStatus.RUNNING) state.endWallClockMillis else null,
        updatedElapsedRealtime = nowElapsed,
        updatedAtEpochMillis = nowWallClock,
        bootId = bootId,
        planRevision = state.planRevision,
        timerId = state.timerId
    )

    /** Dekodiert und berichtigt einen Boot-Wechsel, ohne ein Finish-Ereignis zu konsumieren. */
    fun restore(
        entity: TimerEntity?,
        nowElapsed: Long,
        nowWallClock: Long,
        currentBootId: String = TimerBoot.currentBootId()
    ): TimerState {
        if (entity == null) return TimerState()
        val mode = entity.mode?.let { value -> TimerMode.entries.firstOrNull { it.name == value } }
        val status = TimerStatus.entries.firstOrNull { it.name == entity.status } ?: TimerStatus.IDLE
        if (status == TimerStatus.IDLE || mode == null) return TimerState()

        var state = TimerState(
            sessionId = entity.sessionId,
            mode = mode,
            status = status,
            durationSeconds = entity.durationSeconds,
            remainingSeconds = entity.remainingSeconds,
            endElapsedRealtime = entity.endElapsedRealtime,
            endWallClockMillis = entity.endWallClockMillis,
            planRevision = entity.planRevision,
            timerId = entity.timerId
        )
        if (status == TimerStatus.RUNNING && state.endElapsedRealtime != null) {
            val knownBootIds = entity.bootId.isNotBlank() && currentBootId.isNotBlank() &&
                entity.bootId != "unknown" && currentBootId != "unknown"
            val useWallClockFallback = if (knownBootIds) {
                entity.bootId != currentBootId
            } else {
                // Ohne eindeutige Boot-ID darf kein monotonic Endwert aus einem anderen Boot übernommen werden.
                true
            }
            if (useWallClockFallback) {
                val wallEnd = entity.endWallClockMillis
                state = if (wallEnd != null) {
                    val remainingMillis = (wallEnd - nowWallClock).coerceAtLeast(0L)
                    state.copy(endElapsedRealtime = nowElapsed + remainingMillis)
                } else {
                    // tick() erzeugt anschliessend genau einen Finish-Uebergang.
                    state.copy(endElapsedRealtime = nowElapsed)
                }
            }
        }
        return state
    }

    /** Einziger Reconciliation-Pfad, der ein abgelaufenes RUNNING in FINISHED überführt. */
    fun restoreTransition(
        entity: TimerEntity?,
        nowElapsed: Long,
        nowWallClock: Long,
        currentBootId: String = TimerBoot.currentBootId()
    ): TimerTransition = restore(entity, nowElapsed, nowWallClock, currentBootId).tick(nowElapsed)
}
