import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { useEffect } from 'react';
import { createRevTracker, queryKeysFor } from '../lib/live';
import { api } from './client';
import type {
  ApplyVerdictInput,
  AttachmentDto,
  AttachmentInput,
  FileCleanupDto,
  FileStatsDto,
  IntakeExceptionDto,
  IntakeExceptionInput,
  LabReportDto,
  LabResultBatchInput,
  LabResultDto,
  LabResultInput,
  LabTestDto,
  LabTestInput,
  BackupDto,
  ChallengeDto,
  ChallengeEvaluationDto,
  ChallengeInput,
  ChallengePrecheckDto,
  ScheduleChangeInput,
  ScheduleDto,
  ScheduleInput,
  ScheduleResumeInput,
  ScheduleStopInput,
  ScheduleSuggestionDto,
  TherapyReportDto,
  CatalogDto,
  ContainerDto,
  CorrelationReportDto,
  DayReportDto,
  FoodStatsDto,
  OverviewDto,
  TriggerDetailDto,
  TriggerReportDto,
  ContainerInput,
  DailyLogDto,
  DayDetailDto,
  DaySummaryDto,
  DayTagDto,
  DayTagInput,
  DrinkDto,
  DrinkInput,
  EpisodeDto,
  EpisodeInput,
  EpisodeSummaryDto,
  EveningDto,
  EveningInput,
  FoodDto,
  FoodInput,
  ImportReportDto,
  InfoDto,
  MealDto,
  MealInput,
  MedicationDefDto,
  MedicationDefInput,
  MedicationEntryDto,
  MedicationEntryInput,
  NightEntryDto,
  NightEntryInput,
  TrialCheckDto,
  TrialDayInput,
  TrialDto,
  TrialEndInput,
  TrialGroupDto,
  TrialInput,
  TrialReportDto,
  TrialVerdictInput,
  SymptomDefDto,
  SymptomDefInput,
  SymptomEntryDto,
  SymptomEntryInput,
  TagDto,
  TagInput,
  TimelineDto,
  UsualMealDto,
  UsualMealEntryInput,
  UsualMealInput,
  UserDto,
  StandTestDto,
  StandTestEvaluationDto,
  StandTestInput,
  StandTestItemDto,
  StandTestPrecheckDto,
  VitalDto,
  VitalInput,
  VitalsReportDto,
  DoctorReportDto,
  ProfileDto,
  ProfileInput,
  ChangeEventDto,
  ReadyEventDto,
  DeviceDto,
  PairingCodeDto,
} from './types.gen';

export const keys = {
  info: ['info'] as const,
  me: ['me'] as const,
  catalog: ['catalog'] as const,
  day: (date: string) => ['day', date] as const,
  days: (from: string, to: string) => ['days', from, to] as const,
  backups: ['backups'] as const,
  episodes: (from: string, to: string) => ['episodes', from, to] as const,
  timeline: (from: number, to: number) => ['timeline', from, to] as const,
  triggers: (query: string) => ['analysis', 'triggers', query] as const,
  trigger: (key: string, query: string) => ['analysis', 'trigger', key, query] as const,
  dayAnalysis: (query: string) => ['analysis', 'days', query] as const,
  correlations: (query: string) => ['analysis', 'correlations', query] as const,
  foodStats: ['analysis', 'foods'] as const,
  overview: ['overview'] as const,
  challenges: ['challenges'] as const,
  challenge: (id: string) => ['challenges', 'evaluation', id] as const,
  challengePrecheck: (foodId: string, startDate: string) => ['challenges', 'precheck', foodId, startDate] as const,
  trials: ['trials'] as const,
  trialReport: (id: string) => ['trials', 'report', id] as const,
  trialCheck: (query: string) => ['trials', 'check', query] as const,
  schedules: ['schedules'] as const,
  scheduleSuggestions: ['schedules', 'suggestions'] as const,
  therapy: ['analysis', 'therapy'] as const,
  labReport: ['labs', 'report'] as const,
  labResults: (query: string) => ['labs', 'results', query] as const,
  attachments: (query: string) => ['attachments', query] as const,
  fileStats: ['files', 'stats'] as const,
  vitalsReport: (from: string, to: string) => ['vitals', 'report', from, to] as const,
  standTests: ['vitals', 'standTests'] as const,
  standTest: (id: string) => ['vitals', 'standTests', 'evaluation', id] as const,
  standTestPrecheck: ['vitals', 'standTests', 'precheck'] as const,
  profile: ['profile'] as const,
  doctorReport: (from: string, to: string) => ['reports', 'doctor', from, to] as const,
  devices: ['devices'] as const,
};

