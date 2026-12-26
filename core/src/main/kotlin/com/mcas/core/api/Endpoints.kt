package com.mcas.core.api

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.serializer

/** Every operation of the REST API (see [Endpoint]). Paths are absolute; `{name}` marks a path parameter. */
object Endpoints {
    private val registry = mutableListOf<Endpoint<*, *>>()

    /** All endpoints in declaration order. */
    val all: List<Endpoint<*, *>> get() = registry

    private fun <I, O> define(
        method: Method,
        path: String,
        summary: String,
        tag: String,
        access: Access,
        request: Body<I>,
        response: Body<O>,
        status: Int,
        query: List<QueryParam>,
        errors: List<String>,
    ): Endpoint<I, O> = Endpoint(method, path, summary, tag, access, request, response, status, query, errors).also { registry += it }

    private inline fun <reified T> json(): Body<T> = Body.Json(serializer<T>())

    private inline fun <reified O> get(
        path: String,
        summary: String,
        tag: String,
        access: Access = Access.USER,
        query: List<QueryParam> = emptyList(),
        errors: List<String> = emptyList(),
    ) = define(Method.GET, path, summary, tag, access, Body.None, json<O>(), 200, query, errors)

    private fun download(
        path: String,
        summary: String,
        tag: String,
        contentType: String,
        access: Access = Access.USER,
        query: List<QueryParam> = emptyList(),
        errors: List<String> = emptyList(),
    ) = define(Method.GET, path, summary, tag, access, Body.None, Body.Raw(contentType), 200, query, errors)

    private inline fun <reified I, reified O> send(
        method: Method,
        path: String,
        summary: String,
        tag: String,
        status: Int = 200,
        access: Access = Access.USER,
        query: List<QueryParam> = emptyList(),
        errors: List<String> = emptyList(),
    ): Endpoint<I, O> {
        val request: Body<I> = if (I::class == Unit::class) Body.None as Body<I> else json<I>()
        val response: Body<O> = if (O::class == Unit::class) Body.None as Body<O> else json<O>()
        return define(method, path, summary, tag, access, request, response, if (O::class == Unit::class) 204 else status, query, errors)
    }

    private inline fun <reified O> upload(
        path: String,
        summary: String,
        tag: String,
        status: Int,
        access: Access,
        query: List<QueryParam>,
        errors: List<String>,
    ) = define(Method.POST, path, summary, tag, access, Body.Raw(OCTET_STREAM), json<O>(), status, query, errors)

    private inline fun <reified I, reified D> crud(path: String, name: String, tag: String, errors: List<String> = emptyList()) = Crud(
        create = send<I, D>(Method.POST, path, "Create a $name", tag, status = 201, errors = errors + CREATE_ERRORS),
        update = send<I, D>(Method.PUT, "$path/{id}", "Update a $name (send baseRev)", tag, errors = errors + UPDATE_ERRORS),
        delete = send<Unit, Unit>(
            Method.DELETE, "$path/{id}", "Delete a $name (tombstone)", tag,
            query = listOf(BASE_REV), errors = UPDATE_ERRORS + listOf(ErrorCodes.IN_USE),
        ),
    )

    private const val OCTET_STREAM = "application/octet-stream"

    private val FROM = QueryParam("from", ParamType.DATE, description = "First day (YYYY-MM-DD)")
    private val TO = QueryParam("to", ParamType.DATE, description = "Last day (YYYY-MM-DD)")
    private val BASE_REV = QueryParam("baseRev", ParamType.LONG, required = true, description = "The rev the client last saw")
    private val ANALYSIS = listOf(
        FROM,
        TO,
        QueryParam("window", description = "Hours after the exposure", allowed = listOf("0-2", "2-8", "0-8", "8-24", "0-24", "24-72")),
        QueryParam("sources", description = "Comma-separated reaction sources: symptoms, episodes, tags"),
        QueryParam("minSeverity", ParamType.INT, description = "Lowest symptom severity that counts (1-3, default 2)"),
        QueryParam("days", ParamType.INT, description = "Days back from the end when from is not given"),
    )
    private val CREATE_ERRORS = listOf(ErrorCodes.ID_CONFLICT, ErrorCodes.DELETED)
    private val UPDATE_ERRORS = listOf(ErrorCodes.BASE_REV_REQUIRED, ErrorCodes.STALE)

