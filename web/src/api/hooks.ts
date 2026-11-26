import { keepPreviousData, useMutation, useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from './client';
import type {
  BackupDto,
  CatalogDto,
  ContainerDto,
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
  SymptomDefDto,
  SymptomDefInput,
  SymptomEntryDto,
  SymptomEntryInput,
  TagDto,
  TagInput,
  TimelineDto,
  UserDto,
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
};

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
  };
}

export type EntryKind = 'drink' | 'meal' | 'medication' | 'tag' | 'night' | 'symptom' | 'episode';

const entryPaths: Record<EntryKind, string> = {
  drink: '/drinks',
  meal: '/meals',
  medication: '/medication-entries',
  tag: '/day-tags',
  night: '/night-entries',
  symptom: '/symptom-entries',
  episode: '/episodes',
};

type EntryInputs = {
  drink: DrinkInput;
  meal: MealInput;
  medication: MedicationEntryInput;
  tag: DayTagInput;
  night: NightEntryInput;
  symptom: SymptomEntryInput;
  episode: EpisodeInput;
};

type EntryDtos = {
  drink: DrinkDto;
  meal: MealDto;
  medication: MedicationEntryDto;
  tag: DayTagDto;
  night: NightEntryDto;
  symptom: SymptomEntryDto;
  episode: EpisodeDto;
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

export function usePatchDailyLog(date: string) {
  const client = useQueryClient();
  const invalidate = useInvalidateData();
  return useMutation({
    mutationFn: (patch: Partial<Record<keyof DailyLogDto, unknown>>) => api.patch<DailyLogDto>(`/daily-logs/${date}`, patch),
    onSuccess: (log) => {
      client.setQueryData<DayDetailDto>(keys.day(date), (old) => (old ? { ...old, dailyLog: log } : old));
    },
    onSettled: invalidate,
  });
}

export type CatalogKind = 'containers' | 'foods' | 'tags' | 'medications' | 'symptoms';

type CatalogInputs = {
  containers: ContainerInput;
  foods: FoodInput;
  tags: TagInput;
  medications: MedicationDefInput;
  symptoms: SymptomDefInput;
};
type CatalogDtos = {
  containers: ContainerDto;
  foods: FoodDto;
  tags: TagDto;
  medications: MedicationDefDto;
  symptoms: SymptomDefDto;
};

export function useSaveCatalogItem<K extends CatalogKind>(kind: K) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, input }: { id?: string; input: CatalogInputs[K] }) =>
      id ? api.put<CatalogDtos[K]>(`/${kind}/${id}`, input) : api.post<CatalogDtos[K]>(`/${kind}`, input),
    onSettled: () => client.invalidateQueries({ queryKey: keys.catalog }),
  });
}

export function useDeleteCatalogItem(kind: CatalogKind) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, rev }: { id: string; rev: number }) => api.delete(`/${kind}/${id}?baseRev=${rev}`),
    onSettled: () => client.invalidateQueries({ queryKey: keys.catalog }),
  });
}

export function useImport() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ file, mode, force }: { file: File; mode: 'merge' | 'replace'; force: boolean }) =>
      api.upload<ImportReportDto>(`/import?mode=${mode}&force=${force}`, file),
    onSuccess: () => client.invalidateQueries(),
  });
}