/** Parameters shared by all analyses; undefined values use the server defaults. */
export interface AnalysisQuery {
  /** Number of days up to the last day with data (instead of from). */
  days?: number;
  from?: string;
  to?: string;
  window?: string;
  sources?: string[];
  minSeverity?: number;
}

export function analysisQueryString(query: AnalysisQuery, extra: Record<string, string> = {}): string {
  const params = new URLSearchParams();
  if (query.days) params.set('days', String(query.days));
  if (query.from) params.set('from', query.from);
  if (query.to) params.set('to', query.to);
  if (query.window) params.set('window', query.window);
  if (query.sources) params.set('sources', query.sources.join(','));
  if (query.minSeverity) params.set('minSeverity', String(query.minSeverity));
  for (const [key, value] of Object.entries(extra)) params.set(key, value);
  return params.toString();
}

const ANALYSIS_STALE = 60_000;

export function useTriggerReport(query: AnalysisQuery) {
  const qs = analysisQueryString(query);
  return useQuery({
    queryKey: keys.triggers(qs),
    queryFn: () => api.get<TriggerReportDto>(`/analysis/triggers?${qs}`),
    placeholderData: keepPreviousData,
    staleTime: ANALYSIS_STALE,
  });
}

export function useTriggerDetail(key: string | null, query: AnalysisQuery) {
  const qs = analysisQueryString(query);
  return useQuery({
    queryKey: keys.trigger(key ?? '', qs),
    queryFn: () => api.get<TriggerDetailDto>(`/analysis/triggers/${encodeURIComponent(key ?? '')}?${qs}`),
    enabled: key !== null,
    staleTime: ANALYSIS_STALE,
  });
}

export function useDayAnalysis(query: AnalysisQuery, outcome: 'reaction' | 'energy') {
  const qs = analysisQueryString({ ...query, window: undefined }, { outcome });
  return useQuery({
    queryKey: keys.dayAnalysis(qs),
    queryFn: () => api.get<DayReportDto>(`/analysis/days?${qs}`),
    placeholderData: keepPreviousData,
    staleTime: ANALYSIS_STALE,
  });
}

export function useCorrelations(query: AnalysisQuery) {
  const qs = analysisQueryString({ ...query, window: undefined });
  return useQuery({
    queryKey: keys.correlations(qs),
    queryFn: () => api.get<CorrelationReportDto>(`/analysis/correlations?${qs}`),
    placeholderData: keepPreviousData,
    staleTime: ANALYSIS_STALE,
  });
}

export function useFoodStats() {
  return useQuery({ queryKey: keys.foodStats, queryFn: () => api.get<FoodStatsDto>('/analysis/foods'), staleTime: ANALYSIS_STALE });
}

export function useOverview() {
  return useQuery({ queryKey: keys.overview, queryFn: () => api.get<OverviewDto>('/overview'), staleTime: 30_000 });
}

export function useInfo() {
  return useQuery({ queryKey: keys.info, queryFn: () => api.get<InfoDto>('/info'), staleTime: 60_000 });
}

export function useMe() {
  return useQuery({ queryKey: keys.me, queryFn: () => api.get<UserDto>('/auth/me'), retry: false, staleTime: 5 * 60_000 });
}

export function useCatalog() {
  return useQuery({ queryKey: keys.catalog, queryFn: () => api.get<CatalogDto>('/catalog'), staleTime: 30_000 });
}