    // ---- Server and account --------------------------------------------------------------

    val info = get<InfoDto>("/api/info", "Server name, version, API level, time zone, upload limit", "Server", Access.PUBLIC)
    val openApi = get<JsonObject>("/api/openapi.json", "This API as an OpenAPI 3.1 document", "Server", Access.PUBLIC)
    val setup = send<CredentialsInput, UserDto>(
        Method.POST, "/api/setup", "Create the one account (only while none exists); sets the session cookie", "Account",
        status = 201, access = Access.PUBLIC, errors = listOf(ErrorCodes.SETUP_DONE, ErrorCodes.PASSWORD_TOO_SHORT),
    )
    val login = send<CredentialsInput, UserDto>(
        Method.POST, "/api/auth/login", "Log in; sets the session cookie", "Account",
        access = Access.PUBLIC, errors = listOf(ErrorCodes.INVALID_CREDENTIALS, ErrorCodes.RATE_LIMITED),
    )
    val logout = send<Unit, Unit>(Method.POST, "/api/auth/logout", "End the session", "Account", access = Access.PUBLIC)
    val me = get<UserDto>("/api/auth/me", "The logged-in user", "Account")
    val changePassword = send<PasswordChangeInput, Unit>(
        Method.POST, "/api/auth/password", "Change the password; ends all other sessions", "Account",
        access = Access.SESSION, errors = listOf(ErrorCodes.INVALID_CREDENTIALS, ErrorCodes.PASSWORD_TOO_SHORT),
    )

    // ---- Devices -------------------------------------------------------------------------

    val createPairingCode = send<Unit, PairingCodeDto>(
        Method.POST, "/api/devices/pairing", "A new one-time pairing code (10 minutes); older unused codes stop working", "Devices",
        status = 201, access = Access.SESSION,
    )
    val pair = send<PairInput, PairResultDto>(
        Method.POST, "/api/devices/pair", "Pair a device with a pairing code; answers with the device token", "Devices",
        status = 201, access = Access.PUBLIC, errors = listOf(ErrorCodes.INVALID_CODE, ErrorCodes.RATE_LIMITED),
    )
    val deviceList = get<List<DeviceDto>>("/api/devices", "Paired devices", "Devices", Access.SESSION)
    val revokeDevice = send<Unit, Unit>(Method.DELETE, "/api/devices/{id}", "Disconnect a device; its token stops working at once", "Devices", access = Access.SESSION)
    val thisDevice = get<DeviceDto>("/api/devices/me", "The calling device", "Devices", Access.DEVICE)
    val unpair = send<Unit, Unit>(Method.DELETE, "/api/devices/me", "Disconnect the calling device", "Devices", access = Access.DEVICE)

    val events = download(
        "/api/events", "Live updates as server-sent events: ready, change (ChangeEventDto), reset (reload everything), ping",
        "Devices", "text/event-stream",
    )

    // ---- Sync ----------------------------------------------------------------------------

    val syncChanges = get<SyncPageDto>(
        "/api/sync/changes", "Rows written since a cursor, for a phone that keeps its own database", "Sync", Access.DEVICE,
        query = listOf(
            QueryParam("since", ParamType.LONG, required = true, description = "Cursor of the last page; 0 loads everything"),
            QueryParam("mark", description = "Mark of the last answer; left out only before the first one"),
            QueryParam("tables", required = true, description = "Comma-separated kinds of rows the phone keeps, e.g. drink_entries"),
            QueryParam("limit", ParamType.INT, description = "Rows per page (1-1000, default 500)"),
        ),
        errors = listOf(ErrorCodes.EPOCH_CHANGED),
    )
    val syncPush = send<SyncPushInput, SyncPushResultDto>(
        Method.POST, "/api/sync/push", "Changes made on a phone; each one counts only if it is based on the row's current rev", "Sync",
        access = Access.DEVICE, errors = listOf(ErrorCodes.EPOCH_CHANGED),
    )

    // ---- Journal -------------------------------------------------------------------------

