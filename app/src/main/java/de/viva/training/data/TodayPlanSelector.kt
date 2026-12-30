package de.viva.training.data

import de.viva.training.data.local.PlanWithExercises
import java.time.LocalDate

object TodayPlanSelector {
    fun select(plans: List<PlanWithExercises>, today: LocalDate): PlanWithExercises? =
        plans.firstOrNull { it.plan.date == today.toString() }
}