export function useDay(date: string) {
  return useQuery({ queryKey: keys.day(date), queryFn: () => api.get<DayDetailDto>(`/days/${date}`) });
}

/** Reads a day at the moment it is asked for, for what is about to be saved. */
export function useReadDay() {
  const client = useQueryClient();
  return (date: string) => client.fetchQuery({ queryKey: keys.day(date), queryFn: () => api.get<DayDetailDto>(`/days/${date}`), staleTime: 0 });
}

export function useDays(from: string, to: string) {
  return useQuery({
    queryKey: keys.days(from, to),
    queryFn: () => api.get<DaySummaryDto[]>(`/days?from=${from}&to=${to}`),
    placeholderData: keepPreviousData,
  });
}

export function useEpisodes(from: string, to: string) {
  return useQuery({
    queryKey: keys.episodes(from, to),
    queryFn: () => api.get<EpisodeSummaryDto[]>(`/episodes?from=${from}&to=${to}`),
    placeholderData: keepPreviousData,
  });
}

export function useTimeline(from: number, to: number, enabled = true) {
  return useQuery({
    queryKey: keys.timeline(from, to),
    queryFn: () => api.get<TimelineDto>(`/timeline?from=${from}&to=${to}`),
    enabled,
  });
}

export function useBackups() {
  return useQuery({ queryKey: keys.backups, queryFn: () => api.get<BackupDto[]>('/backups') });
}

/** Refreshes everything that shows entries after any write. */
function useInvalidateData() {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: ['day'] });
    void client.invalidateQueries({ queryKey: ['days'] });
    void client.invalidateQueries({ queryKey: ['episodes'] });
    void client.invalidateQueries({ queryKey: ['timeline'] });
    void client.invalidateQueries({ queryKey: ['analysis'] });
    void client.invalidateQueries({ queryKey: keys.overview });
    void client.invalidateQueries({ queryKey: keys.challenges });
    // What was said about a day is what a trial is compared by.
    void client.invalidateQueries({ queryKey: keys.trials });
    // Reactions decide which measurements are resting values; meals, drinks and intakes are stand test conditions.
    void client.invalidateQueries({ queryKey: ['vitals'] });
  };
}

export type EntryKind = 'drink' | 'meal' | 'medication' | 'tag' | 'night' | 'symptom' | 'episode' | 'vital';

const entryPaths: Record<EntryKind, string> = {
  drink: '/drinks',
  meal: '/meals',
  medication: '/medication-entries',
  tag: '/day-tags',
  night: '/night-entries',
  symptom: '/symptom-entries',
  episode: '/episodes',
  vital: '/vitals',
};

type EntryInputs = {
  drink: DrinkInput;
  meal: MealInput;
  medication: MedicationEntryInput;
  tag: DayTagInput;
  night: NightEntryInput;
  symptom: SymptomEntryInput;
  episode: EpisodeInput;
  vital: VitalInput;
};

type EntryDtos = {
  drink: DrinkDto;
  meal: MealDto;
  medication: MedicationEntryDto;
  tag: DayTagDto;
  night: NightEntryDto;
  symptom: SymptomEntryDto;
  episode: EpisodeDto;
  vital: VitalDto;
};

export function useSaveEntry<K extends EntryKind>(kind: K) {
  const invalidate = useInvalidateData();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: EntryInputs[K] }) =>
      id ? api.put<EntryDtos[K]>(`${entryPaths[kind]}/${id}`, input) : api.post<EntryDtos[K]>(entryPaths[kind], input),
    onSettled: invalidate,
  });
}