    val days = get<List<DaySummaryDto>>("/api/days", "One summary per day with data (default: the last 30 days)", "Journal", query = listOf(FROM, TO))
    val day = get<DayDetailDto>("/api/days/{date}", "All entries of one day", "Journal")
    val patchDailyLog = send<JsonObject, DailyLogDto>(
        Method.PATCH, "/api/daily-logs/{date}", "Set single check-in fields of a day (JSON null clears a field)", "Journal",
        query = listOf(QueryParam("baseRev", ParamType.LONG, description = "Rev the change is based on (0: no check-in yet); without the merge header a newer check-in is refused as stale")),
        errors = listOf(ErrorCodes.STALE),
    )
    val evening = send<EveningInput, EveningDto>(
        Method.PUT, "/api/days/{date}/evening", "How a day compared with usual ones, and the usual meals to enter; repeating it changes nothing", "Journal",
        errors = listOf(ErrorCodes.STALE),
    )
    val enterUsualMeal = send<UsualMealEntryInput, MealDto>(
        Method.POST, "/api/usual-meals/{id}/entries", "Enter a usual meal on a day; answers with the entry that is there already, if any", "Journal",
        errors = listOf(ErrorCodes.DELETED),
    )
    val drinks = crud<DrinkInput, DrinkDto>("/api/drinks", "drink", "Journal")
    val meals = crud<MealInput, MealDto>("/api/meals", "meal", "Journal")
    val medicationEntries = crud<MedicationEntryInput, MedicationEntryDto>("/api/medication-entries", "medication intake", "Journal")
    val dayTags = crud<DayTagInput, DayTagDto>("/api/day-tags", "day tag", "Journal")
    val nightEntries = crud<NightEntryInput, NightEntryDto>("/api/night-entries", "night wake-up", "Journal")
    val symptomEntries = crud<SymptomEntryInput, SymptomEntryDto>("/api/symptom-entries", "symptom entry", "Journal")
    val episodes = crud<EpisodeInput, EpisodeDto>("/api/episodes", "reaction (episode)", "Journal")
    val episodeList = get<List<EpisodeSummaryDto>>(
        "/api/episodes", "Reactions with their symptoms and medications (default: the last 365 days)", "Journal", query = listOf(FROM, TO),
    )
    val timeline = get<TimelineDto>(
        "/api/timeline", "Everything in a time window of at most 15 days", "Journal",
        query = listOf(
            QueryParam("from", ParamType.LONG, required = true, description = "Start (epoch ms)"),
            QueryParam("to", ParamType.LONG, required = true, description = "End (epoch ms)"),
        ),
    )

    // ---- Analysis ------------------------------------------------------------------------

    val triggers = get<TriggerReportDto>("/api/analysis/triggers", "Trigger candidates with evidence", "Analysis", query = ANALYSIS)
    val trigger = get<TriggerDetailDto>("/api/analysis/triggers/{key}", "One trigger candidate in detail", "Analysis", query = ANALYSIS)
    val dayAnalysis = get<DayReportDto>(
        "/api/analysis/days", "Day features compared with reaction days or energy lows", "Analysis",
        query = ANALYSIS + QueryParam("outcome", allowed = listOf("reaction", "energy"), description = "Default reaction"),
    )
    val correlations = get<CorrelationReportDto>("/api/analysis/correlations", "Correlations between daily series", "Analysis", query = ANALYSIS)
    val foodStats = get<FoodStatsDto>("/api/analysis/foods", "How often each food was eaten and followed by a reaction", "Analysis")
    val therapy = get<TherapyReportDto>("/api/analysis/medications", "Therapy phases with adherence and before/after", "Analysis")
    val overview = get<OverviewDto>("/api/overview", "Key figures of the last 7 days, recent reactions, hints, active challenge", "Analysis")

    // ---- Food challenges -----------------------------------------------------------------

    val challengeList = get<List<ChallengeDto>>("/api/challenges", "All food challenges", "Challenges")
    val challengePrecheck = get<ChallengePrecheckDto>(
        "/api/challenges/precheck", "Preconditions and safety check before a challenge", "Challenges",
        query = listOf(
            QueryParam("foodId", required = true, description = "Food to challenge"),
            QueryParam("startDate", ParamType.DATE, required = true, description = "Planned start"),
        ),
    )
    val challenges = crud<ChallengeInput, ChallengeDto>(
        "/api/challenges", "food challenge", "Challenges",
        errors = listOf(ErrorCodes.CHALLENGE_ACTIVE, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED),
    )
    val challengeEvaluation = get<ChallengeEvaluationDto>("/api/challenges/{id}/evaluation", "Evaluation of a challenge (never writes)", "Challenges")
    val applyVerdict = send<ApplyVerdictInput, FoodDto>(
        Method.POST, "/api/challenges/{id}/apply-verdict", "Take the user's verdict over as the food's tolerance", "Challenges",
        errors = listOf(ErrorCodes.NO_VERDICT, ErrorCodes.STALE),
    )

