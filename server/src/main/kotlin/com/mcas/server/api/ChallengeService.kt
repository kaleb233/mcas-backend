package com.mcas.server.api

import com.mcas.core.service.EntryService
import com.mcas.core.service.Validation
import com.mcas.core.service.toChallengeDto
import com.mcas.core.service.toFoodDto
import com.mcas.core.api.badRequest
import com.mcas.core.api.notFound
import com.mcas.core.api.conflict
import com.mcas.core.store.string
import com.mcas.server.AppJson
import com.mcas.server.analysis.AnalysisData
import com.mcas.server.analysis.AnalysisService
import com.mcas.server.analysis.ChallengeContext
import com.mcas.server.analysis.ChallengeEvaluator
import com.mcas.server.analysis.MealObs
import com.mcas.core.analysis.Safety
import com.mcas.server.db.Database
import com.mcas.core.store.Row
import com.mcas.core.store.RowStore
import com.mcas.core.store.Stored
import com.mcas.core.store.Tables
import com.mcas.core.store.query
import com.mcas.core.store.queryOne
import kotlinx.serialization.builtins.ListSerializer
import com.mcas.core.store.Sql
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.mcas.core.api.ActiveChallengeDto
import com.mcas.core.api.ApplyVerdictInput
import com.mcas.core.api.ChallengeDto
import com.mcas.core.api.ChallengeEvaluationDto
import com.mcas.core.api.ChallengeInput
import com.mcas.core.api.ChallengePrecheckDto
import com.mcas.core.api.ChallengeSafetyDto
import com.mcas.core.api.ChallengeStepDto
import com.mcas.core.api.FoodDto
import com.mcas.core.api.SafetyReasonDto

/**
 * Food challenges. The server only proposes – step outcomes, the verdict and the food's tolerance are
 * always set by the user (ADR 0008, ADR 0012). Starting a challenge after severe reactions needs an
 * explicit, fresh confirmation that it was discussed with a doctor and is supervised.
 */