export function useDeleteEntry() {
  const invalidate = useInvalidateData();
  return useMutation({
    mutationFn: ({ kind, id, rev }: { kind: EntryKind; id: string; rev: number }) =>
      api.delete(`${entryPaths[kind]}/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

/** One change of a day's check-in after the other: a click on "yes" also ends the typing in a field, which is saved first. */
const dailyLogScope = (date: string) => ({ id: `daily-log-${date}` });

export function usePatchDailyLog(date: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateData();
  return useMutation({
    scope: dailyLogScope(date),
    mutationFn: (patch: Partial<Record<keyof DailyLogDto, unknown>>) => api.patch<DailyLogDto>(`/daily-logs/${date}`, patch),
    onSuccess: (log) => {
      client.setQueryData<DayDetailDto>(keys.day(date), (old) => (old ? { ...old, dailyLog: log } : old));
    },
    onSettled: invalidate,
  });
}

/** Saves how the day was compared with usual ones, and enters the usual meals named (ADR 0024). */
export function useAnswerEvening(date: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateData();
  return useMutation({
    scope: dailyLogScope(date),
    mutationFn: (input: EveningInput) => api.put<EveningDto>(`/days/${date}/evening`, input),
    onSuccess: ({ dailyLog }) => {
      client.setQueryData<DayDetailDto>(keys.day(date), (old) => (old ? { ...old, dailyLog } : old));
    },
    onSettled: invalidate,
  });
}

/** Enters a usual meal; pending until the day shows it, so nothing is entered twice. */
export function useEnterUsualMeal() {
  const client = useQueryClient();
  const invalidate = useInvalidateData();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: UsualMealEntryInput }) => api.post<MealDto>(`/usual-meals/${id}/entries`, input),
    onSettled: (_data, _error, { input }) => {
      invalidate();
      return client.refetchQueries({ queryKey: keys.day(input.date) }, { cancelRefetch: false });
    },
  });
}

export type CatalogKind = 'containers' | 'foods' | 'tags' | 'medications' | 'symptoms' | 'lab-tests' | 'usual-meals';

type CatalogInputs = {
  containers: ContainerInput;
  foods: FoodInput;
  tags: TagInput;
  medications: MedicationDefInput;
  symptoms: SymptomDefInput;
  'lab-tests': LabTestInput;
  'usual-meals': UsualMealInput;
};
type CatalogDtos = {
  containers: ContainerDto;
  foods: FoodDto;
  tags: TagDto;
  medications: MedicationDefDto;
  symptoms: SymptomDefDto;
  'lab-tests': LabTestDto;
  'usual-meals': UsualMealDto;
};

export function useSaveCatalogItem<K extends CatalogKind>(kind: K) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: CatalogInputs[K] }) =>
      id ? api.put<CatalogDtos[K]>(`/${kind}/${id}`, input) : api.post<CatalogDtos[K]>(`/${kind}`, input),
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.catalog });
      // A day says which usual meals it has.
      void client.invalidateQueries({ queryKey: [kind === 'usual-meals' ? 'day' : 'analysis'] });
    },
  });
}

export function useDeleteCatalogItem(kind: CatalogKind) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/${kind}/${id}?baseRev=${rev}`),
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.catalog });
      if (kind === 'usual-meals') void client.invalidateQueries({ queryKey: ['day'] });
    },
  });
}

export type ImportMode = 'merge' | 'replace' | 'add';

export function useImport() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ file, mode, force }: { file: File; mode: ImportMode; force: boolean }) =>
      api.upload<ImportReportDto>(`/import?mode=${mode}&force=${force}`, file),
    onSuccess: () => client.invalidateQueries(),
  });
}

// ---- Food challenges ------------------------------------------------------------------------

export function useChallenges() {
  return useQuery({ queryKey: keys.challenges, queryFn: () => api.get<ChallengeDto[]>('/challenges'), staleTime: 30_000 });
}

export function useChallengeEvaluation(id: string) {
  return useQuery({
    queryKey: keys.challenge(id),
    queryFn: () => api.get<ChallengeEvaluationDto>(`/challenges/${encodeURIComponent(id)}/evaluation`),
  });
}