    // ---- Trials --------------------------------------------------------------------------

    val trialList = get<List<TrialGroupDto>>("/api/trials", "All trials by what is tried, the latest first, and what they say together", "Trials")
    val trials = crud<TrialInput, TrialDto>(
        "/api/trials", "trial", "Trials",
        errors = listOf(ErrorCodes.TRIAL_OVERLAP, ErrorCodes.TRIAL_PLAN, ErrorCodes.SAFETY_CONFIRMATION_REQUIRED),
    )
    val trialCheck = get<TrialCheckDto>(
        "/api/trials/check", "What is to be known before something is tried (never writes)", "Trials",
        query = listOf(
            QueryParam("kind", required = true, allowed = listOf("FOOD", "MEDICATION", "DOSE", "OMIT", "HABIT")),
            QueryParam("foodItemId"), QueryParam("medicationDefId"), QueryParam("title"), QueryParam("dose"),
            QueryParam("startDate", ParamType.DATE, required = true), QueryParam("endDate", ParamType.DATE, required = true),
        ),
    )
    val trialReport = get<TrialReportDto>("/api/trials/{id}/report", "A trial and all others of the same thing, day by day and compared with the days around them", "Trials")
    val endTrial = send<TrialEndInput, TrialDto>(
        Method.POST, "/api/trials/{id}/end", "End a trial before the day planned", "Trials",
        errors = listOf(ErrorCodes.STALE),
    )
    val setTrialDay = send<TrialDayInput, TrialDto>(
        Method.PUT, "/api/trials/{id}/days/{date}", "Say that the person did without on a day of the trial, or not", "Trials",
        errors = listOf(ErrorCodes.STALE),
    )
    val setTrialVerdict = send<TrialVerdictInput, TrialDto>(
        Method.PUT, "/api/trials/{id}/verdict", "What the person says came of a trial that is over", "Trials",
        errors = listOf(ErrorCodes.STALE),
    )
    val applyTrialVerdict = send<ApplyVerdictInput, FoodDto>(
        Method.POST, "/api/trials/{id}/apply-verdict", "Take the person's verdict over as the food's tolerance", "Trials",
        errors = listOf(ErrorCodes.NO_VERDICT, ErrorCodes.STALE),
    )

    // ---- Catalogues ----------------------------------------------------------------------

    val catalog = get<CatalogDto>("/api/catalog", "All catalogues, archived entries included", "Catalog")
    val containers = crud<ContainerInput, ContainerDto>("/api/containers", "container", "Catalog")
    val foods = crud<FoodInput, FoodDto>("/api/foods", "food", "Catalog")
    val tags = crud<TagInput, TagDto>("/api/tags", "tag", "Catalog")
    val medications = crud<MedicationDefInput, MedicationDefDto>("/api/medications", "medication", "Catalog")
    val symptoms = crud<SymptomDefInput, SymptomDefDto>("/api/symptoms", "symptom", "Catalog")
    val usualMeals = crud<UsualMealInput, UsualMealDto>("/api/usual-meals", "usual meal", "Catalog")

    // ---- Therapy phases ------------------------------------------------------------------

