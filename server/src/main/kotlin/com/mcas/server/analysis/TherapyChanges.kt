package com.mcas.server.analysis

import com.mcas.core.Rules

enum class ChangeKind { START, DOSE_CHANGE, STOP, RAMPED }

/** The beginning of the trial [id] (ADR 0025), which has so many [days], or what is as usual again after its [end]. */
data class TrialEdge(val id: String, val days: Int, val end: Boolean)

/** A change of a regular medication on [day] (index into the analysis range; may lie outside it). */
data class TherapyChange(
    val day: Int,
    val kind: ChangeKind,
    val medicationId: String,
    /** The phase that starts (START, DOSE_CHANGE, RAMPED) or ends (STOP); null for an estimated regimen or a trial. */
    val scheduleId: String?,
    /** Ramp-up after a start or dose change, wash-out after a stop (days). */
    val rampUpDays: Int,
    /** Only a trial or the return from it: that is judged as a trial, not by the four weeks before and after. */
    val trial: TrialEdge? = null,
) {
    val estimated: Boolean get() = scheduleId == null && trial == null
}

/**
 * Where the medication situation changes – the common source for analysis blocks, before/after
 * comparisons and challenge checks. Recorded therapy phases are authoritative for their medication;
 * medications without any phase fall back to regimens estimated from the intakes.
 */
object TherapyChanges {
    /** A ramp-up end only marks a change when the ramp-up is at least this long. */
    const val RAMP_MIN_DAYS = 7

    /** Phases at most one day apart count as continuous (a dose change, not a stop and a new start), or no intake apart. */
    private fun continues(previous: ScheduleObs, previousEnd: Int, next: ScheduleObs): Boolean =
        next.startDay - previousEnd <= maxOf(2, previous.phase.everyDays)

    fun compute(data: AnalysisData): List<TherapyChange> {
        val changes = mutableListOf<TherapyChange>()
        val byMedication = data.schedules.groupBy { it.medicationId }
        byMedication.forEach { (medicationId, phases) ->
            changes += fromSchedules(medicationId, phases.sortedBy { it.startDay })
        }
        data.trials.forEach { trial -> changes += ofTrial(trial) }
        data.meds.groupBy { it.medicationId }.forEach { (medicationId, intakes) ->
            if (medicationId in byMedication) return@forEach
            val info = data.medications[medicationId] ?: return@forEach
            if (info.asNeeded || info.kind == "EMERGENCY") return@forEach
            for (regimen in Regimens.segments(intakes.map { it.day }.distinct().sorted())) {
                changes += TherapyChange(regimen.first, ChangeKind.START, medicationId, null, 0)
                changes += TherapyChange(regimen.last + 1, ChangeKind.STOP, medicationId, null, 0)
            }
        }
        return changes
    }

    fun fromSchedules(medicationId: String, phases: List<ScheduleObs>): List<TherapyChange> {
        val out = mutableListOf<TherapyChange>()
        phases.forEachIndexed { index, phase ->
            val previous = phases.getOrNull(index - 1)
            val previousEnd = previous?.endDay
            val kind = when {
                previousEnd == null || !continues(previous, previousEnd, phase) -> ChangeKind.START
                !sameLoad(previous, phase) -> ChangeKind.DOSE_CHANGE
                else -> null
            }
            if (kind != null) {
                out += TherapyChange(phase.startDay, kind, medicationId, phase.id, phase.rampUpDays)
                if (phase.rampUpDays >= RAMP_MIN_DAYS) {
                    out += TherapyChange(phase.startDay + phase.rampUpDays, ChangeKind.RAMPED, medicationId, phase.id, phase.rampUpDays)
                }
            }
            val end = phase.endDay ?: return@forEachIndexed
            val next = phases.getOrNull(index + 1)
            if (next == null || !continues(phase, end, next)) {
                out += TherapyChange(end + 1, ChangeKind.STOP, medicationId, phase.id, phase.rampUpDays)
            }
        }
        return out
    }

    /** The plan stays what it is during a trial, but for the days around it the medication is another one. */
    private fun ofTrial(trial: TrialObs): List<TherapyChange> {
        val medication = trial.medicationId ?: return emptyList()
        val (begins, ends) = when (trial.trial.kind) {
            Rules.Trials.MEDICATION -> ChangeKind.START to ChangeKind.STOP
            Rules.Trials.OMIT -> ChangeKind.STOP to ChangeKind.START
            else -> ChangeKind.DOSE_CHANGE to ChangeKind.DOSE_CHANGE
        }
        val days = trial.endDay - trial.startDay + 1
        return listOf(
            TherapyChange(trial.startDay, begins, medication, null, 0, TrialEdge(trial.trial.id, days, end = false)),
            TherapyChange(trial.endDay + 1, ends, medication, null, 0, TrialEdge(trial.trial.id, days, end = true)),
        )
    }

    /** Same daily amount (dose × intakes per day on average); without both values the values themselves must match. */
    private fun sameLoad(a: ScheduleObs, b: ScheduleObs): Boolean {
        val loadA = a.dose?.let { dose -> a.dailyIntakes?.let { it * dose } }
        val loadB = b.dose?.let { dose -> b.dailyIntakes?.let { it * dose } }
        return if (loadA != null && loadB != null) Stats.nearlyEqual(loadA, loadB) else a.dose == b.dose && a.dailyIntakes == b.dailyIntakes
    }
}
