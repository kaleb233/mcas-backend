// Generated from the server's Kotlin DTOs (TypeScriptGenerator.kt). Do not edit by hand.
// Regenerate: UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'

export interface InfoDto {
  name: string;
  version: string;
  schemaVersion: string;
  timeZone: string;
  needsSetup: boolean;
  serverTime: number;
  maxFileBytes: number;
  apiVersion: number;
  apiRevision?: number;
}

export interface UserDto {
  id: string;
  username: string;
}

export interface CredentialsInput {
  username: string;
  password: string;
}

export interface PasswordChangeInput {
  currentPassword: string;
  newPassword: string;
}

export interface ErrorDto {
  error: string;
  message?: string | null;
  details?: unknown | null;
}

export interface CatalogDto {
  containers: ContainerDto[];
  foods: FoodDto[];
  tags: TagDto[];
  medications: MedicationDefDto[];
  symptoms: SymptomDefDto[];
  labTests: LabTestDto[];
  usualMeals?: UsualMealDto[];
}

export interface ContainerDto {
  id: string;
  name: string;
  volumeMl: number;
  sortOrder: number;
  isActive: boolean;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface FoodDto {
  id: string;
  name: string;
  category: string;
  isProteinRich: boolean;
  isHistamineRich: boolean;
  isActive: boolean;
  histamineLevel: number | null;
  isLiberator: boolean;
  isDaoBlocker: boolean;
  tolerance: string;
  notes: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface TagDto {
  id: string;
  name: string;
  category: string;
  color: string | null;
  sortOrder: number;
  isActive: boolean;
  symptomDefId: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface MedicationDefDto {
  id: string;
  name: string;
  unit: string;
  defaultDose: number | null;
  sortOrder: number;
  isActive: boolean;
  kind: string | null;
  asNeeded: boolean;
  brand: string | null;
  excipients: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface SymptomDefDto {
  id: string;
  seedKey: string | null;
  name: string | null;
  organSystem: string;
  sortOrder: number;
  isActive: boolean;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface LabTestDto {
  id: string;
  seedKey: string | null;
  name: string | null;
  category: string;
  specimen: string;
  unit: string | null;
  sortOrder: number;
  isActive: boolean;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface UsualMealDto {
  id: string;
  name: string;
  time: string;
  foodIds: string[];
  size: string;
  preparation: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface DayDetailDto {
  date: string;
  dailyLog: DailyLogDto | null;
  drinks: DrinkDto[];
  meals: MealDto[];
  medications: MedicationEntryDto[];
  dayTags: DayTagDto[];
  nightEntries: NightEntryDto[];
  symptoms: SymptomEntryDto[];
  episodes: EpisodeDto[];
  labResults: LabResultDto[];
  attachments: AttachmentDto[];
  vitals: VitalDto[];
  standTests: StandTestItemDto[];
  standing?: StandingIntakeDto[];
  usualMeals?: DayUsualMealDto[];
  trials?: TrialDayDto[];
}

export interface DailyLogDto {
  id: string;
  date: string;
  weightMorningKg: number | null;
  weightEveningKg: number | null;
  energyLevel: number | null;
  sleepStartTime: number | null;
  firstDrinkTime: number | null;
  urinVolumeMl: number | null;
  urinSG: number | null;
  comment: string | null;
  symptomFree: boolean | null;
  thirst?: number | null;
  nightRating?: number | null;
  complaints?: number | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface DrinkDto {
  id: string;
  date: string;
  timestamp: number;
  containerId: string | null;
  volumeMl: number;
  isNight: boolean;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface MealDto {
  id: string;
  date: string;
  timestamp: number;
  size: string;
  preparation: string | null;
  comment: string | null;
  foodIds: string[];
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface MedicationEntryDto {
  id: string;
  date: string;
  timestamp: number;
  medicationDefId: string;
  dose: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface DayTagDto {
  id: string;
  date: string;
  tagId: string;
  timestamp: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface NightEntryDto {
  id: string;
  date: string;
  wakeTime: number;
  drinkVolumeMl: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface SymptomEntryDto {
  id: string;
  date: string;
  timestamp: number;
  timeApprox: boolean;
  symptomDefId: string;
  severity: number;
  durationMin: number | null;
  episodeId: string | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface EpisodeDto {
  id: string;
  date: string;
  startTime: number;
  endTime: number | null;
  grade: number;
  suspectedFoodIds: string[];
  suspectedTagIds: string[];
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface LabResultDto {
  id: string;
  labTestId: string;
  date: string;
  timestamp: number | null;
  value: number | null;
  comparator: string | null;
  valueText: string | null;
  unit: string | null;
  refLow: number | null;
  refHigh: number | null;
  refText: string | null;
  context: string;
  episodeId: string | null;
  attachmentId: string | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface AttachmentDto {
  id: string;
  kind: string;
  mime: string;
  sizeBytes: number;
  sha256: string;
  fileName: string;
  title: string | null;
  docType: string | null;
  date: string;
  timestamp: number | null;
  episodeId: string | null;
  challengeId: string | null;
  comment: string | null;
  available?: boolean;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface VitalDto {
  id: string;
  date: string;
  timestamp: number;
  position: string;
  heartRate: number | null;
  systolic: number | null;
  diastolic: number | null;
  spo2: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface StandTestItemDto {
  test: StandTestDto;
  overall: string;
  maxHrIncrease: number | null;
  discussWithDoctor: boolean;
}

export interface StandTestDto {
  id: string;
  date: string;
  startTime: number;
  protocol: string;
  mode: string;
  status: string;
  abortedAtMinute: number | null;
  abortReason: string | null;
  readings: StandTestReadingDto[];
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface StandTestReadingDto {
  phase: string;
  minute: number;
  heartRate?: number | null;
  systolic?: number | null;
  diastolic?: number | null;
  spo2?: number | null;
  symptoms?: string[];
}

export interface StandingIntakeDto {
  medicationDefId: string;
  scheduleId: string;
  date: string;
  time: string;
  timestamp: number;
  taken: boolean;
  dose: number | null;
  plannedDose: number | null;
  notedTime: string;
  rev: number;
  trialId?: string | null;
}

export interface DayUsualMealDto {
  meal: UsualMealDto;
  mealEntryId: string | null;
  removed?: boolean;
}

export interface TrialDayDto {
  trial: TrialDto;
  date: string;
  number: number;
  day: number;
  days: number;
  done: boolean;
  byHand?: boolean;
  timestamp: number | null;
  logged?: boolean;
}

export interface TrialDto {
  id: string;
  kind: string;
  foodItemId: string | null;
  medicationDefId: string | null;
  title: string | null;
  dose: number | null;
  times: string[];
  everyDays: number;
  startDate: string;
  endDate: string;
  beginsAt: number | null;
  endsAt: number | null;
  amount: string | null;
  time: string | null;
  skippedDates: string[];
  verdict: string | null;
  safetyConfirmedAt: number | null;
  held: boolean;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface DaySummaryDto {
  date: string;
  dailyLog: DailyLogDto | null;
  fluidDayMl: number;
  fluidNightMl: number;
  mealCount: number;
  foodIds: string[];
  medications: DayMedicationDto[];
  tagIds: string[];
  nightWakeCount: number;
  symptomBurden: number;
  reactionCount: number;
  maxEpisodeGrade: number | null;
  vitals: DayVitalsDto[];
  skippedMedicationIds?: string[];
}

export interface DayMedicationDto {
  medicationDefId: string;
  dose: number | null;
}

export interface DayVitalsDto {
  position: string;
  heartRate: number | null;
  systolic: number | null;
  diastolic: number | null;
  spo2: number | null;
  count: number;
  duringReaction: number;
}

export interface ContainerInput {
  name: string;
  volumeMl: number;
  sortOrder?: number;
  isActive?: boolean;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface FoodInput {
  name: string;
  category?: string;
  isProteinRich?: boolean;
  isHistamineRich?: boolean;
  isActive?: boolean;
  histamineLevel?: number | null;
  isLiberator?: boolean;
  isDaoBlocker?: boolean;
  tolerance?: string;
  notes?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface TagInput {
  name: string;
  category?: string;
  color?: string | null;
  sortOrder?: number;
  isActive?: boolean;
  symptomDefId?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface MedicationDefInput {
  name: string;
  unit?: string;
  defaultDose?: number | null;
  sortOrder?: number;
  isActive?: boolean;
  kind?: string | null;
  asNeeded?: boolean;
  brand?: string | null;
  excipients?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface DrinkInput {
  date: string;
  timestamp: number;
  containerId?: string | null;
  volumeMl: number;
  isNight?: boolean;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface MealInput {
  date: string;
  timestamp: number;
  size?: string;
  preparation?: string | null;
  comment?: string | null;
  foodIds?: string[];
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface MedicationEntryInput {
  date: string;
  timestamp: number;
  medicationDefId: string;
  dose?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface DayTagInput {
  date: string;
  tagId: string;
  timestamp?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface UsualMealInput {
  name: string;
  time: string;
  foodIds?: string[];
  size?: string;
  preparation?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface UsualMealEntryInput {
  date: string;
  timestamp?: number | null;
  newId?: string | null;
}

export interface EveningInput {
  thirst: number;
  nightRating: number;
  complaints: number;
  usualMeals?: SeenUsualMealInput[];
  baseRev?: number | null;
}

export interface SeenUsualMealInput {
  id: string;
  rev?: number | null;
}

export interface EveningDto {
  dailyLog: DailyLogDto;
  meals: MealDto[];
}

export interface TrialInput {
  kind: string;
  foodItemId?: string | null;
  medicationDefId?: string | null;
  title?: string | null;
  dose?: number | null;
  times?: string[] | null;
  everyDays?: number | null;
  startDate: string;
  endDate: string;
  beginsAt?: number | null;
  endsAt?: number | null;
  amount?: string | null;
  time?: string | null;
  skippedDates?: string[] | null;
  verdict?: string | null;
  safetyConfirmedAt?: number | null;
  safetyConfirmedFor?: string[] | null;
  held?: boolean | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
  start?: TrialStartInput | null;
}

export interface TrialStartInput {
  safetyConfirmed?: boolean;
  safetyConfirmedFor?: string[] | null;
}

export interface TrialEndInput {
  lastDate: string;
  baseRev?: number | null;
  at?: number | null;
}

export interface TrialDayInput {
  done: boolean;
  baseRev?: number | null;
}

export interface TrialVerdictInput {
  verdict: string | null;
  baseRev?: number | null;
}

export interface TrialGroupDto {
  trials: TrialDto[];
  trialId: string;
  state: string;
  day?: number | null;
  days?: number | null;
  resultOn?: string | null;
  comparable?: boolean;
  result: TrialResultDto;
  verdict: string | null;
  safety: ChallengeSafetyDto;
}

export interface TrialResultDto {
  outcome: string;
  signs?: string[];
  leading?: string[];
  clear?: TrialClearSignDto[];
  trials?: number;
}

export interface TrialClearSignDto {
  sign: string;
  worse: boolean;
}

export interface ChallengeSafetyDto {
  required: boolean;
  confirmed: boolean;
  reasons: SafetyReasonDto[];
  known?: string[];
}

export interface SafetyReasonDto {
  kind: string;
  time: number;
  date: string;
  grade: number | null;
  organSystems: string[];
  delayMin: number | null;
  episodeId: string | null;
  challengeId: string | null;
  trialId?: string | null;
}

export interface TrialReportDto {
  group: TrialGroupDto;
  parts: TrialPartDto[];
}

export interface TrialPartDto {
  trialId: string;
  days: TrialDayValuesDto[];
  numbers: TrialNumbersDto[];
  critical: SafetyReasonDto[];
  others: TrialOtherDto[];
  alike?: number;
}

export interface TrialDayValuesDto {
  date: string;
  part: string;
  energy: number | null;
  thirst: number | null;
  night: number | null;
  complaints: number | null;
}

export interface TrialNumbersDto {
  sign: string;
  trial: TrialSignDaysDto;
  around: TrialSignDaysDto;
}

export interface TrialSignDaysDto {
  days: number;
  mean: number | null;
  more: number;
  less: number;
}

export interface TrialOtherDto {
  kind: string;
  date: string;
  refId: string;
  trial?: TrialDto | null;
}

export interface TrialCheckDto {
  safety: ChallengeSafetyDto;
  trials: number;
  overlaps: TrialDto | null;
  freeDays: number | null;
  freeDaysAfter?: number | null;
  challenge: boolean;
}

export interface NightEntryInput {
  date: string;
  wakeTime: number;
  drinkVolumeMl?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface ChangeLogDto {
  rev: number;
  op: string;
  source: string;
  at: number;
  snapshot: Record<string, unknown>;
}

export interface BackupDto {
  name: string;
  kind: string;
  sizeBytes: number;
  createdAt: number;
}

export interface ImportReportDto {
  format: string;
  mode: string;
  backupTime: number;
  tables: TableImportStatsDto[];
  conflicts: ImportConflictDto[];
  warnings: string[];
  preImportBackup: string | null;
}

export interface TableImportStatsDto {
  table: string;
  inserted: number;
  updated: number;
  unchanged: number;
  deleted: number;
  skipped: number;
}

export interface ImportConflictDto {
  table: string;
  id: string;
  kind: string;
  fields: string[];
}

export interface SymptomDefInput {
  name?: string | null;
  organSystem?: string;
  sortOrder?: number;
  isActive?: boolean;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface SymptomEntryInput {
  date: string;
  timestamp: number;
  timeApprox?: boolean;
  symptomDefId: string;
  severity?: number;
  durationMin?: number | null;
  episodeId?: string | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface EpisodeInput {
  date: string;
  startTime: number;
  endTime?: number | null;
  grade?: number;
  suspectedFoodIds?: string[];
  suspectedTagIds?: string[];
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface EpisodeSummaryDto {
  episode: EpisodeDto;
  symptomEntryIds: string[];
  symptomDefIds: string[];
  medicationEntryIds: string[];
  critical?: boolean;
}

export interface TimelineDto {
  fromTs: number;
  toTs: number;
  meals: MealDto[];
  drinks: DrinkDto[];
  medications: MedicationEntryDto[];
  dayTags: DayTagDto[];
  nightEntries: NightEntryDto[];
  symptoms: SymptomEntryDto[];
  episodes: EpisodeDto[];
  dailyLogs: DailyLogDto[];
  shiftedNightIds: string[];
  vitals: VitalDto[];
  standing?: StandingIntakeDto[];
  trials?: TrialDayDto[];
}

export interface TriggerReportDto {
  from: string;
  to: string;
  days: number;
  observedDays: number;
  window: string;
  sources: string[];
  minSeverity: number;
  reactions: number;
  approximateReactions: number;
  tested: number;
  threshold: number | null;
  shifts: number;
  chanceWatch: number;
  blocks: AnalysisBlockDto[];
  candidates: TriggerCandidateDto[];
}

export interface AnalysisBlockDto {
  from: string;
  to: string;
  reason: string;
  refId: string | null;
}

export interface TriggerCandidateDto {
  key: string;
  kind: string;
  refId: string;
  exposures: number;
  n: number;
  notAssessable: number;
  observed: number;
  expected: number;
  ratio: number | null;
  ratioLow: number | null;
  ratioHigh: number | null;
  z: number;
  category: string;
  excessRiskUpper: number | null;
  latency: LatencyBinDto[];
  sameMeal: CoExposureDto[];
  before: CoExposureDto[];
  without: WithoutDto | null;
  severe: boolean;
  masked: number;
  lastSeen: string | null;
  medianLatencyMin: number | null;
}

export interface LatencyBinDto {
  window: string;
  n: number;
  observed: number;
  expected: number;
}

export interface CoExposureDto {
  key: string;
  count: number;
  share: number;
}

export interface WithoutDto {
  key: string;
  n: number;
  observed: number;
  expected: number;
  ratio: number | null;
}

export interface TriggerDetailDto {
  candidate: TriggerCandidateDto;
  window: string;
  threshold: number | null;
  occurrences: TriggerOccurrenceDto[];
}

export interface TriggerOccurrenceDto {
  time: number;
  date: string;
  mealId: string | null;
  dayTagId: string | null;
  foodIds: string[];
  status: string;
  recent: boolean;
  expected: number | null;
  reactionStart: number | null;
  reactionDate: string | null;
  delayMin: number | null;
  severity: number | null;
  grade: number | null;
  organSystems: string[];
  approximate: boolean;
  episodeId: string | null;
}

export interface DayReportDto {
  from: string;
  to: string;
  outcome: string;
  sources: string[];
  minSeverity: number;
  days: number;
  badDays: number;
  tested: number;
  threshold: number | null;
  shifts: number;
  chanceWatch: number;
  features: DayFeatureDto[];
}

export interface DayFeatureDto {
  key: string;
  kind: string;
  refId: string;
  lag: number;
  n: number;
  notAssessable: number;
  observed: number;
  expected: number;
  ratio: number | null;
  ratioLow: number | null;
  ratioHigh: number | null;
  z: number;
  category: string;
  excessRiskUpper: number | null;
  severe?: boolean;
}

export interface CorrelationReportDto {
  from: string;
  to: string;
  series: string[];
  outcomes: string[];
  pairs: CorrelationDto[];
  vitalsPosition: string | null;
}

export interface CorrelationDto {
  x: string;
  y: string;
  lag: number;
  n: number;
  nEff: number;
  rho: number;
  low: number;
  high: number;
  robust: boolean;
}

export interface FoodStatsDto {
  from: string;
  to: string;
  window: string;
  foods: FoodStatDto[];
}

export interface FoodStatDto {
  foodId: string;
  eaten: number;
  lastEaten: string | null;
  n: number;
  observed: number;
  expected: number;
  ratio: number | null;
  category: string;
  severe: boolean;
}

export interface OverviewDto {
  today: string;
  kpis: KpiDto[];
  sparkDates: string[];
  spark: Record<string, (number | null)[]>;
  recentReactions: RecentReactionDto[];
  hints: TriggerCandidateDto[];
  hintsFrom: string | null;
  hintsTo: string | null;
  hintsTested: number;
  hasData: boolean;
  activeChallenge?: ActiveChallengeDto | null;
}

export interface KpiDto {
  key: string;
  aggregate: string;
  last7: number | null;
  previous7: number | null;
  last30: number | null;
}

export interface RecentReactionDto {
  start: number;
  date: string;
  episodeId: string | null;
  grade: number | null;
  maxSeverity: number;
  organSystems: string[];
  approximate: boolean;
  events: number;
}

export interface ActiveChallengeDto {
  id: string;
  foodItemId: string;
  stage: string;
  nextStepIndex: number | null;
  nextStepDate: string | null;
  nextStepAmount: string | null;
  observationEnd: number | null;
  abortRecommended: boolean;
  safetyRequired: boolean;
  confounders: number;
}

export interface ScheduleDto {
  id: string;
  medicationDefId: string;
  startDate: string;
  endDate: string | null;
  dose: number | null;
  timesPerDay: number | null;
  rampUpDays: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
  times?: string[];
  everyDays?: number;
  countsFrom?: number;
  countsUntil?: number;
  paused?: boolean;
}

export interface ScheduleInput {
  medicationDefId: string;
  startDate: string;
  endDate?: string | null;
  dose?: number | null;
  timesPerDay?: number | null;
  rampUpDays?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
  times?: string[] | null;
  everyDays?: number | null;
  countsFrom?: number | null;
  countsUntil?: number | null;
  paused?: boolean | null;
}

export interface ScheduleChangeInput {
  date: string;
  dose?: number | null;
  timesPerDay?: number | null;
  rampUpDays?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  newId?: string | null;
  until?: string | null;
  times?: string[] | null;
  everyDays?: number | null;
  returnId?: string | null;
}

export interface ScheduleSuggestionDto {
  medicationDefId: string;
  startDate: string;
  endDate: string | null;
  timesPerDay: number | null;
  dose: number | null;
  intakeDays: number;
  times?: string[];
}

export interface ScheduleStopInput {
  baseRev?: number | null;
  resumeOn?: string | null;
  ended?: boolean;
  at?: number | null;
  newId?: string | null;
}

export interface ScheduleResumeInput {
  baseRev?: number | null;
  at?: number | null;
  newId?: string | null;
}

export interface IntakeExceptionDto {
  id: string;
  medicationDefId: string;
  date: string;
  time: string;
  taken: boolean;
  dose: number | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface IntakeExceptionInput {
  medicationDefId: string;
  date: string;
  time: string;
  taken: boolean;
  dose?: number | null;
  baseRev: number;
}

export interface TherapyReportDto {
  from: string;
  to: string;
  windowDays: number;
  comparisons: number;
  adherence: AdherenceDto[];
  changes: TherapyChangeDto[];
}

export interface AdherenceDto {
  scheduleId: string;
  planned: number;
  taken: number;
  extra: number;
  loggedDays: number;
  unloggedDays: number;
  ratio: number | null;
  last28Ratio: number | null;
  weeks: AdherenceWeekDto[];
  days: AdherenceDayDto[];
  assumed?: number;
  skipped?: number;
}

export interface AdherenceWeekDto {
  weekStart: string;
  planned: number;
  taken: number;
  ratio: number | null;
}

export interface AdherenceDayDto {
  date: string;
  planned: number;
  taken: number;
  logged: boolean;
}

export interface TherapyChangeDto {
  scheduleId: string;
  medicationDefId: string;
  kind: string;
  date: string;
  rampUpDays: number;
  beforeFrom: string | null;
  beforeTo: string | null;
  afterFrom: string | null;
  afterTo: string | null;
  beforeDays: number;
  beforeIncluded: number;
  afterDays: number;
  afterIncluded: number;
  reactions: TherapyEffectDto;
  burden: TherapyEffectDto;
  confounders: TherapyConfounderDto[];
  weeks: TherapyWeekDto[];
  energy?: TherapyEffectDto | null;
  energyDaysBefore?: number;
  energyDaysAfter?: number;
}

export interface TherapyEffectDto {
  metric: string;
  before: number | null;
  after: number | null;
  beforeTotal: number;
  afterTotal: number;
  diff: number | null;
  low: number | null;
  high: number | null;
  category: string;
  beforeAboveUsual: boolean;
  daySelectionSensitive: boolean;
}

export interface TherapyConfounderDto {
  kind: string;
  date: string | null;
  refId: string | null;
  detail: string | null;
  value: number | null;
}

export interface TherapyWeekDto {
  weekStart: string;
  segment: string;
  burden: number | null;
  reactionsPer30: number | null;
  energy?: number | null;
}

export interface ChallengeDto {
  id: string;
  foodItemId: string;
  startDate: string;
  status: string;
  observationHours: number;
  steps: ChallengeStepDto[];
  verdict: string | null;
  safetyConfirmedAt: number | null;
  comment: string | null;
  rev: number;
  createdAt: number;
  updatedAt: number;
}

export interface ChallengeStepDto {
  dayOffset: number;
  amount: string;
  mealEntryId?: string | null;
  time?: number | null;
  outcome?: string | null;
  note?: string | null;
}

export interface ChallengeInput {
  foodItemId: string;
  startDate: string;
  status?: string;
  observationHours?: number;
  steps?: ChallengeStepDto[];
  verdict?: string | null;
  safetyConfirmed?: boolean;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
  safetyConfirmedFor?: string[] | null;
}

export interface ApplyVerdictInput {
  foodBaseRev: number;
}

export interface ChallengeEvaluationDto {
  challenge: ChallengeDto;
  stage: string;
  nextStepIndex: number | null;
  observationEnd: number | null;
  steps: ChallengeStepEvalDto[];
  preconditions: ChallengeCheckDto[];
  confounders: ChallengeConfounderDto[];
  safety: ChallengeSafetyDto;
  abortRecommended: boolean;
  suggestedVerdict: string | null;
  suggestionReasons: string[];
  foodMeals: ChallengeMealDto[];
}

export interface ChallengeStepEvalDto {
  index: number;
  plannedDate: string;
  exposureTime: number | null;
  exposureSource: string | null;
  mealId: string | null;
  linkProblem: string | null;
  windowEnd: number | null;
  windowComplete: boolean;
  proposal: string;
  reason: string | null;
  reasonDates: string[];
  reactions: ChallengeReactionDto[];
  mildSymptoms: number;
  chance8h: number | null;
  chanceWindow: number | null;
  chanceComparisons: number;
  confirmedDiffers: boolean;
}

export interface ChallengeReactionDto {
  start: number;
  delayMin: number;
  band: string;
  maxSeverity: number;
  grade: number | null;
  organSystems: string[];
  approximate: boolean;
  critical: boolean;
  episodeId: string | null;
  competing: ChallengeConfounderDto[];
}

export interface ChallengeConfounderDto {
  kind: string;
  time: number | null;
  date: string | null;
  refId: string | null;
  stepIndex: number | null;
  inStepMeal?: boolean;
}

export interface ChallengeCheckDto {
  key: string;
  status: string;
  reasons?: string[];
  dates?: string[];
  refIds?: string[];
}

export interface ChallengeMealDto {
  id: string;
  time: number;
  date: string;
  foodIds: string[];
}

export interface ChallengePrecheckDto {
  preconditions: ChallengeCheckDto[];
  safety: ChallengeSafetyDto;
  activeChallengeId: string | null;
}

export interface LabTestInput {
  name?: string | null;
  category?: string;
  specimen?: string;
  unit?: string | null;
  sortOrder?: number;
  isActive?: boolean;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface LabResultInput {
  labTestId: string;
  date: string;
  timestamp?: number | null;
  value?: number | null;
  comparator?: string | null;
  valueText?: string | null;
  unit?: string | null;
  refLow?: number | null;
  refHigh?: number | null;
  refText?: string | null;
  context?: string;
  episodeId?: string | null;
  attachmentId?: string | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface LabResultBatchInput {
  results: LabResultInput[];
}

export interface LabReportDto {
  tests: LabTestReportDto[];
  tryptase: TryptaseRuleDto[];
}

export interface LabTestReportDto {
  labTestId: string;
  count: number;
  latest: LabResultDto | null;
  latestFlag: string | null;
  series: LabSeriesDto[];
}

export interface LabSeriesDto {
  unit: string | null;
  points: LabPointDto[];
}

export interface LabPointDto {
  resultId: string;
  date: string;
  time: number;
  timed: boolean;
  value: number;
  comparator: string | null;
  converted: boolean;
  refLow: number | null;
  refHigh: number | null;
  context: string;
  flag: string | null;
}

export interface TryptaseRuleDto {
  resultId: string;
  date: string;
  timestamp: number | null;
  episodeId: string | null;
  unit: string;
  value: number | null;
  comparator: string | null;
  outcome: string;
  baseline: TryptaseBaselineDto | null;
  alternatives: TryptaseBaselineDto[];
  timing: string;
  latencyMin: number | null;
  notes: string[];
}

export interface TryptaseBaselineDto {
  resultId: string;
  date: string;
  timestamp: number | null;
  value: number;
  comparator: string | null;
  threshold: number;
  thresholdComparator: string | null;
  outcome: string;
  afterReaction: boolean;
  hoursAfterReaction: number | null;
}

export interface AttachmentInput {
  kind?: string;
  title?: string | null;
  docType?: string | null;
  date: string;
  timestamp?: number | null;
  episodeId?: string | null;
  challengeId?: string | null;
  comment?: string | null;
  baseRev?: number | null;
}

export interface FileStatsDto {
  files: number;
  bytes: number;
  unusedFiles: number;
  unusedBytes: number;
  missingFiles: number;
}

export interface FileCleanupDto {
  removedFiles: number;
  removedBytes: number;
}

export interface VitalInput {
  date: string;
  timestamp: number;
  position: string;
  heartRate?: number | null;
  systolic?: number | null;
  diastolic?: number | null;
  spo2?: number | null;
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface VitalsReportDto {
  from: string;
  to: string;
  primaryPosition: string | null;
  entries: VitalDto[];
  duringReactionIds: string[];
  days: VitalDayDto[];
}

export interface VitalDayDto {
  date: string;
  positions: DayVitalsDto[];
}

export interface StandTestInput {
  date: string;
  startTime: number;
  protocol: string;
  mode?: string;
  status?: string;
  abortedAtMinute?: number | null;
  abortReason?: string | null;
  readings: StandTestReadingDto[];
  comment?: string | null;
  baseRev?: number | null;
  id?: string | null;
  createdAt?: number | null;
}

export interface StandTestEvaluationDto {
  test: StandTestDto;
  baseline: StandTestBaselineDto;
  heartRate: HeartRateFindingDto;
  bloodPressure: BloodPressureFindingDto;
  overall: string;
  notes: string[];
  doctorReasons: string[];
  points: StandTestPointDto[];
  conditions: StandTestConditionsDto;
}

export interface StandTestBaselineDto {
  heartRate: number | null;
  systolic: number | null;
  diastolic: number | null;
  heartRateMinutes: number[];
  bloodPressureMinutes: number[];
}

export interface HeartRateFindingDto {
  outcome: string;
  readings: number;
  readingsMet: number;
  maxIncrease: number | null;
  maxIncreaseMinute: number | null;
  maxHeartRate: number | null;
  lastMinute: number | null;
}

export interface BloodPressureFindingDto {
  outcome: string;
  readings: number;
  maxSystolicDrop: number | null;
  maxDiastolicDrop: number | null;
  dropMinute: number | null;
}

export interface StandTestPointDto {
  phase: string;
  minute: number;
  heartRate: number | null;
  systolic: number | null;
  diastolic: number | null;
  spo2: number | null;
  pulsePressure: number | null;
  hrIncrease: number | null;
  systolicDrop: number | null;
  diastolicDrop: number | null;
  hrCriterion: boolean;
  bpDrop: boolean;
  symptoms: string[];
}

export interface StandTestConditionsDto {
  medications: ConditionMedicationDto[];
  schedules: ConditionScheduleDto[];
  mealsBefore: number;
  lastMealTime: number | null;
  fluidBeforeMl: number;
  reactionBefore: boolean;
  reactionDuring: boolean;
}

export interface ConditionMedicationDto {
  medicationDefId: string;
  timestamp: number;
  dose: number | null;
  assumed?: boolean;
}

export interface ConditionScheduleDto {
  medicationDefId: string;
  startDate: string;
  dose: number | null;
  timesPerDay: number | null;
  everyDays?: number;
}

export interface StandTestPrecheckDto {
  recentReaction: boolean;
  lastReactionStart: number | null;
  severeReaction: boolean;
}

export interface ProfileDto {
  name: string | null;
  birthDate: string | null;
  bloodType: string | null;
  diagnoses: ProfileDiagnosisDto[];
  intolerances: ProfileIntoleranceDto[];
  emergencyMeds: ProfileMedicationDto[];
  contacts: ProfileContactDto[];
  doctors: ProfileDoctorDto[];
  emergencyPlan: string | null;
  emergencyPlanAuthor: string | null;
  emergencyPlanDate: string | null;
  anesthesiaNotes: string | null;
  notes: string | null;
  rev: number;
  updatedAt: number | null;
}

export interface ProfileDiagnosisDto {
  text: string;
  status: string;
  since: string | null;
}

export interface ProfileIntoleranceDto {
  substance: string;
  kind: string;
  reaction: string | null;
  severe: boolean;
}

export interface ProfileMedicationDto {
  medicationDefId: string | null;
  name: string;
  dose: string | null;
  instructions: string | null;
}

export interface ProfileContactDto {
  name: string;
  relation: string | null;
  phone: string;
}

export interface ProfileDoctorDto {
  name: string;
  specialty: string | null;
  phone: string | null;
  address: string | null;
}

export interface ProfileInput {
  name: string | null;
  birthDate: string | null;
  bloodType: string | null;
  diagnoses: ProfileDiagnosisDto[];
  intolerances: ProfileIntoleranceDto[];
  emergencyMeds: ProfileMedicationDto[];
  contacts: ProfileContactDto[];
  doctors: ProfileDoctorDto[];
  emergencyPlan: string | null;
  emergencyPlanAuthor: string | null;
  emergencyPlanDate: string | null;
  anesthesiaNotes: string | null;
  notes: string | null;
  baseRev: number;
}

export interface DoctorReportDto {
  from: string;
  to: string;
  generatedAt: number;
  profile: ProfileDto;
  runningPhases: ScheduleDto[];
  summary: ReportSummaryDto;
  weeks: ReportWeekDto[];
  symptoms: ReportSymptomDto[];
  reactions: ReportReactionDto[];
  medications: ReportMedicationUseDto[];
  phases: ReportPhaseDto[];
  labs: ReportLabDto[];
  tryptase: TryptaseRuleDto[];
  triggers: ReportTriggersDto;
  challenges: ChallengeDto[];
  trials: TrialGroupDto[];
  medicationTrials: TrialDto[];
  foods: ReportFoodsDto;
  standTests: ReportStandTestDto[];
  photos: AttachmentDto[];
}

export interface ReportSummaryDto {
  days: number;
  observedDays: number;
  reactionDays: number;
  reactions: number;
  approximateReactions: number;
  episodesByGrade: number[];
  avgBurden: number | null;
  avgEnergy: number | null;
  avgFluidMl: number | null;
  symptomFreeDays: number;
  resting: ReportRestingDto | null;
  answeredEvenings?: number;
  worseDays?: number;
}

export interface ReportRestingDto {
  position: string;
  days: number;
  heartRate: number | null;
  systolic: number | null;
  diastolic: number | null;
}

export interface ReportWeekDto {
  weekStart: string;
  reactions: number;
  avgBurden: number | null;
  avgEnergy: number | null;
}

export interface ReportSymptomDto {
  organSystem: string;
  symptomDefId: string | null;
  tagId: string | null;
  days: number;
  entries: number;
  maxSeverity: number;
}

export interface ReportReactionDto {
  start: number;
  date: string;
  end: number | null;
  episodeId: string | null;
  grade: number | null;
  maxSeverity: number;
  organSystems: string[];
  symptomDefIds: string[];
  critical: boolean;
  suspectedFoodIds: string[];
  suspectedTagIds: string[];
  acuteMedications: ReportIntakeDto[];
  tryptaseResultIds: string[];
  photos: number;
  comment: string | null;
}

export interface ReportIntakeDto {
  medicationDefId: string;
  timestamp: number;
  dose: number | null;
}

export interface ReportMedicationUseDto {
  medicationDefId: string;
  intakes: number;
  days: number;
  asNeeded: boolean;
  per30Days: number | null;
  assumed?: number;
}

export interface ReportPhaseDto {
  schedule: ScheduleDto;
  planned: number;
  taken: number;
  loggedDays: number;
  days: number;
  ratio: number | null;
  assumed?: number;
  skipped?: number;
}

export interface ReportLabDto {
  labTestId: string;
  values: LabResultDto[];
}

export interface ReportTriggersDto {
  available: boolean;
  from: string | null;
  to: string | null;
  window: string;
  sources: string[];
  minSeverity: number;
  observedDays: number;
  reactions: number;
  tested: number;
  chanceWatch: number;
  suspicious: TriggerCandidateDto[];
  watch: TriggerCandidateDto[];
}

export interface ReportFoodsDto {
  safe: string[];
  doseDependent: string[];
  avoid: string[];
}

export interface ReportStandTestDto {
  test: StandTestDto;
  overall: string;
  baseline: StandTestBaselineDto;
  heartRate: HeartRateFindingDto;
  bloodPressure: BloodPressureFindingDto;
  doctorReasons: string[];
}

export interface PairingCodeDto {
  code: string;
  expiresAt: number;
  url: string;
  link: string;
  qr: QrCodeDto;
}

export interface QrCodeDto {
  size: number;
  modules: string[];
}

export interface PairInput {
  code: string;
  deviceName: string;
  platform?: string | null;
  appVersion?: string | null;
}

export interface PairResultDto {
  deviceId: string;
  token: string;
  user: UserDto;
  info: InfoDto;
}

export interface DeviceDto {
  id: string;
  name: string;
  platform: string | null;
  appVersion: string | null;
  createdAt: number;
  lastSeenAt: number | null;
  lastSyncAt?: number | null;
}

export interface ReadyEventDto {
  rev: number;
}

export interface ChangeEventDto {
  rev: number;
  tables: string[];
  sources: string[];
}