    val scheduleList = get<List<ScheduleDto>>("/api/medication-schedules", "All therapy phases", "Therapy")
    val scheduleSuggestions = get<List<ScheduleSuggestionDto>>(
        "/api/medication-schedules/suggestions", "Regular regimens found in the intake history", "Therapy",
    )
    val schedules = crud<ScheduleInput, ScheduleDto>("/api/medication-schedules", "therapy phase", "Therapy", errors = listOf(ErrorCodes.SCHEDULE_OVERLAP))
    val changeSchedule = send<ScheduleChangeInput, ScheduleDto>(
        Method.POST, "/api/medication-schedules/{id}/change", "End a phase and start the next one with a new dose or other times, for good or up to a day", "Therapy",
        status = 201, errors = listOf(ErrorCodes.STALE, ErrorCodes.SCHEDULE_OVERLAP),
    )
    val stopMedication = send<ScheduleStopInput, List<ScheduleDto>>(
        Method.POST, "/api/medications/{id}/stop", "Switch a regular medication off, until a day or until further notice; answers with its phases", "Therapy",
        errors = listOf(ErrorCodes.STALE),
    )
    val resumeMedication = send<ScheduleResumeInput, List<ScheduleDto>>(
        Method.POST, "/api/medications/{id}/resume", "Switch a regular medication on again; answers with its phases", "Therapy",
        errors = listOf(ErrorCodes.STALE),
    )
    val saveIntakeException = send<IntakeExceptionInput, IntakeExceptionDto>(
        Method.PUT, "/api/intake-exceptions", "Note that a planned intake was left out or had another dose (baseRev 0: nothing noted yet)", "Therapy",
        errors = listOf(ErrorCodes.STALE),
    )

    // ---- Labs ----------------------------------------------------------------------------

    val labTests = crud<LabTestInput, LabTestDto>("/api/lab-tests", "lab test", "Labs")
    val labResultList = get<List<LabResultDto>>(
        "/api/lab-results", "Lab values, optionally filtered", "Labs",
        query = listOf(QueryParam("testId"), QueryParam("episodeId"), FROM, TO),
    )
    val labResultBatch = send<LabResultBatchInput, List<LabResultDto>>(
        Method.POST, "/api/lab-results/batch", "All values of one report, saved together or not at all", "Labs", status = 201,
    )
    val labResults = crud<LabResultInput, LabResultDto>("/api/lab-results", "lab value", "Labs")
    val labReport = get<LabReportDto>("/api/labs/report", "Series per test, reference flags and the tryptase rule", "Labs")

    // ---- Vital signs and stand tests -----------------------------------------------------

    val vitals = crud<VitalInput, VitalDto>("/api/vitals", "vital sign measurement", "Vitals")
    val vitalsReport = get<VitalsReportDto>("/api/vitals/report", "Measurements and resting values per day and position", "Vitals", query = listOf(FROM, TO))
    val standTestList = get<List<StandTestItemDto>>("/api/stand-tests", "Stand tests with their short result", "Vitals", query = listOf(FROM, TO))
    val standTestPrecheck = get<StandTestPrecheckDto>("/api/stand-tests/precheck", "Recent reactions before a guided stand test", "Vitals")
    val standTests = crud<StandTestInput, StandTestDto>("/api/stand-tests", "stand test", "Vitals")
    val standTestEvaluation = get<StandTestEvaluationDto>("/api/stand-tests/{id}/evaluation", "Evaluation of a stand test", "Vitals")

    // ---- Documents and photos ------------------------------------------------------------

