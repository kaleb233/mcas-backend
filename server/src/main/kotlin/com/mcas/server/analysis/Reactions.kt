package com.mcas.server.analysis

enum class ReactionSource { SYMPTOM, EPISODE, TAG }

/** One observation that something happened (a symptom ≥ threshold, an episode start, a SYMPTOM tag). */
data class ReactionEvent(
    val time: Long,
    val date: String,
    val source: ReactionSource,
    val severity: Int,
    val organSystem: String?,
    val refId: String,
    val episodeId: String? = null,
    /** Time is only the moment of logging (legacy tags) or marked "approximate" by the user. */
    val approximate: Boolean = false,
    /** How long the symptom lasted, if the user said so (symptom entries only). */
    val durationMin: Int? = null,
)

data class EpisodeSpan(val id: String, val date: String, val start: Long, val end: Long?, val grade: Int)

/** Start and end of a symptomatic stretch: an episode (open = 6 h) or a symptom/live tag (+ its duration). */
data class ReactionWindow(val start: Long, val end: Long) {
    fun contains(time: Long): Boolean = time in start..end
}

/** A reaction after clustering: everything that belongs to one flare. */
data class Reaction(
    val start: Long,
    val date: String,
    val events: List<ReactionEvent>,
    val episodeId: String?,
    val grade: Int?,
) {
    val maxSeverity: Int get() = events.maxOfOrNull { it.severity } ?: 0
    val approximate: Boolean get() = events.all { it.approximate }
    val organSystems: Set<String> get() = events.mapNotNull { it.organSystem }.toSet()
}

/**
 * Turns individual events into reactions.
 *
 * - An episode owns every event linked to it or timed from 1 h before its start to 2 h after its
 *   end (an open episode counts as 6 h long).
 * - Other events join the running reaction when they come at most 2 h after the previous event
 *   and at most 6 h after the reaction's start; otherwise they start a new reaction. The cap keeps
 *   a whole bad day from chaining into one reaction.
 */
object Reactions {
    const val HOUR = 60L * 60 * 1000
    const val LINK_GAP_MS = 2 * HOUR
    const val MAX_SPAN_MS = 6 * HOUR
    const val EPISODE_LEAD_MS = 1 * HOUR
    const val EPISODE_TAIL_MS = 2 * HOUR
    const val OPEN_EPISODE_MS = 6 * HOUR
    private const val MINUTE = 60_000L

    /**
     * When something was going on, for questions like "was this value taken during a reaction?"
     * (lab baselines, resting vitals, stand test conditions). Unlike [cluster] it keeps every
     * stretch separately and uses the episode end and symptom duration, not the clustering gaps.
     * Events without a duration last [undatedEventMs].
     */
    fun windows(events: List<ReactionEvent>, episodes: List<EpisodeSpan>, undatedEventMs: Long = 0): List<ReactionWindow> =
        episodes.map { ReactionWindow(it.start, it.end ?: (it.start + OPEN_EPISODE_MS)) } +
            events.map { ReactionWindow(it.time, it.time + (it.durationMin?.let { minutes -> minutes * MINUTE } ?: undatedEventMs)) }

    fun cluster(events: List<ReactionEvent>, episodes: List<EpisodeSpan>): List<Reaction> {
        val reactions = mutableListOf<Reaction>()
        val absorbed = HashSet<ReactionEvent>()
        for (episode in episodes.sortedBy { it.start }) {
            val end = (episode.end ?: (episode.start + OPEN_EPISODE_MS)) + EPISODE_TAIL_MS
            val members = events.filter { event ->
                event !in absorbed &&
                    (event.episodeId == episode.id || (event.time >= episode.start - EPISODE_LEAD_MS && event.time <= end))
            }
            absorbed += members
            val marker = ReactionEvent(
                time = episode.start,
                date = episode.date,
                source = ReactionSource.EPISODE,
                severity = if (episode.grade >= 3) 3 else 2,
                organSystem = null,
                refId = episode.id,
                episodeId = episode.id,
            )
            val start = minOf(episode.start, members.minOfOrNull { it.time } ?: episode.start)
            reactions += Reaction(start, episode.date, listOf(marker) + members, episode.id, episode.grade)
        }

        var current: MutableList<ReactionEvent>? = null
        var clusterStart = 0L
        var last = 0L
        for (event in events.filter { it !in absorbed }.sortedBy { it.time }) {
            val joins = current != null && event.time - last <= LINK_GAP_MS && event.time - clusterStart <= MAX_SPAN_MS
            if (joins) {
                current!!.add(event)
                last = event.time
            } else {
                current?.let { reactions += Reaction(clusterStart, it.first().date, it, null, null) }
                current = mutableListOf(event)
                clusterStart = event.time
                last = event.time
            }
        }
        current?.let { reactions += Reaction(clusterStart, it.first().date, it, null, null) }
        return reactions.sortedBy { it.start }
    }
}

/**
 * Old app versions kept the selected date after midnight, so a wake-up logged at 03:00 got the
 * previous day's date and a timestamp exactly one day early. The entry's createdAt is the real
 * logging time, which exposes the shift. Only rows imported from that app ([origin] `import`) can have the bug:
 * the web app and the mobile client store the right time, also when a night is entered a day later.
 */
object NightNormalization {
    private const val DAY = 24L * 60 * 60 * 1000
    private const val TOLERANCE = 2L * 60 * 60 * 1000
    private const val IMPORTED = "import"

    fun correctedWakeTime(wakeTime: Long, createdAt: Long, origin: String?): Long? {
        if (origin != IMPORTED) return null
        val lag = createdAt - wakeTime
        return if (lag in (DAY - TOLERANCE)..(DAY + TOLERANCE)) wakeTime + DAY else null
    }
}
