// Generated from the server's Kotlin DTOs (TypeScriptGenerator.kt). Do not edit by hand.
// Regenerate: UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'

export interface InfoDto {
  name: string;
  version: string;
  schemaVersion: string;
  timeZone: string;
  needsSetup: boolean;
  serverTime: number;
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
}

export interface DayMedicationDto {
  medicationDefId: string;
  dose: number | null;
}

export interface ContainerInput {
  name: string;
  volumeMl: number;
  sortOrder?: number;
  isActive?: boolean;
  baseRev?: number | null;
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
}

export interface TagInput {
  name: string;
  category?: string;
  color?: string | null;
  sortOrder?: number;
  isActive?: boolean;
  symptomDefId?: string | null;
  baseRev?: number | null;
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
}

export interface DrinkInput {
  date: string;
  timestamp: number;
  containerId?: string | null;
  volumeMl: number;
  isNight?: boolean;
  comment?: string | null;
  baseRev?: number | null;
}

export interface MealInput {
  date: string;
  timestamp: number;
  size?: string;
  preparation?: string | null;
  comment?: string | null;
  foodIds?: string[];
  baseRev?: number | null;
}

export interface MedicationEntryInput {
  date: string;
  timestamp: number;
  medicationDefId: string;
  dose?: number | null;
  comment?: string | null;
  baseRev?: number | null;
}

export interface DayTagInput {
  date: string;
  tagId: string;
  timestamp?: number | null;
  comment?: string | null;
  baseRev?: number | null;
}

export interface NightEntryInput {
  date: string;
  wakeTime: number;
  drinkVolumeMl?: number | null;
  comment?: string | null;
  baseRev?: number | null;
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
}

export interface EpisodeSummaryDto {
  episode: EpisodeDto;
  symptomEntryIds: string[];
  symptomDefIds: string[];
  medicationEntryIds: string[];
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
}
