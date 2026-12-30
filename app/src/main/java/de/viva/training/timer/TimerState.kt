package de.viva.training.timer

enum class TimerMode { WORK, REST }
enum class TimerStatus { IDLE, RUNNING, PAUSED, FINISHED }

data class TimerTransition(val state: TimerState, val finished: Boolean = false)

data class TimerState(
    val sessionId: String? = null,
    val mode: TimerMode? = null,
    val status: TimerStatus = TimerStatus.IDLE,
    val durationSeconds: Int = 0,
    val remainingSeconds: Int = 0,
    val endElapsedRealtime: Long? = null,
    val endWallClockMillis: Long? = null,
    val planRevision: Long = 0L,
    val timerId: String = ""
) {
    fun start(
        sessionId: String,
        newMode: TimerMode,
        seconds: Int,
        nowElapsed: Long,
        nowWallClock: Long,
        planRevision: Long = 0L,
        timerId: String = ""
    ): TimerState {
        require(sessionId.isNotBlank()) { "Für den Timer fehlt die sessionId." }
        require(seconds > 0) { "Die Timer-Dauer muss positiv sein." }
        val durationMillis = seconds * 1000L
        return TimerState(
            sessionId = sessionId,
            mode = newMode,
            status = TimerStatus.RUNNING,
            durationSeconds = seconds,
            remainingSeconds = seconds,
            endElapsedRealtime = nowElapsed + durationMillis,
            endWallClockMillis = nowWallClock + durationMillis,
            planRevision = planRevision,
            timerId = timerId
        )
    }

    fun pause(nowElapsed: Long): TimerState {
        if (status != TimerStatus.RUNNING) return this
        val transition = tick(nowElapsed)
        if (transition.finished) return transition.state
        return copy(
            status = TimerStatus.PAUSED,
            remainingSeconds = transition.state.remainingSeconds,
            endElapsedRealtime = null,
            endWallClockMillis = null
        )
    }

    fun resume(nowElapsed: Long, nowWallClock: Long): TimerState {
        if (status != TimerStatus.PAUSED || remainingSeconds <= 0) return this
        val durationMillis = remainingSeconds * 1000L
        return copy(
            status = TimerStatus.RUNNING,
            endElapsedRealtime = nowElapsed + durationMillis,
            endWallClockMillis = nowWallClock + durationMillis
        )
    }

    fun skip(): TimerState = TimerState()

    fun addSeconds(seconds: Int, nowElapsed: Long): TimerState {
        require(seconds > 0) { "Die Zeitkorrektur muss positiv sein." }
        return when (status) {
            TimerStatus.RUNNING -> {
                val currentEnd = endElapsedRealtime ?: return this
                val newEnd = currentEnd + seconds * 1000L
                copy(
                    durationSeconds = durationSeconds + seconds,
                    remainingSeconds = secondsUntil(newEnd, nowElapsed),
                    endElapsedRealtime = newEnd,
                    endWallClockMillis = endWallClockMillis?.plus(seconds * 1000L)
                )
            }
            TimerStatus.PAUSED -> copy(
                durationSeconds = durationSeconds + seconds,
                remainingSeconds = remainingSeconds + seconds
            )
            TimerStatus.IDLE, TimerStatus.FINISHED -> this
        }
    }

    fun tick(nowElapsed: Long): TimerTransition {
        if (status != TimerStatus.RUNNING) return TimerTransition(this)
        val end = endElapsedRealtime ?: return TimerTransition(skip())
        if (nowElapsed >= end) {
            return TimerTransition(
                copy(
                    status = TimerStatus.FINISHED,
                    remainingSeconds = 0,
                    endElapsedRealtime = null,
                    endWallClockMillis = null
                ),
                finished = true
            )
        }
        return TimerTransition(copy(remainingSeconds = secondsUntil(end, nowElapsed)))
    }

    private fun secondsUntil(end: Long, now: Long): Int {
        val millis = (end - now).coerceAtLeast(0L)
        return (millis / 1000L + if (millis % 1000L == 0L) 0L else 1L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
    }
}