export function useChallengePrecheck(foodId: string | null, startDate: string) {
  return useQuery({
    queryKey: keys.challengePrecheck(foodId ?? '', startDate),
    queryFn: () =>
      api.get<ChallengePrecheckDto>(`/challenges/precheck?foodId=${encodeURIComponent(foodId ?? '')}&startDate=${startDate}`),
    enabled: foodId !== null && /^\d{4}-\d{2}-\d{2}$/.test(startDate),
  });
}

function useInvalidateChallenges() {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: keys.challenges });
    void client.invalidateQueries({ queryKey: keys.overview });
  };
}

export function useSaveChallenge() {
  const invalidate = useInvalidateChallenges();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: ChallengeInput }) =>
      id ? api.put<ChallengeDto>(`/challenges/${id}`, input) : api.post<ChallengeDto>('/challenges', input),
    onSettled: invalidate,
  });
}

export function useDeleteChallenge() {
  const invalidate = useInvalidateChallenges();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/challenges/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

/** Copies a confirmed verdict into the food's tolerance – only on this explicit action. */
export function useApplyVerdict() {
  const client = useQueryClient();
  const invalidate = useInvalidateChallenges();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: ApplyVerdictInput }) => api.post<FoodDto>(`/challenges/${id}/apply-verdict`, input),
    onSettled: () => {
      invalidate();
      void client.invalidateQueries({ queryKey: keys.catalog });
      void client.invalidateQueries({ queryKey: ['analysis'] });
    },
  });
}

// ---- Trials (ADR 0025) ----------------------------------------------------------------------

export function useTrials() {
  return useQuery({ queryKey: keys.trials, queryFn: () => api.get<TrialGroupDto[]>('/trials'), staleTime: 30_000 });
}

export function useTrialReport(id: string) {
  return useQuery({ queryKey: keys.trialReport(id), queryFn: () => api.get<TrialReportDto>(`/trials/${encodeURIComponent(id)}/report`) });
}

/** What is to be known before [input] is tried; null while it is not said yet what it is. */
export function useTrialCheck(input: Pick<TrialInput, 'kind' | 'foodItemId' | 'medicationDefId' | 'title' | 'dose' | 'startDate' | 'endDate'> | null) {
  const query = filterQuery(input ?? {});
  return useQuery({
    queryKey: keys.trialCheck(query),
    queryFn: () => api.get<TrialCheckDto>(`/trials/check?${query}`),
    enabled: input !== null,
    placeholderData: keepPreviousData,
  });
}

/** A trial changes what counts as taken and as eaten, and through both the analysis. */
function useInvalidateTrials() {
  const client = useQueryClient();
  const invalidate = useInvalidateSchedules();
  return () => {
    invalidate();
    void client.invalidateQueries({ queryKey: keys.trials });
  };
}

export function useStartTrial() {
  const invalidate = useInvalidateTrials();
  return useMutation({ mutationFn: (input: TrialInput) => api.post<TrialDto>('/trials', input), onSettled: invalidate });
}

export function useSaveTrial() {
  const invalidate = useInvalidateTrials();
  return useMutation({ mutationFn: ({ id, input }: { id: string; input: TrialInput }) => api.put<TrialDto>(`/trials/${id}`, input), onSettled: invalidate });
}

export function useEndTrial() {
  const invalidate = useInvalidateTrials();
  return useMutation({ mutationFn: ({ id, input }: { id: string; input: TrialEndInput }) => api.post<TrialDto>(`/trials/${id}/end`, input), onSettled: invalidate });
}

/** Says that the person did without on a day, or not after all; pending until the day shows it. */
export function useSetTrialDay() {
  const client = useQueryClient();
  const invalidate = useInvalidateTrials();
  return useMutation({
    mutationFn: ({ id, date, input }: { id: string; date: string; input: TrialDayInput }) => api.put<TrialDto>(`/trials/${id}/days/${date}`, input),
    onSettled: (_data, _error, { date }) => {
      invalidate();
      return client.refetchQueries({ queryKey: keys.day(date) }, { cancelRefetch: false });
    },
  });
}

