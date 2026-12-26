package com.mcas.core.api

import kotlinx.serialization.Serializable

// Trials (ADR 0025): something for a few days, compared with the days around it. The person says what they try and what came
// of it; nothing here is proposed.

@Serializable
data class TrialDto(
    val id: String,
    /** FOOD, MEDICATION (a new one), DOSE (another one of a regular medication), OMIT (without a regular medication) or HABIT. */
    val kind: String,
    /** FOOD */
    val foodItemId: String?,
    /** MEDICATION, DOSE, OMIT */
    val medicationDefId: String?,
    /** HABIT */
    val title: String?,
    /** MEDICATION and DOSE: the one that is tried, in the unit of the medication. */
    val dose: Double?,
    /** MEDICATION: the clock times it is taken at (`HH:mm`, sorted). DOSE: others than usual; empty: the usual ones. */
    val times: List<String>,
    /** MEDICATION: every so many days, counted from the first. */
    val everyDays: Int,
    val startDate: String,
    /** The last day (inclusive), planned or when it was ended. */
    val endDate: String,
    /** From this moment on it counts on its first day (epoch ms): what was due before is as usual. Null: the whole day. */
    val beginsAt: Long?,
    /** The person ended it at this moment of its last day, and what is due after it is as usual. Null: the whole day. */
    val endsAt: Long?,
    /** FOOD: how much, in the person's words. */
    val amount: String?,
    /** FOOD: when it is usually eaten, `HH:mm`. */
    val time: String?,
    /** Its days on which the person did without, sorted. */
    val skippedDates: List<String>,
    /** Only set by the person. FOOD: TOLERATED, NOT_TOLERATED or UNCLEAR; otherwise BETTER, WORSE, NO_DIFFERENCE or UNCLEAR. */
    val verdict: String?,
    /** The person confirmed that a doctor knows (epoch ms); needed after a severe reaction to the same thing. What comes later or gets worse, it does not cover. */
    val safetyConfirmedAt: Long?,
    /**
     * It was planned ahead and does not begin: something severe had happened with the same thing by then, and nobody had
     * confirmed that a doctor knows. Nothing of it counts, until the person gives it another beginning.
     */
    val held: Boolean,
    val comment: String?,
    val rev: Long,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class TrialInput(
    val kind: String,
    val foodItemId: String? = null,
    val medicationDefId: String? = null,
    val title: String? = null,
    val dose: Double? = null,
    /** Left out: as stored. */
    val times: List<String>? = null,
    val everyDays: Int? = null,
    val startDate: String,
    val endDate: String,
    /** Like [endsAt], [safetyConfirmedAt], [safetyConfirmedFor] and [held] only from a phone that syncs; otherwise the server knows when it was started, moved or ended. */
    val beginsAt: Long? = null,
    val endsAt: Long? = null,
    val amount: String? = null,
    /** `HH:mm` */
    val time: String? = null,
    /** Left out: as stored. */
    val skippedDates: List<String>? = null,
    val verdict: String? = null,
    val safetyConfirmedAt: Long? = null,
    /** What the person was told of, as [ChallengeSafetyDto.known]. */
    val safetyConfirmedFor: List<String>? = null,
    val held: Boolean? = null,
    val comment: String? = null,
    val baseRev: Long? = null,
    /** Client-generated UUID of a new row; repeating the create with the same content returns the existing row. */
    val id: String? = null,
    /** When the client created the row (epoch ms), e.g. offline; default: when the server receives it. Only on create. One started on this day begins at this moment. */
    val createdAt: Long? = null,
    /**
     * On create, when the person starts it: checks what is to be checked. Without it the trial is only noted. An update is
     * checked anyway; there it is what the person says after `safety_confirmation_required`, which has a [ChallengeSafetyDto]
     * as its details.
     */
    val start: TrialStartInput? = null,
)

@Serializable
data class TrialStartInput(
    /** The person confirms, right now, that a doctor knows of everything severe about the same thing. */
    val safetyConfirmed: Boolean = false,
    /** What they were shown ([ChallengeSafetyDto.known]): if there is more by now, they are asked once more. Left out: whatever there is. */
    val safetyConfirmedFor: List<String>? = null,
)

@Serializable
data class TrialEndInput(
    /** The last day, not after the one planned; a trial that never was is deleted. If it is today, it ends right now. */
    val lastDate: String,
    val baseRev: Long? = null,
    /** When the person did that (epoch ms); default: now. */
    val at: Long? = null,
)

@Serializable
data class TrialDayInput(
    /** False: the person did without on this day. */
    val done: Boolean,
    val baseRev: Long? = null,
)

@Serializable
data class TrialVerdictInput(
    /** Null takes it back. */
    val verdict: String?,
    val baseRev: Long? = null,
)

/** All trials of the same thing, and what they say together. */
@Serializable
data class TrialGroupDto(
    /** Newest first. */
    val trials: List<TrialDto>,
    /** The one [state] is about: the one that is going on, otherwise one that waits, the next one that is planned, or the newest. */
    val trialId: String,
    /** PLANNED, HELD (see [TrialDto.held]), RUNNING, WAITING (the days to compare with are not over) or OVER. */
    val state: String,
    /** RUNNING: the how many-th day today is. WAITING: how many of the days after it are over. */
    val day: Int? = null,
    /** Of so many. */
    val days: Int? = null,
    /** While it runs or waits: the first day on which it can be compared; null if it never can. */
    val resultOn: String? = null,
    /** False: another trial is too near, or the journal too young. Whatever is still said, the days around it are too few. */
    val comparable: Boolean = true,
    val result: TrialResultDto,
    /** What the person said about the latest one that is over; null: nothing yet. */
    val verdict: String?,
    /** A severe reaction to this thing: to be discussed with a doctor before it is tried again. */
    val safety: ChallengeSafetyDto,
)

@Serializable
data class TrialResultDto(
    /** RUNNING, WAITING, TOO_FEW_DAYS (to compare with), GAPS (too few answers), TOO_LITTLE_HISTORY, WORSE, BETTER or NO_CLEAR_DIFFERENCE. */
    val outcome: String,
    /** The signs that were compared: ENERGY, THIRST, NIGHT, COMPLAINTS; as long as there are too few evening answers only the energy. */
    val signs: List<String> = emptyList(),
    /** Those that tell WORSE or BETTER most, at most two. */
    val leading: List<String> = emptyList(),
    /** Signs that differ clearly on their own. */
    val clear: List<TrialClearSignDto> = emptyList(),
    /** On how many trials it rests. */
    val trials: Int = 0,
)

@Serializable
data class TrialClearSignDto(val sign: String, val worse: Boolean)

/** Everything about the trials of one thing. */
@Serializable
data class TrialReportDto(
    val group: TrialGroupDto,
    /** One for each trial that has begun, newest first. */
    val parts: List<TrialPartDto>,
)

@Serializable
data class TrialPartDto(
    val trialId: String,
    /** From two weeks before to two weeks after, up to today. */
    val days: List<TrialDayValuesDto>,
    val numbers: List<TrialNumbersDto>,
    /** What happened in it and on the day after that belongs into a doctor's hands (grade 3 and more, airways, circulation). */
    val critical: List<SafetyReasonDto>,
    /** What else changed in that time. */
    val others: List<TrialOtherDto>,
    /** On so many of the days it is compared with it was the same: the food was eaten, the medication taken like that, or left out. */
    val alike: Int = 0,
)

@Serializable
data class TrialDayValuesDto(
    val date: String,
    /** BEFORE, TRIAL, SKIPPED, NEXT (the day after, which still belongs to it), AFTER, or LEFT_OUT (belongs to another trial, or right after this one). */
    val part: String,
    val energy: Int?,
    /** -1, 0 or 1 against a usual day; null: not said. */
    val thirst: Int?,
    val night: Int?,
    val complaints: Int?,
)

/** One sign on the days of a trial and on the days it is compared with. */
@Serializable
data class TrialNumbersDto(val sign: String, val trial: TrialSignDaysDto, val around: TrialSignDaysDto)

@Serializable
data class TrialSignDaysDto(
    /** Days about which something was said. */
    val days: Int,
    val mean: Double?,
    /** Days with more (thirst, complaints) or worse (night) than usual; energy: above 0. The nights are those that followed a day of the trial. */
    val more: Int,
    val less: Int,
)

@Serializable
data class TrialOtherDto(
    /** MEDICATION (began, ended or changed), CHALLENGE, or TRIAL: another one on some of the same days. */
    val kind: String,
    val date: String,
    /** The medication, the food or the trial. */
    val refId: String,
    /** TRIAL */
    val trial: TrialDto? = null,
)

/** What is to be known before something is tried. */
@Serializable
data class TrialCheckDto(
    val safety: ChallengeSafetyDto,
    /** How often it was tried already. */
    val trials: Int,
    /** Another trial on some of these days: only one at a time. */
    val overlaps: TrialDto?,
    /** Days since the last trial, if they are fewer than those compared before a trial. */
    val freeDays: Int?,
    /** Days until the next one that is planned, if they are fewer than those compared after a trial. */
    val freeDaysAfter: Int? = null,
    /** A food is being reintroduced step by step. */
    val challenge: Boolean,
)

/** A trial on one of its days. */
@Serializable
data class TrialDayDto(
    val trial: TrialDto,
    val date: String,
    /** 1: the first trial of this thing. */
    val number: Int,
    /** The how many-th day of the trial. */
    val day: Int,
    val days: Int,
    val done: Boolean,
    /** DOSE: the regular medication counts with entries only on that day, and so does the other dose of it. */
    val byHand: Boolean = false,
    /** FOOD: when it was eaten (epoch ms); null without a time, on a day without it, or if it is [logged]. */
    val timestamp: Long?,
    /** FOOD: it is among the meals of the day (or in another trial of it), and they tell when it was eaten. */
    val logged: Boolean = false,
)
