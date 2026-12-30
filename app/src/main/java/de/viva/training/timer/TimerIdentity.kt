package de.viva.training.timer

/** Eindeutige Identität genau eines Timer-Starts über Plan- und Sitzungsgenerationen hinweg. */
data class TimerIdentity(
    val sessionId: String,
    val planRevision: Long,
    val timerId: String
)
