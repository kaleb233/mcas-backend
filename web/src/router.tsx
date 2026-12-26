import { createRootRoute, createRoute, createRouter, lazyRouteComponent, Outlet, redirect } from '@tanstack/react-router';
import type { EntryKind } from './api/hooks';
import { AppLayout } from './components/AppLayout';
import { PageError } from './components/PageError';
import { LoginPage, SetupPage } from './features/auth/AuthPages';
import { ChallengeDetailPage } from './features/challenges/ChallengeDetailPage';
import { ChallengesPage } from './features/challenges/ChallengesPage';
import { FoodsPage } from './features/catalog/FoodsPage';
import { OverviewPage } from './features/overview/OverviewPage';
import { ReactionsPage } from './features/reactions/ReactionsPage';
import { JournalPage } from './features/journal/JournalPage';
import { SettingsPage, type SettingsTab } from './features/settings/SettingsPage';
import { TablePage } from './features/table/TablePage';
import { TrialPage } from './features/trials/TrialPage';
import { TrialsPage } from './features/trials/TrialsPage';

const ENTRY_KINDS: EntryKind[] = ['drink', 'meal', 'medication', 'tag', 'night', 'symptom', 'episode', 'vital'];
const SETTINGS_TABS: SettingsTab[] = ['data', 'backups', 'catalogs', 'devices', 'account', 'appearance', 'about'];
const REPORT_TABS: ReportsTab[] = ['doctor', 'card'];
const VITALS_TABS: VitalsTab[] = ['measurements', 'stand-tests'];
const LAB_TABS: LabsTab[] = ['results', 'files'];
const MEDICATION_TABS: MedicationsTab[] = ['phases', 'catalog'];
const FOOD_TABS: FoodsTab[] = ['catalog', 'usual'];
const ANALYSIS_TABS: AnalysisTab[] = ['triggers', 'days', 'correlations'];

const rootRoute = createRootRoute({ component: Outlet });

const setupRoute = createRoute({ getParentRoute: () => rootRoute, path: '/setup', component: SetupPage });
const loginRoute = createRoute({ getParentRoute: () => rootRoute, path: '/login', component: LoginPage });

const appRoute = createRoute({ getParentRoute: () => rootRoute, id: 'app', component: AppLayout });

const indexRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/',
  beforeLoad: () => {
    throw redirect({ to: '/journal' });
  },
});

export interface JournalSearch {
  date?: string;
  add?: EntryKind;
}

const journalRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/journal',
  validateSearch: (search: Record<string, unknown>): JournalSearch => ({
    date: typeof search.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(search.date) ? search.date : undefined,
    add: ENTRY_KINDS.includes(search.add as EntryKind) ? (search.add as EntryKind) : undefined,
  }),
  component: JournalPage,
});

const tableRoute = createRoute({ getParentRoute: () => appRoute, path: '/table', component: TablePage });
const trendsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/trends',
  component: lazyRouteComponent(() => import('./features/trends/TrendsPage'), 'TrendsPage'),
});
export type FoodsTab = 'catalog' | 'usual';

export interface FoodsSearch {
  tab?: FoodsTab;
}

const foodsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/foods',
  validateSearch: (search: Record<string, unknown>): FoodsSearch => ({
    tab: FOOD_TABS.includes(search.tab as FoodsTab) ? (search.tab as FoodsTab) : undefined,
  }),
  component: FoodsPage,
});
export type MedicationsTab = 'phases' | 'catalog';

export interface MedicationsSearch {
  tab?: MedicationsTab;
}

const medicationsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/medications',
  validateSearch: (search: Record<string, unknown>): MedicationsSearch => ({
    tab: MEDICATION_TABS.includes(search.tab as MedicationsTab) ? (search.tab as MedicationsTab) : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/catalog/MedicationsPage'), 'MedicationsPage'),
});

export interface ChallengesSearch {
  /** Opens the assistant for this food. */
  new?: string;
}

const challengesRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/challenges',
  validateSearch: (search: Record<string, unknown>): ChallengesSearch => ({
    new: typeof search.new === 'string' && /^[\w-]+$/.test(search.new) ? search.new : undefined,
  }),
  component: ChallengesPage,
});

const challengeRoute = createRoute({ getParentRoute: () => appRoute, path: '/challenges/$challengeId', component: ChallengeDetailPage });

export interface TrialsSearch {
  /** Opens the form for a trial with this food. */
  food?: string;
}

const trialsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/trials',
  validateSearch: (search: Record<string, unknown>): TrialsSearch => ({
    food: typeof search.food === 'string' && /^[\w-]+$/.test(search.food) ? search.food : undefined,
  }),
  component: TrialsPage,
});

const trialRoute = createRoute({ getParentRoute: () => appRoute, path: '/trials/$trialId', component: TrialPage });
export interface ReactionsSearch {
  /** Opens this reaction. */
  episode?: string;
}

const reactionsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/reactions',
  validateSearch: (search: Record<string, unknown>): ReactionsSearch => ({
    episode: typeof search.episode === 'string' && /^[\w-]+$/.test(search.episode) ? search.episode : undefined,
  }),
  component: ReactionsPage,
});

