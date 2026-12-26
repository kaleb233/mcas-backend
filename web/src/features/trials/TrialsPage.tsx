import { Alert, Button, Group, Paper, SegmentedControl, Stack, Text, UnstyledButton } from '@mantine/core';
import { IconInfoCircle, IconPlus } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useTrials } from '../../api/hooks';
import type { CatalogDto, TrialDto, TrialGroupDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatDateShort } from '../../lib/dates';
import { currentOf, isOpen, lengthOf, resultWords, trialName } from '../../lib/trials';
import type { TrialsSearch } from '../../router';
import { HeldBadge, KindIcon, StateBadge } from './parts';
import { TrialStart } from './TrialStart';

/** The two ways to try a food are one page for the person: for some days, or step by step (ADR 0012). */
export function TrialTabs({ value }: { value: 'trials' | 'challenges' }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  return (
    <SegmentedControl
      mb="lg"
      value={value}
      onChange={(next) => void navigate({ to: next === 'trials' ? '/trials' : '/challenges' })}
      data={[
        { value: 'trials', label: t('trials.tabs.trials') },
        { value: 'challenges', label: t('trials.tabs.challenges') },
      ]}
    />
  );
}

const SECTIONS = [
  { key: 'running', states: ['RUNNING'] },
  { key: 'planned', states: ['PLANNED', 'HELD'] },
  { key: 'waiting', states: ['WAITING'] },
  { key: 'over', states: ['OVER'] },
] as const;

export function TrialsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as TrialsSearch;
  const trials = useTrials();
  const catalog = useCatalog();
  const [starting, setStarting] = useState(false);
  const groups = trials.data ?? [];
  const close = () => {
    setStarting(false);
    if (search.food) void navigate({ to: '/trials', search: {} });
  };
  return (
    <>
      <PageHeader
        title={t('trials.title')}
        subtitle={t('trials.subtitle')}
        right={
          <Button leftSection={<IconPlus size={18} />} onClick={() => setStarting(true)}>
            {t('trials.start.title')}
          </Button>
        }
      />
      <TrialTabs value="trials" />
      {groups.length === 0 && !trials.isLoading && (
        <Alert color="teal" variant="light" icon={<IconInfoCircle size={18} />}>
          {t('trials.empty')}
        </Alert>
      )}
      <Stack gap="lg">
        {SECTIONS.map(({ key, states }) => {
          const items = groups.filter((group) => states.some((state) => state === group.state));
          // One that does not begin waits for the person, whatever else goes on with the same thing.
          const held = key === 'planned' ? groups.flatMap((group) => group.trials.filter((trial) => trial.held && trial.id !== group.trialId)) : [];
          if (items.length + held.length === 0) return null;
          return (
            <Paper key={key} className="mcas-card" p="lg" component="section" aria-label={t(`trials.sections.${key}`)}>
              <Text size="xs" fw={700} tt="uppercase" c="var(--mcas-on-surface-variant)" mb="xs">
                {t(`trials.sections.${key}`)}
              </Text>
              {items.map((group) => (
                <GroupRow key={group.trialId} group={group} catalog={catalog.data} onOpen={() => void navigate({ to: '/trials/$trialId', params: { trialId: group.trialId } })} />
              ))}
              {held.map((trial) => (
                <HeldRow key={trial.id} trial={trial} catalog={catalog.data} onOpen={() => void navigate({ to: '/trials/$trialId', params: { trialId: trial.id } })} />
              ))}
            </Paper>
          );
        })}
      </Stack>
      <TrialStart opened={starting || !!search.food} preset={search.food ? { kind: 'FOOD', foodItemId: search.food } : null} onClose={close} />
    </>
  );
}

function GroupRow({ group, catalog, onOpen }: { group: TrialGroupDto; catalog: CatalogDto | undefined; onOpen: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const trial = currentOf(group);
  const number = group.trials.length - group.trials.indexOf(trial);
  const count = t('trials.count', { count: group.trials.length });
  const days = lengthOf(trial.startDate, trial.endDate);
  const ahead = [t('trials.daysFrom', { count: days, date: formatDateShort(trial.startDate, locale) })];
  const words = {
    PLANNED: ahead,
    HELD: ahead,
    RUNNING: [t('trials.dayOf', { day: group.day, days: group.days }), t('trials.nth', { n: number })],
    WAITING: [t('trials.days', { count: days }), group.resultOn ? t('trials.resultOn', { date: formatDateShort(group.resultOn, locale) }) : t('trials.short.TOO_FEW_DAYS')],
    OVER: [count, isOpen(group) ? '' : resultWords(group, t), group.safety.confirmed ? t('trials.short.CONFIRMED') : ''],
  }[group.state] ?? [count];
  return <Row trial={trial} catalog={catalog} words={words.filter(Boolean).join(' · ')} critical={isOpen(group) || trial.held} badge={<StateBadge group={group} />} onOpen={onOpen} />;
}

function HeldRow({ trial, catalog, onOpen }: { trial: TrialDto; catalog: CatalogDto | undefined; onOpen: () => void }) {
  const { t } = useTranslation();
  const words = t('trials.daysFrom', { count: lengthOf(trial.startDate, trial.endDate), date: formatDateShort(trial.startDate, currentLocale()) });
  return <Row trial={trial} catalog={catalog} words={words} critical badge={<HeldBadge />} onOpen={onOpen} />;
}

function Row({ trial, catalog, words, critical, badge, onOpen }: { trial: TrialDto; catalog: CatalogDto | undefined; words: string; critical: boolean; badge: ReactNode; onOpen: () => void }) {
  const { t } = useTranslation();
  return (
    <UnstyledButton onClick={onOpen} w="100%" py="sm" className="mcas-row" data-testid="trial-row">
      <Group wrap="nowrap" gap="md">
        <KindIcon kind={trial.kind} />
        <Group gap="xs" justify="space-between" style={{ flex: 1, minWidth: 0 }}>
          <Stack gap={0} style={{ flex: '1 1 220px', minWidth: 0 }}>
            <Text fw={600}>{trialName(trial, catalog, t, currentLocale())}</Text>
            <Text size="sm" c="var(--mcas-on-surface-variant)">
              {words}
              {critical && (
                <Text span c="red" fw={600}>
                  {' · '}
                  {t('trials.short.CRITICAL')}
                </Text>
              )}
            </Text>
          </Stack>
          {badge}
        </Group>
      </Group>
    </UnstyledButton>
  );
}
