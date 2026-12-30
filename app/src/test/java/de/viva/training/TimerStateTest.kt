package de.viva.training

import de.viva.training.timer.TimerEntityMapper
import de.viva.training.timer.TimerMode
import de.viva.training.timer.TimerState
import de.viva.training.timer.TimerStatus
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TimerStateTest {
    @Test
    fun `Start Pause Fortsetzen Verlaengern und Ende folgen dem Zustandsautomaten`() {
        val started = TimerState().start("s", TimerMode.WORK, 60, 10_000L, 100_000L)
        assertEquals(TimerStatus.RUNNING, started.status)
        assertEquals(70_000L, started.endElapsedRealtime)
        assertEquals(55, started.tick(15_500L).state.remainingSeconds)

        val paused = started.pause(25_000L)
        assertEquals(TimerStatus.PAUSED, paused.status)
        assertEquals(45, paused.remainingSeconds)
        assertNull(paused.endElapsedRealtime)

        val resumed = paused.resume(30_000L, 200_000L)
        assertEquals(75_000L, resumed.endElapsedRealtime)
        val extended = resumed.addSeconds(15, 30_000L)
        assertEquals(90_000L, extended.endElapsedRealtime)
        assertEquals(75, extended.durationSeconds)
        assertEquals(60, extended.remainingSeconds)

        val finished = extended.tick(90_000L)
        assertTrue(finished.finished)
        assertEquals(TimerStatus.FINISHED, finished.state.status)
        assertEquals(0, finished.state.remainingSeconds)
        assertEquals(TimerStatus.IDLE, finished.state.skip().status)
    }

    @Test
    fun `pausierter Timer kann verlaengert werden`() {
        val paused = TimerState().start("s", TimerMode.REST, 30, 0L, 0L).pause(10_000L)
        val extended = paused.addSeconds(15, 20_000L)
        assertEquals(35, extended.remainingSeconds)
        assertEquals(45, extended.durationSeconds)
        assertEquals(TimerStatus.PAUSED, extended.status)
    }

    @Test
    fun `Room Zustand uebersteht Prozessneustart mit monotoner Zeit`() {
        val started = TimerState().start("s", TimerMode.WORK, 60, 10_000L, 100_000L)
        val entity = TimerEntityMapper.toEntity(started, 10_000L, 100_000L, bootId = "boot-a")
        val restored = TimerEntityMapper.restoreTransition(
            entity,
            20_000L,
            110_000L,
            currentBootId = "boot-a"
        ).state
        assertEquals(TimerStatus.RUNNING, restored.status)
        assertEquals(50, restored.remainingSeconds)
        assertEquals(70_000L, restored.endElapsedRealtime)
    }

    @Test
    fun `Boot ID verhindert das Vermischen monotoner Zeiten verschiedener Boots`() {
        val started = TimerState().start("s", TimerMode.WORK, 3600, 60_000L, 100_000L)
        val entity = TimerEntityMapper.toEntity(started, 60_000L, 100_000L, bootId = "boot-a")
        // Neue Uptime ist bereits größer als die alte; nur die Boot ID erkennt den Wechsel sicher.
        val restored = TimerEntityMapper.restoreTransition(
            entity,
            120_000L,
            520_000L,
            currentBootId = "boot-b"
        ).state
        assertEquals(3180, restored.remainingSeconds)
        assertEquals(TimerStatus.RUNNING, restored.status)
    }

    @Test
    fun `Unbekannte Boot ID nutzt konservativ die Wall Clock`() {
        val started = TimerState().start("s", TimerMode.WORK, 3600, 60_000L, 100_000L)
        val entity = TimerEntityMapper.toEntity(started, 60_000L, 100_000L, bootId = "unknown")
        val restored = TimerEntityMapper.restoreTransition(
            entity,
            120_000L,
            520_000L,
            currentBootId = "unknown"
        ).state
        assertEquals(3180, restored.remainingSeconds)
        assertEquals(TimerStatus.RUNNING, restored.status)
    }

    @Test
    fun `Fehlende Wall Clock erzeugt einen Finish Uebergang`() {
        val started = TimerState().start("s", TimerMode.WORK, 60, 10_000L, 100_000L)
        val entity = TimerEntityMapper.toEntity(started, 10_000L, 100_000L, bootId = "unknown")
            .copy(endWallClockMillis = null)
        val restored = TimerEntityMapper.restoreTransition(
            entity,
            70_000L,
            170_000L,
            currentBootId = "unknown"
        )
        assertTrue(restored.finished)
        assertEquals(TimerStatus.FINISHED, restored.state.status)
    }

    @Test
    fun `Finish Transition wird nach Persistierung nicht erneut gemeldet`() {
        val started = TimerState().start("s", TimerMode.WORK, 60, 10_000L, 100_000L)
        val entity = TimerEntityMapper.toEntity(started, 10_000L, 100_000L, bootId = "boot-a")
        val first = TimerEntityMapper.restoreTransition(
            entity,
            70_000L,
            170_000L,
            currentBootId = "boot-a"
        )
        assertTrue(first.finished)
        assertEquals(TimerStatus.FINISHED, first.state.status)

        val persisted = TimerEntityMapper.toEntity(first.state, 70_000L, 170_000L, bootId = "boot-a")
        val second = TimerEntityMapper.restoreTransition(
            persisted,
            71_000L,
            171_000L,
            currentBootId = "boot-a"
        )
        assertFalse(second.finished)
        assertEquals(TimerStatus.FINISHED, second.state.status)
    }

    @Test
    fun `nichtpositive Timer Dauer wird abgelehnt`() {
        assertFailsWith<IllegalArgumentException> {
            TimerState().start("s", TimerMode.WORK, 0, 0L, 0L)
        }
    }
}