export function useTrialVerdict() {
  const invalidate = useInvalidateTrials();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: TrialVerdictInput }) => api.put<TrialDto>(`/trials/${id}/verdict`, input),
    onSettled: invalidate,
  });
}

/** Takes the verdict over as the food's tolerance – only after an explicit confirmation. */
export function useApplyTrialVerdict() {
  const client = useQueryClient();
  const invalidate = useInvalidateTrials();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: ApplyVerdictInput }) => api.post<FoodDto>(`/trials/${id}/apply-verdict`, input),
    onSettled: () => {
      invalidate();
      void client.invalidateQueries({ queryKey: keys.catalog });
    },
  });
}

export function useDeleteTrial() {
  const invalidate = useInvalidateTrials();
  return useMutation({ mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/trials/${id}?baseRev=${rev}`), onSettled: invalidate });
}

// ---- Therapy phases -------------------------------------------------------------------------

export function useSchedules() {
  return useQuery({ queryKey: keys.schedules, queryFn: () => api.get<ScheduleDto[]>('/medication-schedules'), staleTime: 30_000 });
}

export function useScheduleSuggestions() {
  return useQuery({ queryKey: keys.scheduleSuggestions, queryFn: () => api.get<ScheduleSuggestionDto[]>('/medication-schedules/suggestions') });
}

export function useTherapyReport() {
  return useQuery({ queryKey: keys.therapy, queryFn: () => api.get<TherapyReportDto>('/analysis/medications'), staleTime: ANALYSIS_STALE });
}

/** Phases change analysis blocks, before/after comparisons and challenge checks. */
function useInvalidateSchedules() {
  const client = useQueryClient();
  return () => {
    // The planned intakes show up wherever a day does.
    for (const queryKey of [keys.schedules, ['day'], ['days'], ['timeline'], ['analysis'], keys.challenges, keys.overview, ['vitals']]) {
      void client.invalidateQueries({ queryKey });
    }
  };
}

export function useSaveSchedule() {
  const invalidate = useInvalidateSchedules();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: ScheduleInput }) =>
      id ? api.put<ScheduleDto>(`/medication-schedules/${id}`, input) : api.post<ScheduleDto>('/medication-schedules', input),
    onSettled: invalidate,
  });
}

export function useChangeSchedule() {
  const invalidate = useInvalidateSchedules();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: ScheduleChangeInput }) => api.post<ScheduleDto>(`/medication-schedules/${id}/change`, input),
    onSettled: invalidate,
  });
}

/** Switches a regular medication off, until a day or until further notice. */
export function useStopMedication() {
  const invalidate = useInvalidateSchedules();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: ScheduleStopInput }) => api.post<ScheduleDto[]>(`/medications/${id}/stop`, input),
    onSettled: invalidate,
  });
}

export function useResumeMedication() {
  const invalidate = useInvalidateSchedules();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: ScheduleResumeInput }) => api.post<ScheduleDto[]>(`/medications/${id}/resume`, input),
    onSettled: invalidate,
  });
}

/** Notes that a planned intake was left out or had another dose, or that it was as planned after all. */
export function useSaveIntakeException() {
  const invalidate = useInvalidateData();
  return useMutation({
    mutationFn: (input: IntakeExceptionInput) => api.put<IntakeExceptionDto>('/intake-exceptions', input),
    onSettled: invalidate,
  });
}

export function useDeleteSchedule() {
  const invalidate = useInvalidateSchedules();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/medication-schedules/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

// ---- Lab values ------------------------------------------------------------------------------

export interface LabResultFilter {
  testId?: string;
  episodeId?: string;
  from?: string;
  to?: string;
}

function filterQuery(filter: object): string {
  const params = new URLSearchParams();
  for (const [key, value] of Object.entries(filter)) if (value) params.set(key, String(value));
  return params.toString();
}

export function useLabReport() {
  return useQuery({ queryKey: keys.labReport, queryFn: () => api.get<LabReportDto>('/labs/report'), staleTime: 30_000 });
}

export function useLabResults(filter: LabResultFilter = {}, enabled = true) {
  const qs = filterQuery(filter);
  return useQuery({
    queryKey: keys.labResults(qs),
    queryFn: () => api.get<LabResultDto[]>(`/lab-results?${qs}`),
    enabled,
    staleTime: 30_000,
  });
}

/** Lab values show up in the lab page, the day and the reaction. */
function useInvalidateLabs() {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: ['labs'] });
    void client.invalidateQueries({ queryKey: ['day'] });
  };
}

export function useSaveLabResult() {
  const invalidate = useInvalidateLabs();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: LabResultInput }) =>
      id ? api.put<LabResultDto>(`/lab-results/${id}`, input) : api.post<LabResultDto>('/lab-results', input),
    onSettled: invalidate,
  });
}

/** All values of one report at once – saved completely or not at all. */
export function useSaveLabReport() {
  const invalidate = useInvalidateLabs();
  return useMutation({
    mutationFn: (input: LabResultBatchInput) => api.post<LabResultDto[]>('/lab-results/batch', input),
    onSettled: invalidate,
  });
}

export function useDeleteLabResult() {
  const invalidate = useInvalidateLabs();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/lab-results/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

// ---- Documents and photos --------------------------------------------------------------------

export interface AttachmentFilter {
  episodeId?: string;
  challengeId?: string;
  date?: string;
  from?: string;
  to?: string;
  kind?: 'PHOTO' | 'DOCUMENT';
}

export function useAttachments(filter: AttachmentFilter = {}, enabled = true) {
  const qs = filterQuery(filter);
  return useQuery({
    queryKey: keys.attachments(qs),
    queryFn: () => api.get<AttachmentDto[]>(`/attachments?${qs}`),
    enabled,
    staleTime: 30_000,
  });
}

/** Files appear in the gallery, the day, reactions and challenges; deleting one unlinks lab values. */
export function useInvalidateFiles() {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: ['attachments'] });
    void client.invalidateQueries({ queryKey: ['files'] });
    void client.invalidateQueries({ queryKey: ['day'] });
    void client.invalidateQueries({ queryKey: ['labs'] });
  };
}

export function useSaveAttachment() {
  const invalidate = useInvalidateFiles();
  return useMutation({
    mutationFn: ({ id, input }: { id: string; input: AttachmentInput }) => api.put<AttachmentDto>(`/attachments/${id}`, input),
    onSettled: invalidate,
  });
}

export function useDeleteAttachment() {
  const invalidate = useInvalidateFiles();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/attachments/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

export function useFileStats() {
  return useQuery({ queryKey: keys.fileStats, queryFn: () => api.get<FileStatsDto>('/files/stats') });
}

export function useCleanupFiles() {
  const invalidate = useInvalidateFiles();
  return useMutation({ mutationFn: () => api.post<FileCleanupDto>('/files/cleanup'), onSettled: invalidate });
}

// ---- Vital signs and stand tests -------------------------------------------------------------

export function useVitalsReport(from: string, to: string) {
  return useQuery({
    queryKey: keys.vitalsReport(from, to),
    queryFn: () => api.get<VitalsReportDto>(`/vitals/report?from=${from}&to=${to}`),
    placeholderData: keepPreviousData,
  });
}

export function useStandTests() {
  return useQuery({ queryKey: keys.standTests, queryFn: () => api.get<StandTestItemDto[]>('/stand-tests') });
}

export function useStandTestEvaluation(id: string) {
  return useQuery({
    queryKey: keys.standTest(id),
    queryFn: () => api.get<StandTestEvaluationDto>(`/stand-tests/${encodeURIComponent(id)}/evaluation`),
  });
}

export function useStandTestPrecheck(enabled = true) {
  return useQuery({
    queryKey: keys.standTestPrecheck,
    queryFn: () => api.get<StandTestPrecheckDto>('/stand-tests/precheck'),
    enabled,
    staleTime: 0,
  });
}

/** Stand tests show up on the vitals page and in the journal. */
function useInvalidateStandTests() {
  const client = useQueryClient();
  return () => {
    void client.invalidateQueries({ queryKey: keys.standTests });
    void client.invalidateQueries({ queryKey: ['day'] });
  };
}

export function useSaveStandTest() {
  const invalidate = useInvalidateStandTests();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: StandTestInput }) =>
      id ? api.put<StandTestDto>(`/stand-tests/${id}`, input) : api.post<StandTestDto>('/stand-tests', input),
    onSettled: invalidate,
  });
}

export function useDeleteStandTest() {
  const invalidate = useInvalidateStandTests();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/stand-tests/${id}?baseRev=${rev}`),
    onSettled: invalidate,
  });
}