export type LabsTab = 'results' | 'files';

export interface LabsSearch {
  tab?: LabsTab;
  /** Selected lab test. */
  test?: string;
}

const labsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/labs',
  validateSearch: (search: Record<string, unknown>): LabsSearch => ({
    tab: LAB_TABS.includes(search.tab as LabsTab) ? (search.tab as LabsTab) : undefined,
    test: typeof search.test === 'string' && /^[\w-]+$/.test(search.test) ? search.test : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/labs/LabsPage'), 'LabsPage'),
});
export type VitalsTab = 'measurements' | 'stand-tests';

export interface VitalsSearch {
  tab?: VitalsTab;
}

const vitalsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/vitals',
  validateSearch: (search: Record<string, unknown>): VitalsSearch => ({
    tab: VITALS_TABS.includes(search.tab as VitalsTab) ? (search.tab as VitalsTab) : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/vitals/VitalsPage'), 'VitalsPage'),
});

export interface StandTestNewSearch {
  mode?: 'guided' | 'manual';
  /** Fill the manual form from the unsaved guided test in this browser. */
  fromDraft?: boolean;
}

const standTestNewRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/vitals/stand-tests/new',
  validateSearch: (search: Record<string, unknown>): StandTestNewSearch => ({
    mode: search.mode === 'guided' || search.mode === 'manual' ? search.mode : undefined,
    fromDraft: search.fromDraft === true || search.fromDraft === 'true' ? true : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/vitals/StandTestNewPage'), 'StandTestNewPage'),
});

export interface StandTestSearch {
  edit?: boolean;
}

const standTestRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/vitals/stand-tests/$testId',
  validateSearch: (search: Record<string, unknown>): StandTestSearch => ({
    edit: search.edit === true || search.edit === 'true' ? true : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/vitals/StandTestDetailPage'), 'StandTestDetailPage'),
});

export type ReportsTab = 'doctor' | 'card';

export interface ReportsSearch {
  tab?: ReportsTab;
}

const reportsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/reports',
  validateSearch: (search: Record<string, unknown>): ReportsSearch => ({
    tab: REPORT_TABS.includes(search.tab as ReportsTab) ? (search.tab as ReportsTab) : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/reports/ReportsPage'), 'ReportsPage'),
});

/** Print pages: outside the app frame, which would shift the paper; the layout checks the session itself. */
const printRoute = createRoute({
  getParentRoute: () => rootRoute,
  path: '/print',
  component: lazyRouteComponent(() => import('./features/reports/PrintPages'), 'PrintLayout'),
});
const printReportRoute = createRoute({
  getParentRoute: () => printRoute,
  path: '/report',
  component: lazyRouteComponent(() => import('./features/reports/PrintPages'), 'PrintReportPage'),
});
const printCardRoute = createRoute({
  getParentRoute: () => printRoute,
  path: '/card',
  component: lazyRouteComponent(() => import('./features/reports/PrintPages'), 'PrintCardPage'),
});

const overviewRoute = createRoute({ getParentRoute: () => appRoute, path: '/overview', component: OverviewPage });

export type AnalysisTab = 'triggers' | 'days' | 'correlations';

export interface AnalysisSearch {
  tab?: AnalysisTab;
  key?: string;
}

const analysisRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/analysis',
  validateSearch: (search: Record<string, unknown>): AnalysisSearch => ({
    tab: ANALYSIS_TABS.includes(search.tab as AnalysisTab) ? (search.tab as AnalysisTab) : undefined,
    key: typeof search.key === 'string' && /^[a-z]+:[\w-]+$/i.test(search.key) ? search.key : undefined,
  }),
  component: lazyRouteComponent(() => import('./features/analysis/AnalysisPage'), 'AnalysisPage'),
});

export interface SettingsSearch {
  tab?: SettingsTab;
}

const settingsRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/settings',
  validateSearch: (search: Record<string, unknown>): SettingsSearch => ({
    tab: SETTINGS_TABS.includes(search.tab as SettingsTab) ? (search.tab as SettingsTab) : undefined,
  }),
  component: SettingsPage,
});

const routeTree = rootRoute.addChildren([
  setupRoute,
  loginRoute,
  printRoute.addChildren([printReportRoute, printCardRoute]),
  appRoute.addChildren([
    indexRoute,
    journalRoute,
    tableRoute,
    trendsRoute,
    foodsRoute,
    medicationsRoute,
    reactionsRoute,
    overviewRoute,
    analysisRoute,
    trialsRoute,
    trialRoute,
    challengesRoute,
    challengeRoute,
    labsRoute,
    vitalsRoute,
    standTestNewRoute,
    standTestRoute,
    settingsRoute,
    reportsRoute,
  ]),
]);

export const router = createRouter({ routeTree, defaultPreload: 'intent', scrollRestoration: true, defaultErrorComponent: PageError });

declare module '@tanstack/react-router' {
  interface Register {
    router: typeof router;
  }
}