class ChallengeService(
    private val db: Database,
    private val store: RowStore,
    private val entries: EntryService,
    private val analysis: AnalysisService,
    private val zone: ZoneId,
) {
    fun list(): List<ChallengeDto> = db.read { conn ->
        store.list(conn, Tables.foodChallenges, "deleted = 0", orderBy = "startDate DESC, rowid DESC").map { it.toChallengeDto() }
    }

    fun create(input: ChallengeInput): ChallengeDto =
        entries.create(Tables.foodChallenges, values(input), prepare = { conn, _ -> prepare(conn, input, null) }, id = input.id, createdAt = input.createdAt) {
            it.toChallengeDto()
        }

    fun update(id: String, input: ChallengeInput): ChallengeDto =
        entries.update(Tables.foodChallenges, id, input.baseRev, values(input), prepare = { conn, current -> prepare(conn, input, current) }) {
            it.toChallengeDto()
        }

    fun evaluation(id: String): ChallengeEvaluationDto {
        val challenge = db.read { conn -> store.get(conn, Tables.foodChallenges, id) }?.takeUnless { it.deleted }?.toChallengeDto()
            ?: notFound("food_challenges/$id")
        return evaluate(challenge)
    }

    /** Preconditions and safety for a challenge that is not saved yet (assistant). */
    fun precheck(foodId: String, startDate: String): ChallengePrecheckDto {
        val start = Validation.date(startDate, "startDate")
        val alive = db.read { conn -> conn.queryOne("SELECT 1 FROM food_items WHERE id = ? AND deleted = 0", foodId) { true } } == true
        if (!alive) notFound("food_items/$foodId")
        val draft = ChallengeDto("", foodId, start, "PLANNED", DEFAULT_HOURS, emptyList(), null, null, null, 0, 0, 0)
        val result = evaluate(draft)
        return ChallengePrecheckDto(result.preconditions, result.safety, db.read(::activeId))
    }

    /** Copies the confirmed verdict into the food's tolerance – only on this explicit request. */
    fun applyVerdict(id: String, input: ApplyVerdictInput): FoodDto {
        val challenge = db.read { conn -> store.get(conn, Tables.foodChallenges, id) }?.takeUnless { it.deleted } ?: notFound("food_challenges/$id")
        val tolerance = toleranceFor(challenge) ?: conflict("no_verdict", "no confirmed verdict that maps to a tolerance")
        val foodId = challenge.data["foodItemId"] as String
        return entries.update(Tables.foodItems, foodId, input.foodBaseRev, mapOf("tolerance" to tolerance), prepare = { conn, _ ->
            val fresh = store.get(conn, Tables.foodChallenges, id)
            if (fresh == null || fresh.deleted || toleranceFor(fresh) != tolerance) conflict("stale", "the challenge changed in the meantime")
            emptyMap()
        }) { it.toFoodDto() }
    }

    /** The running challenge for the overview, if any. */
    fun activeSummary(): ActiveChallengeDto? {
        val active = db.read { conn ->
            store.list(conn, Tables.foodChallenges, "deleted = 0 AND status = 'ACTIVE'", orderBy = "startDate DESC").firstOrNull()
        }?.toChallengeDto() ?: return null
        val result = evaluate(active)
        val next = result.nextStepIndex?.let { active.steps[it] }
        return ActiveChallengeDto(
            id = active.id,
            foodItemId = active.foodItemId,
            stage = result.stage,
            nextStepIndex = result.nextStepIndex,
            nextStepDate = next?.let { LocalDate.parse(active.startDate).plusDays(it.dayOffset.toLong()).toString() },
            nextStepAmount = next?.amount,
            observationEnd = result.observationEnd,
            abortRecommended = result.abortRecommended,
            safetyRequired = result.safety.required,
            confounders = result.confounders.size,
        )
    }

    private fun evaluate(challenge: ChallengeDto): ChallengeEvaluationDto {
        val watch = analysis.watchList()
        val now = store.now()
        return db.read { conn ->
            val start = LocalDate.parse(challenge.startDate)
            val horizon = challenge.observationHours / 24L + 2
            val lastPlanned = start.plusDays((challenge.steps.maxOfOrNull { it.dayOffset } ?: 0).toLong() + horizon)
            val linkedMeals = linkedMeals(conn, challenge)
            val lastExposure = (challenge.steps.mapNotNull { it.time } + linkedMeals.values.map { it.time }).maxOrNull()
                ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate().plusDays(horizon) }
            val to = listOfNotNull(lastPlanned, lastExposure).max()
            val from = start.minusDays(LOOKBACK_DAYS)
            val data = AnalysisData.load(conn, zone, from, to, now)
            val reasons = Safety.reasons(conn, challenge.foodItemId, zone)
            val firstEaten = conn.query(
                "SELECT x.foodItemId, MIN(m.timestamp) FROM meal_food_cross_ref x JOIN meal_entries m ON m.id = x.mealEntryId WHERE m.deleted = 0 GROUP BY x.foodItemId",
            ) { it.string(1) to it.getLong(2) }.toMap()
            val others = store.list(conn, Tables.foodChallenges, "deleted = 0 AND id <> ?", listOf(challenge.id)).map { it.toChallengeDto() }
            val result = ChallengeEvaluator(challenge, data, ChallengeContext(firstEaten, watch, others, linkedMeals), now).evaluate()
            ChallengeEvaluationDto(
                challenge = challenge,
                stage = result.stage,
                nextStepIndex = result.nextStepIndex,
                observationEnd = result.observationEnd,
                steps = result.steps,
                preconditions = result.preconditions,
                confounders = result.confounders,
                safety = safetyDto(reasons, challenge.safetyConfirmedAt),
                abortRecommended = result.abortRecommended,
                suggestedVerdict = result.suggestedVerdict,
                suggestionReasons = result.suggestionReasons,
                foodMeals = result.foodMeals,
            )
        }
    }

    private fun safetyDto(reasons: List<Safety.Reason>, confirmedAt: Long?) = ChallengeSafetyDto(
        required = reasons.isNotEmpty(),
        confirmed = reasons.isNotEmpty() && Safety.confirmed(reasons, confirmedAt),
        reasons = reasons.map { SafetyReasonDto(it.kind, it.time, it.date, it.grade, it.organSystems, it.delayMin, it.episodeId, it.challengeId) },
    )

    private fun linkedMeals(conn: Sql, challenge: ChallengeDto): Map<String, MealObs> {
        val ids = challenge.steps.mapNotNull { it.mealEntryId }.distinct()
        if (ids.isEmpty()) return emptyMap()
        val meals = store.list(conn, Tables.mealEntries, "deleted = 0 AND id IN (${ids.joinToString(",") { "?" }})", ids)
        return meals.associate { meal ->
            val time = meal.data["timestamp"] as Long
            meal.id to MealObs(meal.id, -1, time, meal.foodIds.orEmpty(), meal.data["preparation"] as String?)
        }
    }

    private fun activeId(conn: Sql): String? =
        conn.query("SELECT id FROM food_challenges WHERE deleted = 0 AND status = 'ACTIVE' ORDER BY startDate DESC") { it.getString(1) }.firstOrNull()

    // ---- Validation ------------------------------------------------------------------------

    private fun values(input: ChallengeInput): Row {
        val status = Validation.oneOf(input.status, "status", STATUSES)!!
        val verdict = Validation.oneOf(input.verdict, "verdict", VERDICTS, nullable = true)
        if (verdict != null && status !in FINISHED) badRequest("validation", "a verdict needs a finished challenge")
        if (status == "DONE" && verdict == null) badRequest("validation", "a finished challenge needs a verdict")
        if (input.steps.isEmpty() || input.steps.size > MAX_STEPS) badRequest("validation", "1-$MAX_STEPS steps are required")
        val linked = input.steps.mapNotNull { it.mealEntryId }
        if (linked.size != linked.distinct().size) badRequest("validation", "a meal can belong to one step only")
        var previousOffset = 0
        val steps = input.steps.map { step ->
            Validation.range(step.dayOffset.toLong(), "dayOffset", 0, MAX_OFFSET)
            if (step.dayOffset < previousOffset) badRequest("validation", "steps must be ordered by day")
            previousOffset = step.dayOffset
            ChallengeStepDto(
                dayOffset = step.dayOffset,
                amount = Validation.text(step.amount, "amount", 100, required = true)!!,
                mealEntryId = step.mealEntryId,
                time = step.time?.let { Validation.timestamp(it, "time") },
                outcome = Validation.oneOf(step.outcome, "outcome", OUTCOMES, nullable = true),
                note = Validation.text(step.note, "note", 500),
            )
        }
        return mapOf(
            "foodItemId" to input.foodItemId,
            "startDate" to Validation.date(input.startDate, "startDate"),
            "status" to status,
            "observationHours" to Validation.range(input.observationHours.toLong(), "observationHours", 24, 168),
            "steps" to AppJson.encodeToJsonElement(ListSerializer(ChallengeStepDto.serializer()), steps),
            "verdict" to verdict,
            "comment" to Validation.text(input.comment, "comment", 2000),
        )
    }

    /**
     * Runs inside the write transaction: new meal links must be alive and contain the food (links that
     * did not change may have broken since, e.g. after a re-import), only one challenge may be active,
     * and starting needs a fresh safety confirmation when the food is a safety case.
     */
    private fun prepare(conn: Sql, input: ChallengeInput, current: Stored?): Row {
        val previous = current?.toChallengeDto()
        input.steps.forEachIndexed { index, step ->
            val mealId = step.mealEntryId ?: return@forEachIndexed
            if (previous?.steps?.getOrNull(index)?.mealEntryId == mealId) return@forEachIndexed
            val alive = conn.queryOne("SELECT 1 FROM meal_entries WHERE id = ? AND deleted = 0", mealId) { true } == true
            if (!alive) badRequest("validation", "meal $mealId does not exist")
            val contains = conn.queryOne(
                "SELECT 1 FROM ${Tables.MEAL_FOODS} WHERE mealEntryId = ? AND foodItemId = ?", mealId, input.foodItemId,
            ) { true } == true
            if (!contains) badRequest("validation", "meal $mealId does not contain the challenged food")
        }
        val starting = input.status == "ACTIVE" && previous?.status != "ACTIVE"
        if (input.status == "ACTIVE") {
            val other = conn.queryOne(
                "SELECT id FROM food_challenges WHERE deleted = 0 AND status = 'ACTIVE' AND id <> ?", current?.id ?: "",
            ) { it.getString(1) }
            if (other != null) conflict("challenge_active", "another challenge is active")
        }
        val reasons = Safety.reasons(conn, input.foodItemId, zone)
        val latest = reasons.maxOfOrNull { it.time }
        val kept = previous?.safetyConfirmedAt?.takeIf { previous.foodItemId == input.foodItemId && (latest == null || it >= latest) }
        val confirmedAt = if (input.safetyConfirmed) kept ?: store.now() else null
        if (starting && reasons.isNotEmpty() && !Safety.confirmed(reasons, confirmedAt)) {
            conflict("safety_confirmation_required", "discuss with a doctor and confirm before starting")
        }
        return mapOf("safetyConfirmedAt" to confirmedAt)
    }

    private fun toleranceFor(challenge: Stored): String? {
        if (challenge.data["status"] !in FINISHED) return null
        return TOLERANCE_OF_VERDICT[challenge.data["verdict"] as String?]
    }

    companion object {
        const val DEFAULT_HOURS = 72
        private const val MAX_STEPS = 10
        private const val MAX_OFFSET = 90L
        private const val LOOKBACK_DAYS = 90L
        val STATUSES = setOf("PLANNED", "ACTIVE", "DONE", "ABORTED")
        private val FINISHED = setOf("DONE", "ABORTED")
        val VERDICTS = setOf("TOLERATED", "DOSE_DEPENDENT", "NOT_TOLERATED", "UNCLEAR")
        val OUTCOMES = setOf("NONE", "MILD", "REACTION", "SEVERE", "UNCLEAR")
        /** UNCLEAR maps to nothing: an unclear test must not change the catalog. */
        val TOLERANCE_OF_VERDICT = mapOf("TOLERATED" to "SAFE", "DOSE_DEPENDENT" to "DOSE_DEPENDENT", "NOT_TOLERATED" to "AVOID")
    }
}