// ---- Profile and doctor's report --------------------------------------------------------------

export function useProfile() {
  return useQuery({ queryKey: keys.profile, queryFn: () => api.get<ProfileDto>('/profile') });
}

export function useSaveProfile() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (input: ProfileInput) => api.put<ProfileDto>('/profile', input),
    onSuccess: (profile) => client.setQueryData(keys.profile, profile),
    onSettled: () => {
      void client.invalidateQueries({ queryKey: keys.profile });
      void client.invalidateQueries({ queryKey: ['reports'] });
    },
  });
}

/** A printed snapshot: no refetch on focus, so the page does not change while the print dialog is open. */
export function useDoctorReport(from: string, to: string, enabled = true) {
  return useQuery({
    queryKey: keys.doctorReport(from, to),
    queryFn: () => api.get<DoctorReportDto>(`/reports/doctor?from=${from}&to=${to}`),
    enabled,
    staleTime: Infinity,
    refetchOnWindowFocus: false,
  });
}

// ---- Paired devices ----------------------------------------------------------------------------

/** Paired devices; [refetchInterval] polls while a pairing code is on screen. */
export function useDevices(refetchInterval: number | false = false) {
  return useQuery({ queryKey: keys.devices, queryFn: () => api.get<DeviceDto[]>('/devices'), refetchInterval });
}

