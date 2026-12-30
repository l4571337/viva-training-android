package de.viva.training

import de.viva.training.data.TodayPlanSelector
import org.junit.Test
import java.time.LocalDate
import kotlin.test.assertEquals
import kotlin.test.assertNull

class TodayPlanSelectorTest {
    @Test
    fun `nur exakt heutiges Datum wird ausgewaehlt`() {
        val yesterday = validPlanDto().copy(sessionId = "gestern", date = "2026-01-11").toTestPlan()
        val today = validPlanDto().copy(sessionId = "heute", date = "2026-01-12").toTestPlan()
        val tomorrow = validPlanDto().copy(sessionId = "morgen", date = "2026-01-13").toTestPlan()

        val selected = TodayPlanSelector.select(
            listOf(yesterday, tomorrow, today),
            LocalDate.of(2026, 1, 12)
        )
        assertEquals("heute", selected?.plan?.sessionId)
        assertEquals(today.exercises, selected?.exercises)
    }

    @Test
    fun `anderes Datum erzeugt keinen Trainings Treffer`() {
        val other = validPlanDto().copy(date = "2026-01-13").toTestPlan()
        assertNull(TodayPlanSelector.select(listOf(other), LocalDate.of(2026, 1, 12)))
        assertNull(TodayPlanSelector.select(emptyList(), LocalDate.of(2026, 1, 12)))
    }
}
