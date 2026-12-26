package com.mcas.core

/**
 * Allowed values and limits of the journal inputs. The server validates with them and clients mirror them, so a
 * form never accepts what the server rejects. Rules of the other modules (labs, challenges, stand test) move here
 * when a client needs them.
 */
object Rules {
    val FOOD_CATEGORIES = setOf("MEAT", "FISH", "DAIRY", "GRAIN", "VEGETABLE", "FRUIT", "SWEET", "OTHER")
    val MEAL_SIZES = setOf("SMALL", "LARGE", "SNACK")
    val MEAL_PREPARATIONS = setOf("FRESH", "LEFTOVER", "PROCESSED", "EATING_OUT")
    val TAG_CATEGORIES = setOf("TRIGGER", "ACTIVITY", "SYMPTOM", "ENVIRONMENT", "OTHER")
    val TOLERANCES = setOf("UNKNOWN", "SAFE", "DOSE_DEPENDENT", "AVOID", "TESTING")
    val MEDICATION_KINDS = setOf("H1", "H2", "STABILIZER", "LEUKOTRIENE", "EMERGENCY", "SUPPLEMENT", "OTHER")

    /** In display order. */
    val ORGAN_SYSTEMS = listOf("SKIN", "GI", "CARDIO", "RESPIRATORY", "NEURO", "MUSCULOSKELETAL", "GENERAL", "OTHER")

    /** Airway and circulation: any such symptom makes a reaction critical (ADR 0008). */
    val CRITICAL_ORGANS = setOf("RESPIRATORY", "CARDIO")

    /**
     * ADR 0008: a reaction of grade 3 or more, or one involving airways or circulation, is to be discussed with a
     * doctor – whatever else was chosen.
     */
    fun discussWithDoctor(grade: Int?, organSystems: Collection<String>): Boolean =
        (grade ?: 0) >= 3 || organSystems.any { it in CRITICAL_ORGANS }

    /** Body positions of a vital sign measurement, in the tie-break order of the primary position. */
    val VITAL_POSITIONS = listOf("SITTING", "SUPINE", "STANDING")

    const val NAME_MAX = 100
    const val COMMENT_MAX = 2000
    const val DAILY_COMMENT_MAX = 5000
    const val MAX_MEAL_FOODS = 100
    const val MAX_SUSPECTS = 50

    /** Usual meals in one evening answer. */
    const val MAX_USUAL_MEALS = 50

    /** A meal entered this close to the time of a usual one stands for it, so the evening answer enters nothing twice. */
    const val USUAL_MEAL_WINDOW_MS = 2 * 60 * 60_000L

    /** Trials (ADR 0025): something for a few days, compared with the days around it. */
    object Trials {
        const val FOOD = "FOOD"

        /** A medication that is not taken otherwise. */
        const val MEDICATION = "MEDICATION"

        /** Another dose of a regular medication. */
        const val DOSE = "DOSE"

        /** Without a regular medication. */
        const val OMIT = "OMIT"

        /** Something in daily life. */
        const val HABIT = "HABIT"
        val KINDS: Set<String> = setOf(FOOD, MEDICATION, DOSE, OMIT, HABIT)

        /** Those that change the regular medication for a while. */
        val OF_MEDICATION: Set<String> = setOf(MEDICATION, DOSE, OMIT)
        const val UNCLEAR = "UNCLEAR"
        private val OF_FOOD = setOf("TOLERATED", "NOT_TOLERATED", UNCLEAR)
        private val OF_ANYTHING_ELSE = setOf("BETTER", "WORSE", "NO_DIFFERENCE", UNCLEAR)

        /** What the person may say in the end. */
        fun verdicts(kind: String): Set<String> = if (kind == FOOD) OF_FOOD else OF_ANYTHING_ELSE

