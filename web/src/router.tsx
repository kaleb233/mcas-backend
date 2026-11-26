import { createRootRoute, createRoute, createRouter, lazyRouteComponent, Outlet, redirect } from '@tanstack/react-router';
import type { EntryKind } from './api/hooks';
import { AppLayout } from './components/AppLayout';
import { ComingSoonPage, type SoonFeature } from './components/ComingSoon';
import { LoginPage, SetupPage } from './features/auth/AuthPages';
import { FoodsPage } from './features/catalog/FoodsPage';
import { MedicationsPage } from './features/catalog/MedicationsPage';
import { ReactionsPage } from './features/reactions/ReactionsPage';
import { JournalPage } from './features/journal/JournalPage';
import { SettingsPage, type SettingsTab } from './features/settings/SettingsPage';
import { TablePage } from './features/table/TablePage';

const ENTRY_KINDS: EntryKind[] = ['drink', 'meal', 'medication', 'tag', 'night', 'symptom', 'episode'];
const SETTINGS_TABS: SettingsTab[] = ['data', 'backups', 'catalogs', 'account', 'appearance', 'about'];
const SOON: SoonFeature[] = ['overview', 'analysis', 'challenges', 'reports', 'labs', 'vitals'];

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
const foodsRoute = createRoute({ getParentRoute: () => appRoute, path: '/foods', component: FoodsPage });
const medicationsRoute = createRoute({ getParentRoute: () => appRoute, path: '/medications', component: MedicationsPage });
const reactionsRoute = createRoute({ getParentRoute: () => appRoute, path: '/reactions', component: ReactionsPage });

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

const soonRoute = createRoute({
  getParentRoute: () => appRoute,
  path: '/soon/$feature',
  beforeLoad: ({ params }) => {
    if (!SOON.includes(params.feature as SoonFeature)) throw redirect({ to: '/journal' });
  },
  component: ComingSoonPage,
});

const routeTree = rootRoute.addChildren([
  setupRoute,
  loginRoute,
  appRoute.addChildren([
    indexRoute,
    journalRoute,
    tableRoute,
    trendsRoute,
    foodsRoute,
    medicationsRoute,
    reactionsRoute,
    settingsRoute,
    soonRoute,
  ]),
]);

export const router = createRouter({ routeTree, defaultPreload: 'intent', scrollRestoration: true });

declare module '@tanstack/react-router' {
  interface Register {
    router: typeof router;
  }
}
