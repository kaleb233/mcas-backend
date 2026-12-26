import {
  ActionIcon,
  AppShell,
  Burger,
  Center,
  Group,
  Kbd,
  Loader,
  Menu,
  NavLink,
  ScrollArea,
  Stack,
  Text,
  Title,
  Tooltip,
  UnstyledButton,
  useComputedColorScheme,
  useMantineColorScheme,
} from '@mantine/core';
import { useDisclosure } from '@mantine/hooks';
import { Spotlight, spotlight, type SpotlightActionData } from '@mantine/spotlight';
import {
  IconActivityHeartbeat,
  IconAlertTriangle,
  IconApple,
  IconBook2,
  IconChartLine,
  IconCup,
  IconFileText,
  IconFlask2,
  IconLayoutDashboard,
  IconLogout,
  IconMicroscope,
  IconMoon,
  IconPill,
  IconSearch,
  IconSettings,
  IconStethoscope,
  IconSun,
  IconTable,
  IconTag,
  IconToolsKitchen2,
  IconUser,
  IconZzz,
} from '@tabler/icons-react';
import { useQueryClient } from '@tanstack/react-query';
import { Outlet, useLocation, useNavigate } from '@tanstack/react-router';
import { useEffect, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { api, isApiError } from '../api/client';
import { useInfo, useLiveUpdates, useMe, type EntryKind } from '../api/hooks';
import { clearJob } from '../lib/reports';

interface NavItem {
  label: string;
  icon: ReactNode;
  to: string;
  /** Another page that belongs to it. */
  also?: string;
}

export function AppLayout() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const location = useLocation();
  const client = useQueryClient();
  const [opened, { toggle, close }] = useDisclosure();
  const info = useInfo();
  const me = useMe();
  useLiveUpdates(Boolean(me.data));
  const { setColorScheme } = useMantineColorScheme();
  const scheme = useComputedColorScheme('light');

  useEffect(() => {
    if (info.data?.needsSetup) void navigate({ to: '/setup' });
    else if (me.error && isApiError(me.error) && me.error.status === 401) void navigate({ to: '/login' });
  }, [info.data, me.error, navigate]);

  useEffect(() => close(), [location.pathname, close]);

  if (!me.data) {
    return (
      <Center h="100vh">
        <Loader />
      </Center>
    );
  }

  const groups: { label: string; items: NavItem[] }[] = [
    {
      label: t('nav.capture'),
      items: [
        { label: t('nav.journal'), icon: <IconBook2 size={18} />, to: '/journal' },
        { label: t('nav.table'), icon: <IconTable size={18} />, to: '/table' },
        { label: t('nav.reactions'), icon: <IconAlertTriangle size={18} />, to: '/reactions' },
      ],
    },
    {
      label: t('nav.analyze'),
      items: [
        { label: t('nav.overview'), icon: <IconLayoutDashboard size={18} />, to: '/overview' },
        { label: t('nav.trends'), icon: <IconChartLine size={18} />, to: '/trends' },
        { label: t('nav.analysis'), icon: <IconMicroscope size={18} />, to: '/analysis' },
        { label: t('nav.trials'), icon: <IconFlask2 size={18} />, to: '/trials', also: '/challenges' },
        { label: t('nav.reports'), icon: <IconFileText size={18} />, to: '/reports' },
      ],
    },
    {
      label: t('nav.data'),
      items: [
        { label: t('nav.foods'), icon: <IconApple size={18} />, to: '/foods' },
        { label: t('nav.medications'), icon: <IconPill size={18} />, to: '/medications' },
        { label: t('nav.labs'), icon: <IconStethoscope size={18} />, to: '/labs' },
        { label: t('nav.vitals'), icon: <IconActivityHeartbeat size={18} />, to: '/vitals' },
      ],
    },
  ];

  const go = (to: string) => void navigate({ to });
  const quickAdd = (kind: EntryKind) => void navigate({ to: '/journal', search: (prev) => ({ ...prev, add: kind }) });

  const actions: SpotlightActionData[] = [
    { id: 'add-drink', label: `${t('journal.quickAdd')}: ${t('journal.drink')}`, leftSection: <IconCup size={18} />, onClick: () => quickAdd('drink') },
    { id: 'add-meal', label: `${t('journal.quickAdd')}: ${t('journal.meal')}`, leftSection: <IconToolsKitchen2 size={18} />, onClick: () => quickAdd('meal') },
    { id: 'add-medication', label: `${t('journal.quickAdd')}: ${t('journal.medication')}`, leftSection: <IconPill size={18} />, onClick: () => quickAdd('medication') },
    { id: 'add-tag', label: `${t('journal.quickAdd')}: ${t('journal.tag')}`, leftSection: <IconTag size={18} />, onClick: () => quickAdd('tag') },
    { id: 'add-night', label: `${t('journal.quickAdd')}: ${t('journal.night')}`, leftSection: <IconZzz size={18} />, onClick: () => quickAdd('night') },
    { id: 'add-symptom', label: `${t('journal.quickAdd')}: ${t('journal.symptom')}`, leftSection: <IconStethoscope size={18} />, onClick: () => quickAdd('symptom') },
    { id: 'add-episode', label: `${t('journal.quickAdd')}: ${t('journal.episode')}`, leftSection: <IconAlertTriangle size={18} />, onClick: () => quickAdd('episode') },
    { id: 'add-vital', label: `${t('journal.quickAdd')}: ${t('journal.vital')}`, leftSection: <IconActivityHeartbeat size={18} />, onClick: () => quickAdd('vital') },
    ...groups.flatMap((group) =>
      group.items.map((item) => ({
        id: `nav-${item.to}`,
        label: item.label,
        description: group.label,
        leftSection: item.icon,
        onClick: () => go(item.to),
      })),
    ),
    {
      id: 'nav-usual-meals',
      label: t('usualMeals.title'),
      description: t('nav.data'),
      leftSection: <IconToolsKitchen2 size={18} />,
      onClick: () => void navigate({ to: '/foods', search: { tab: 'usual' } }),
    },
    {
      id: 'nav-challenges',
      label: t('trials.tabs.challenges'),
      description: t('nav.trials'),
      leftSection: <IconFlask2 size={18} />,
      onClick: () => go('/challenges'),
    },
    { id: 'nav-settings', label: t('nav.settings'), leftSection: <IconSettings size={18} />, onClick: () => go('/settings') },
  ];

  const logout = async () => {
    await api.post('/auth/logout');
    // Questions for the appointment are personal: they must not stay in the browser.
    clearJob();
    client.clear();
    void navigate({ to: '/login' });
  };

  const isActive = (to: string) => location.pathname === to || location.pathname.startsWith(`${to}/`);

  return (
    <AppShell
      header={{ height: 60 }}
      navbar={{ width: 252, breakpoint: 'sm', collapsed: { mobile: !opened } }}
      padding="lg"
    >
      <AppShell.Header>
        <Group h="100%" px="md" justify="space-between" wrap="nowrap">
          <Group gap="sm" wrap="nowrap">
            <Burger opened={opened} onClick={toggle} hiddenFrom="sm" size="sm" aria-label={t('nav.toggleNav')} />
            <UnstyledButton onClick={() => go('/journal')}>
              <Group gap={8} wrap="nowrap">
                <img src="/favicon.svg" width={28} height={28} alt="" />
                <Title order={4}>{t('app.name')}</Title>
              </Group>
            </UnstyledButton>
          </Group>
          <Group gap="xs" wrap="nowrap">
            <UnstyledButton onClick={() => spotlight.open()} visibleFrom="xs">
              <Group
                gap={8}
                px="sm"
                py={6}
                style={{ border: '1px solid var(--mcas-outline-variant)', borderRadius: 'var(--mantine-radius-xl)' }}
              >
                <IconSearch size={16} />
                <Text size="sm" c="dimmed">
                  {t('nav.search')}
                </Text>
                <Kbd size="xs">Ctrl K</Kbd>
              </Group>
            </UnstyledButton>
            <Tooltip label={scheme === 'dark' ? t('appearance.light') : t('appearance.dark')}>
              <ActionIcon
                variant="subtle"
                size="lg"
                aria-label={t('appearance.colorScheme')}
                onClick={() => setColorScheme(scheme === 'dark' ? 'light' : 'dark')}
              >
                {scheme === 'dark' ? <IconSun size={20} /> : <IconMoon size={20} />}
              </ActionIcon>
            </Tooltip>
            <Menu position="bottom-end" withinPortal>
              <Menu.Target>
                <ActionIcon variant="subtle" size="lg" aria-label={me.data.username}>
                  <IconUser size={20} />
                </ActionIcon>
              </Menu.Target>
              <Menu.Dropdown>
                <Menu.Label>{t('account.signedInAs', { name: me.data.username })}</Menu.Label>
                <Menu.Item leftSection={<IconSettings size={16} />} onClick={() => go('/settings')}>
                  {t('nav.settings')}
                </Menu.Item>
                <Menu.Item leftSection={<IconLogout size={16} />} onClick={logout}>
                  {t('nav.logout')}
                </Menu.Item>
              </Menu.Dropdown>
            </Menu>
          </Group>
        </Group>
      </AppShell.Header>

      <AppShell.Navbar p="sm">
        <AppShell.Section grow component={ScrollArea}>
          <Stack gap="md">
            {groups.map((group) => (
              <Stack key={group.label} gap={2}>
                <Text size="xs" fw={700} tt="uppercase" c="dimmed" px="sm" mb={4}>
                  {group.label}
                </Text>
                {group.items.map((item) => (
                  <NavLink
                    key={item.to}
                    href={item.to}
                    label={item.label}
                    leftSection={item.icon}
                    active={isActive(item.to) || (item.also !== undefined && isActive(item.also))}
                    style={{ borderRadius: 'var(--mantine-radius-md)' }}
                    onClick={(event) => {
                      event.preventDefault();
                      go(item.to);
                    }}
                  />
                ))}
              </Stack>
            ))}
          </Stack>
        </AppShell.Section>
        <AppShell.Section>
          <NavLink
            href="/settings"
            label={t('nav.settings')}
            leftSection={<IconSettings size={18} />}
            active={isActive('/settings')}
            style={{ borderRadius: 'var(--mantine-radius-md)' }}
            onClick={(event) => {
              event.preventDefault();
              go('/settings');
            }}
          />
        </AppShell.Section>
      </AppShell.Navbar>

      <AppShell.Main>
        <Outlet />
      </AppShell.Main>

      <Spotlight
        actions={actions}
        shortcut={['mod + K']}
        nothingFound="–"
        highlightQuery
        searchProps={{ leftSection: <IconSearch size={18} />, placeholder: t('nav.search') }}
      />
    </AppShell>
  );
}
