import { Anchor, Button, Group, Paper, Popover, Stack, Text } from '@mantine/core';
import { useNavigate } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useDeleteTrial, useEndTrial, useSetTrialDay, useTrials } from '../../api/hooks';
import type { CatalogDto, TrialDayDto, TrialDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, shiftDate, timeOf, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { isOpen, isOver, overOf, portionOf, trialName } from '../../lib/trials';
import { DoneMark, KindIcon, safetyStage, TrialSafety, Unknown } from './parts';

/** What is tried on a day of the journal: it counts by itself, only a day without it has to be said. */
export function TrialDay({ item, catalog }: { item: TrialDayDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const { trial } = item;
  const trials = useTrials();
  const group = trials.data?.find((entry) => entry.trials.some((other) => other.id === trial.id));
  const stage = group && safetyStage(group, trial);
  const ended = trial.endsAt !== null && item.date === trial.endDate;
  const words = item.done
    ? t(item.byHand ? 'trials.day.onlyEntries' : `trials.day.done.${trial.kind}`)
    : t(`trials.day.${trial.skippedDates.includes(item.date) || !trial.medicationDefId ? 'not' : 'notYet'}.${trial.kind}`);
  return (
    <Paper className="mcas-card" p="lg" style={trial.held ? undefined : { borderColor: 'var(--mantine-primary-color-filled)' }} data-testid="trial-day">
      <Stack gap="md">
        <Group justify="space-between" gap="md">
          <Group gap="md" wrap="nowrap" style={{ flex: '1 1 280px', minWidth: 0 }}>
            <KindIcon kind={trial.kind} size={44} />
            <Stack gap={0} align="flex-start">
              <Text size="xs" fw={700} tt="uppercase" c={trial.held ? 'red' : 'var(--mantine-primary-color-filled)'}>
                {trial.held ? t('trials.day.held') : ended ? t('trials.day.ended', { time: timeOf(trial.endsAt) }) : t('trials.day.title', { day: item.day, days: item.days })}
              </Text>
              <Anchor component="button" ta="left" fw={600} size="lg" c="var(--mantine-color-text)" onClick={() => void navigate({ to: '/trials/$trialId', params: { trialId: trial.id } })}>
                {trialName(trial, catalog, t, locale)}
              </Anchor>
              {!trial.held && (
                <DoneMark done={item.done}>{[item.done ? portionOf(trial, t) : '', words].filter(Boolean).join(' · ')}</DoneMark>
              )}
            </Stack>
          </Group>
          <TrialDayActions trial={trial} date={trial.held || ended ? null : item.date} done={item.done} />
        </Group>
        {stage && <TrialSafety safety={group.safety} catalog={catalog} stage={stage} />}
        {/* What was known before may be out of date. */}
        {trials.isError && !trial.held && !(group && isOpen(group)) && <Unknown>{t('trials.safety.unknown')}</Unknown>}
      </Stack>
    </Paper>
  );
}

/** Today: a trial can be compared, and the person has not said yet what they make of it. */
export function TrialResults({ catalog }: { catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const recent = shiftDate(today(), -RECENT_DAYS);
  const ready = (useTrials().data ?? []).flatMap((group) => {
    // Nothing of it goes on or waits; another one may be planned already.
    if (group.state === 'RUNNING' || group.state === 'WAITING') return [];
    const latest = overOf(group, today())[0];
    return latest && latest.verdict === null && latest.endDate >= recent ? [{ latest, result: group.result }] : [];
  });
  return ready.map(({ latest, result }) => (
    <Paper key={latest.id} className="mcas-card" p="md">
      <Group justify="space-between">
        <Group gap="md">
          <KindIcon kind={latest.kind} size={34} />
          <Text fw={600}>{t((result.trials ?? 0) > 0 ? 'trials.ready' : 'trials.done', { name: trialName(latest, catalog, t, locale) })}</Text>
        </Group>
        <Button variant="light" size="sm" onClick={() => void navigate({ to: '/trials/$trialId', params: { trialId: latest.id } })}>
          {t('trials.look')}
        </Button>
      </Group>
    </Paper>
  ));
}

/** So long the journal reminds of a result: two weeks to compare with, and two more to look at it. */
const RECENT_DAYS = 30;

/** "Not today" for [date], and the end of the trial while it is not over; null as a date: it has not begun, or does not. */
export function TrialDayActions({ trial, date, done }: { trial: TrialDto; date: string | null; done?: boolean }) {
  const { t } = useTranslation();
  const set = useSetTrialDay();
  const without = date !== null && trial.skippedDates.includes(date);
  // A day that does not count for another reason is put right where that was entered.
  const settable = date !== null && (without || done !== false);
  const toggle = () => date !== null && set.mutate({ id: trial.id, date, input: { done: without, baseRev: trial.rev } }, { onError: notifyError });
  return (
    <Group gap="sm">
      {settable && (
        <Button variant="default" loading={set.isPending} onClick={toggle}>
          {t(`trials.day.${without ? 'afterAll' : date === today() ? 'notToday' : 'notThatDay'}.${trial.kind}`)}
        </Button>
      )}
      {trial.held || trial.startDate > today() ? <DropTrial trial={trial} /> : !isOver(trial, today()) && <EndTrial trial={trial} />}
    </Group>
  );
}

/** Before it began it can only be called off. [stay]: the trial of the same thing whose page this is; the button is part of a card then. */
export function DropTrial({ trial, stay }: { trial: TrialDto; stay?: string }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const remove = useDeleteTrial();
  const [asking, setAsking] = useState(false);
  return (
    <Button
      size={stay ? 'compact-sm' : undefined}
      variant={asking ? 'filled' : 'default'}
      color={asking ? 'red' : undefined}
      loading={remove.isPending}
      onClick={() => {
        if (!asking) return setAsking(true);
        remove.mutate({ id: trial.id, rev: trial.rev }, { onSuccess: () => void (stay ? navigate({ to: '/trials/$trialId', params: { trialId: stay }, replace: true }) : navigate({ to: '/trials' })), onError: notifyError });
      }}
    >
      {t(asking ? 'trials.day.reallyDrop' : 'trials.day.drop')}
    </Button>
  );
}

function EndTrial({ trial }: { trial: TrialDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const end = useEndTrial();
  const [opened, setOpened] = useState(false);
  const now = today();
  const yesterday = shiftDate(now, -1);
  const options = [{ words: `trials.day.endNow.${trial.kind}`, last: now }, ...(trial.startDate <= yesterday ? [{ words: 'trials.day.endYesterday', last: yesterday }] : [])];
  const finish = (last: string) => end.mutate({ id: trial.id, input: { lastDate: last, baseRev: trial.rev } }, { onSuccess: () => setOpened(false), onError: notifyError });
  return (
    <Popover opened={opened} onChange={setOpened} position="bottom-end" withArrow shadow="md" trapFocus>
      <Popover.Target>
        <Button variant="default" onClick={() => setOpened(!opened)}>
          {t('trials.day.end')}
        </Button>
      </Popover.Target>
      <Popover.Dropdown maw={320}>
        <Stack gap="xs">
          {options.map((option) => (
            <Button key={option.last} variant="light" h="auto" mih={36} py={6} loading={end.isPending && end.variables?.input.lastDate === option.last} onClick={() => finish(option.last)}>
              <Stack gap={0}>
                <span>{t(option.words)}</span>
                <Text span size="xs" fw={400}>
                  {formatDateShort(option.last, locale)}
                </Text>
              </Stack>
            </Button>
          ))}
          <Text size="xs" c="var(--mcas-on-surface-variant)">
            {t(trial.kind === 'MEDICATION' ? 'trials.day.endHintNew' : trial.medicationDefId ? 'trials.day.endHintPlan' : 'trials.day.endHint')}
          </Text>
        </Stack>
      </Popover.Dropdown>
    </Popover>
  );
}