    val attachmentList = get<List<AttachmentDto>>(
        "/api/attachments", "Documents and photos, optionally filtered", "Files",
        query = listOf(
            QueryParam("episodeId"), QueryParam("challengeId"), QueryParam("date", ParamType.DATE), FROM, TO,
            QueryParam("kind", allowed = listOf("PHOTO", "DOCUMENT")),
        ),
    )
    val uploadAttachment = upload<AttachmentDto>(
        "/api/attachments", "Upload a photo or document (the raw file is the body)", "Files", 201, Access.USER,
        query = listOf(
            QueryParam("id", description = "Client-generated UUID; repeating an upload with the same id and file is a no-op"),
            QueryParam("fileName", required = true),
            QueryParam("kind", allowed = listOf("PHOTO", "DOCUMENT")),
            QueryParam("docType", allowed = listOf("LETTER", "LAB_REPORT", "FINDING", "PRESCRIPTION", "OTHER")),
            QueryParam("date", ParamType.DATE, required = true),
            QueryParam("timestamp", ParamType.LONG, description = "Capture time (epoch ms); a JPEG's EXIF time wins"),
            QueryParam("episodeId"),
            QueryParam("challengeId"),
        ),
        errors = listOf(ErrorCodes.FILE_TOO_LARGE, ErrorCodes.UNSUPPORTED_FILE_TYPE, ErrorCodes.STORAGE_FULL, ErrorCodes.ID_CONFLICT, ErrorCodes.DELETED),
    )
    val updateAttachment = send<AttachmentInput, AttachmentDto>(
        Method.PUT, "/api/attachments/{id}", "Update title, type, date and links of a file (send baseRev)", "Files", errors = UPDATE_ERRORS,
    )
    val deleteAttachment = send<Unit, Unit>(
        Method.DELETE, "/api/attachments/{id}", "Delete a file", "Files", query = listOf(BASE_REV), errors = UPDATE_ERRORS,
    )
    val attachmentContent = download(
        "/api/attachments/{id}/content", "The stored file with the detected type", "Files", OCTET_STREAM,
        query = listOf(QueryParam("download", ParamType.BOOLEAN, description = "true: as attachment instead of inline")),
        errors = listOf(ErrorCodes.FILE_MISSING),
    )
    val attachmentThumbnail = download(
        "/api/attachments/{id}/thumbnail", "400-px JPEG preview of a photo", "Files", "image/jpeg",
        errors = listOf(ErrorCodes.NO_THUMBNAIL, ErrorCodes.FILE_MISSING),
    )
    val fileStats = get<FileStatsDto>("/api/files/stats", "Storage used by documents and photos", "Files")
    val fileCleanup = send<Unit, FileCleanupDto>(
        Method.POST, "/api/files/cleanup", "Remove files no live attachment or kept backup refers to", "Files", access = Access.SESSION,
    )

    // ---- Profile and reports -------------------------------------------------------------

    val profile = get<ProfileDto>("/api/profile", "The emergency card profile (empty with rev 0 until saved)", "Profile")
    val saveProfile = send<ProfileInput, ProfileDto>(Method.PUT, "/api/profile", "Save the profile (baseRev 0 creates it)", "Profile", errors = listOf(ErrorCodes.STALE))
    val doctorReport = get<DoctorReportDto>("/api/reports/doctor", "Everything the doctor's report shows (never writes)", "Reports", query = listOf(FROM, TO))

    // ---- History, import, export, backups ------------------------------------------------

    val history = get<List<ChangeLogDto>>("/api/history/{table}/{id}", "The newest 100 changes of one row", "Data")
    val importFile = upload<ImportReportDto>(
        "/api/import", "Import an app backup (.db) or CSV export (.zip); the raw file is the body", "Data", 200, Access.SESSION,
        query = listOf(
            QueryParam("mode", allowed = listOf("merge", "replace", "add"), description = "Default merge"),
            QueryParam("force", ParamType.BOOLEAN, description = "Import even if the backup is older than the last one"),
        ),
        errors = listOf(ErrorCodes.INVALID_IMPORT, ErrorCodes.BACKUP_OLDER, ErrorCodes.TOO_LARGE),
    )
    val exportAppCsv = download("/api/export/app-csv", "Journal tables as CSV in the app's format (zip)", "Data", "application/zip")
    val exportFull = download("/api/export/full", "Everything: database copy, CSV of all tables and the files (zip)", "Data", "application/zip", Access.SESSION)
    val backupList = get<List<BackupDto>>("/api/backups", "Kept backups", "Data", Access.SESSION)
    val createBackup = send<Unit, BackupDto>(Method.POST, "/api/backups", "Make a backup now", "Data", status = 201, access = Access.SESSION)
    val downloadBackup = download("/api/backups/{name}", "Download a backup", "Data", OCTET_STREAM, Access.SESSION)
    val deleteBackup = send<Unit, Unit>(Method.DELETE, "/api/backups/{name}", "Delete a backup", "Data", access = Access.SESSION)
    val restoreBackup = send<Unit, BackupDto>(
        Method.POST, "/api/backups/{name}/restore", "Restore a kept backup; answers with the safety backup made first", "Data",
        access = Access.SESSION, errors = listOf(ErrorCodes.INVALID_BACKUP),
    )
    val restoreUpload = upload<BackupDto>(
        "/api/backups/restore-upload", "Restore an uploaded server backup; answers with the safety backup made first", "Data", 200,
        Access.SESSION, emptyList(), listOf(ErrorCodes.INVALID_BACKUP, ErrorCodes.TOO_LARGE),
    )
}