export function useCreatePairingCode() {
  return useMutation({ mutationFn: () => api.post<PairingCodeDto>('/devices/pairing') });
}

export function useRevokeDevice() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => api.delete<void>(`/devices/${id}`),
    onSettled: () => client.invalidateQueries({ queryKey: keys.devices }),
  });
}

/**
 * Keeps the open views current while another device or tab writes: listens to the server's event stream
 * (`/api/events`) and refreshes the affected queries. The browser reconnects by itself.
 */
export function useLiveUpdates(enabled: boolean) {
  const client = useQueryClient();
  useEffect(() => {
    if (!enabled || typeof EventSource === 'undefined') return;
    const revs = createRevTracker();
    let source: EventSource | null = null;
    const open = () => {
      if (source) return;
      source = new EventSource('/api/events');
      source.addEventListener('ready', (event) => {
        const ready = JSON.parse((event as MessageEvent<string>).data) as ReadyEventDto;
        if (revs.ready(ready.rev)) void client.invalidateQueries();
      });
      source.addEventListener('change', (event) => {
        const change = JSON.parse((event as MessageEvent<string>).data) as ChangeEventDto;
        revs.change(change.rev);
        const keys = queryKeysFor(change.tables);
        if (keys === null) void client.invalidateQueries();
        else for (const queryKey of keys) void client.invalidateQueries({ queryKey });
      });
      source.addEventListener('reset', () => void client.invalidateQueries());
    };
    const close = () => {
      source?.close();
      source = null;
    };
    // Hidden tabs hand their connection back: over HTTP/1.1 a browser keeps only six per server.
    const onVisibility = () => (document.visibilityState === 'hidden' ? close() : open());
    if (document.visibilityState !== 'hidden') open();
    document.addEventListener('visibilitychange', onVisibility);
    return () => {
      document.removeEventListener('visibilitychange', onVisibility);
      close();
    };
  }, [client, enabled]);
}
