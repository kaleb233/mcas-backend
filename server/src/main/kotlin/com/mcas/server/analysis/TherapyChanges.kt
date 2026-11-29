package com.mcas.server.analysis

enum class ChangeKind { START, DOSE_CHANGE, STOP, RAMPED }

/** A change of a regular medication on [day] (index into the analysis range; may lie outside it). */
data class TherapyChange(
    val day: Int,
    val kind: ChangeKind,
    val medicationId: String,
    /** The phase that starts (START, DOSE_CHANGE, RAMPED) or ends (STOP); null for an estimated regimen. */
    val scheduleId: String?,
    /** Ramp-up after a start or dose change, wash-out after a stop (days). */
    val rampUpDays: Int,
) {
    val estimated: Boolean get() = scheduleId == null
}

/**
 * Where the medication situation changes – the common source for analysis blocks, before/after
 * comparisons and challenge checks. Recorded therapy phases are authoritative for their medication;
 * medications without any phase fall back to regimens estimated from the intakes.
 */
object TherapyChanges {
    /** A ramp-up end only marks a change when the ramp-up is at least this long. */
    const val RAMP_MIN_DAYS = 7

    /** Phases at most one day apart count as continuous (a dose change, not a stop and a new start). */
    private const val CONTINUOUS_GAP = 2

    fun compute(data: AnalysisData): List<TherapyChange> {
        val changes = mutableListOf<TherapyChange>()
        val byMedication = data.schedules.groupBy { it.medicationId }
        byMedication.forEach { (medicationId, phases) -> changes += fromSchedules(medicationId, phases.sortedBy { it.startDay }) }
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
            val continues = previousEnd != null && phase.startDay - previousEnd <= CONTINUOUS_GAP
            val kind = when {
                !continues -> ChangeKind.START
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
            if (next == null || next.startDay - end > CONTINUOUS_GAP) {
                out += TherapyChange(end + 1, ChangeKind.STOP, medicationId, phase.id, phase.rampUpDays)
            }
        }
        return out
    }

    /** Same daily amount (dose × times per day); without both values the pair itself must match. */
    private fun sameLoad(a: ScheduleObs, b: ScheduleObs): Boolean {
        val loadA = if (a.dose != null && a.timesPerDay != null) a.dose * a.timesPerDay else null
        val loadB = if (b.dose != null && b.timesPerDay != null) b.dose * b.timesPerDay else null
        return if (loadA != null && loadB != null) Stats.nearlyEqual(loadA, loadB) else a.dose == b.dose && a.timesPerDay == b.timesPerDay
    }
}