        /** What a verdict makes of the food in the catalogue, on request; an unclear one changes nothing. */
        val TOLERANCES: Map<String, String> = mapOf("TOLERATED" to "SAFE", "NOT_TOLERATED" to "AVOID")
        val DAYS = 1L..90L
        const val AMOUNT_MAX = 100
    }

    /** Every timestamp: 2000-01-01 until 2100-01-01 (epoch ms). */
    val TIMESTAMP = 946_684_800_000L..4_102_444_800_000L
    val DRINK_VOLUME_ML = 1L..5000L
    val CONTAINER_VOLUME_ML = 1L..5000L
    val NIGHT_DRINK_VOLUME_ML = 1L..3000L
    val DOSE = 0.0..1_000_000.0
    val HISTAMINE_LEVEL = 0L..3L
    val SYMPTOM_SEVERITY = 1L..3L
    val SYMPTOM_DURATION_MIN = 1L..(14 * 24 * 60L)
    val EPISODE_GRADE = 1L..4L
    val ENERGY = -3L..3L

    /** The evening answer (ADR 0024), against a usual day: −1 less or better, 0 as usual, 1 more or worse. */
    val DAY_RATING = -1L..1L
    val WEIGHT_KG = 10.0..400.0
    val URINE_VOLUME_ML = 0L..10_000L
    val URINE_SG = 1.0..1.05
    val HEART_RATE = 20L..250L
    val SYSTOLIC = 50L..260L
    val DIASTOLIC = 20L..180L
    val SPO2 = 50L..100L

    /** Standing medication (ADR 0023): how often and for how long. */
    val INTAKES_PER_DAY = 1L..24L
    val EVERY_DAYS = 1L..365L

    /** Days a therapy needs to take effect; the before/after comparison starts after them. */
    val RAMP_UP_DAYS = 0L..180L

    /** The usual ramp-up of a [MEDICATION_KINDS] entry, a proposal for the form that the person can change. */
    fun defaultRampUp(kind: String?): Int = when (kind) {
        "STABILIZER" -> 28
        "LEUKOTRIENE" -> 14
        "H1", "H2" -> 7
        else -> 0
    }

    /** A client may date a new row back, but not ahead of the server clock by more than this. */
    const val MAX_CLOCK_SKEW_MS = 5 * 60_000L

    /**
     * The profile behind report and emergency card (ADR 0015). The person enters everything in it; these are only the
     * limits of the form. Texts are counted after trimming.
     */
    object Profile {
        /** In display order. */
        val DIAGNOSIS_STATUSES = setOf("CONFIRMED", "SUSPECTED")
        val INTOLERANCE_KINDS = setOf("DRUG", "EXCIPIENT", "FOOD", "OTHER")
        val BLOOD_TYPES = setOf("0+", "0-", "A+", "A-", "B+", "B-", "AB+", "AB-")

        const val MAX_DIAGNOSES = 20
        const val MAX_INTOLERANCES = 50
        const val MAX_EMERGENCY_MEDS = 10
        const val MAX_CONTACTS = 10
        const val MAX_DOCTORS = 10

        /** Birth date and date of the emergency plan: from this day until today. */
        const val EARLIEST_DATE = "1900-01-01"

        const val NAME_MAX = 100
        const val DIAGNOSIS_MAX = 200
        const val SINCE_MAX = 30
        const val SUBSTANCE_MAX = 100
        const val REACTION_MAX = 200
        const val MEDICATION_MAX = 100
        const val DOSE_MAX = 100
        const val INSTRUCTIONS_MAX = 500

        /** Name of a contact or a doctor. */
        const val PERSON_MAX = 100
        const val RELATION_MAX = 50
        const val PHONE_MAX = 40
        const val SPECIALTY_MAX = 100
        const val ADDRESS_MAX = 200
        const val PLAN_MAX = 4000
        const val PLAN_AUTHOR_MAX = 100
        const val ANESTHESIA_MAX = 2000
        const val NOTES_MAX = 2000
    }
}
