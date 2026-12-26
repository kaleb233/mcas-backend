import { ActionIcon, Badge, Button, Group, Menu, Modal, Paper, SegmentedControl, SimpleGrid, Stack, Switch, Text, Title } from '@mantine/core';
import { IconArrowRight, IconCalendarPause, IconDots, IconPencil, IconPlayerPlay, IconPlayerStop, IconRefresh } from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useResumeMedication, useStopMedication, useTrials } from '../../api/hooks';
import type { AdherenceDto, CatalogDto, ScheduleDto, TrialDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, shiftDate, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { latestResume, planText, samePlan, type RegularMedication } from '../../lib/standing';
import { triedMedications } from '../../lib/trials';
import { useModalItem } from '../../lib/useModalItem';
import { Unknown } from '../trials/parts';
import { DayInput, type PhaseTarget } from './PhaseForm';

/** What the person is about to do with a medication; what it means is said before they do it. [open]: until further notice. */
type Ask = { item: RegularMedication; what: 'pause' | 'end'; open?: boolean };

/** One card per medication that is taken, switched off, tried or about to start; what is over is in the table below. */
export function StandingCards({
  items,
  catalog,
  adherence,
  onOpen,
}: {
  items: RegularMedication[];
  catalog: CatalogDto;
  adherence: Map<string, AdherenceDto>;
  onOpen: (target: PhaseTarget) => void;
}) {
  const asking = useModalItem<Ask>();
  const { t } = useTranslation();
  const trials = useTrials();
  const tried = triedMedications(trials.data ?? [], items.filter((item) => item.state === 'RUNNING').map((item) => item.phase));
  if (items.length === 0 && tried.length === 0 && !trials.isError) return null;
  const known = new Set(items.map((item) => item.medicationId));
  return (
    <>
      {trials.isError && <Unknown>{t('trials.triedUnknown')}</Unknown>}
      <SimpleGrid cols={{ base: 1, md: 2 }} spacing="md">
        {items.map((item) => (
          <StandingCard
            key={item.medicationId}
            item={item}
            catalog={catalog}
            trial={tried.find((trial) => trial.medicationDefId === item.medicationId)}
            adherence={adherence.get(item.phase.id)}
            onOpen={onOpen}
            onAsk={asking.open}
          />
        ))}
        {/* Something new that is only tried has no plan of its own. */}
        {tried
          .filter((trial) => !known.has(trial.medicationDefId ?? ''))
          .map((trial) => (
            <Paper key={trial.id} className="mcas-card" p="md">
              <Stack gap={2} align="flex-start">
                <Group gap="xs">
                  <Title order={5}>{catalog.medications.find((med) => med.id === trial.medicationDefId)?.name ?? '?'}</Title>
                  <TrialBadge trial={trial} />
                </Group>
                <TrialLine trial={trial} catalog={catalog} />
              </Stack>
            </Paper>
          ))}
      </SimpleGrid>
      <Modal opened={asking.opened} onClose={asking.close} onExitTransitionEnd={asking.onExitTransitionEnd} title={asking.item && <AskTitle ask={asking.item} catalog={catalog} />}>
        {asking.item && <AskForm ask={asking.item} catalog={catalog} onClose={asking.close} />}
      </Modal>
    </>
  );
}

/** Leads to the trial that a medication is part of. */
function TrialBadge({ trial }: { trial: TrialDto }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  return (
    <Badge
      size="sm"
      variant="light"
      color="teal"
      tt="none"
      component="button"
      style={{ cursor: 'pointer' }}
      onClick={() => void navigate({ to: '/trials/$trialId', params: { trialId: trial.id } })}
    >
      {t('trials.badge')}
    </Badge>
  );
}

/** What is taken as long as the [trial] lasts, as far as it is different from the plan it stands beside. */
function TrialLine({ trial, catalog }: { trial: TrialDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const until = formatDateShort(trial.endDate, locale);
  const unit = catalog.medications.find((med) => med.id === trial.medicationDefId)?.unit ?? '';
  const plan = planText({ dose: trial.dose, timesPerDay: null, times: trial.times, everyDays: trial.everyDays }, unit, t, locale);
  return (
    <Text size="sm" fw={600} c="teal">
      {trial.kind === 'OMIT' ? t('trials.nowWithout', { until }) : t('trials.now', { until, plan })}
    </Text>
  );
}

function StandingCard({
  item,
  catalog,
  trial,
  adherence,
  onOpen,
  onAsk,
}: {
  item: RegularMedication;
  catalog: CatalogDto;
  trial: TrialDto | undefined;
  adherence: AdherenceDto | undefined;
  onOpen: (target: PhaseTarget) => void;
  onAsk: (ask: Ask) => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const stop = useStopMedication();
  const resume = useResumeMedication();
  const { phase, state, planned } = item;
  const med = catalog.medications.find((entry) => entry.id === item.medicationId);
  const name = med?.name ?? '?';
  const unit = med?.unit ?? '';
  const date = (value: string) => formatDateShort(value, locale);
  const running = state === 'RUNNING';
  const busy = stop.isPending || resume.isPending;
  // What comes back by itself the way it was is in the status line already.
  const next = planned.filter((later, index) => index > 0 || state === 'RUNNING' || (state === 'PAUSED' && !samePlan(later, phase)));

  const turnOn = () => resume.mutateAsync({ id: item.medicationId, input: { baseRev: item.rev } }).catch(notifyError);
  const turnOff = () => {
    // What was planned for later goes with it; the person has to know that before.
    if (planned.length > 0) return onAsk({ item, what: 'pause', open: true });
    void stop.mutateAsync({ id: item.medicationId, input: { baseRev: item.rev } }).catch(notifyError);
  };

  const status = {
    RUNNING: [t('therapy.since', { date: date(item.phase.startDate) }), phase.endDate && t('therapy.until', { date: date(phase.endDate) })].filter(Boolean).join(' · '),
    PAUSED: planned.length > 0 ? t('therapy.resumesOn', { date: date(planned[0].startDate) }) : t('therapy.offUntilFurther'),
    PLANNED: t('therapy.startsOn', { date: date(phase.startDate) }),
    ENDED: '',
  }[state];

  return (
    <Paper className="mcas-card" p="md" data-medication={name} style={{ opacity: state === 'PAUSED' ? 0.85 : 1 }}>
      <Group justify="space-between" wrap="nowrap" align="flex-start">
        <Stack gap={2} style={{ minWidth: 0 }}>
          <Group gap="xs">
            <Title order={5}>{name}</Title>
            {state === 'PAUSED' && (
              <Badge size="sm" variant="light" color="orange" tt="none">
                {t('therapy.paused')}
              </Badge>
            )}
            {state === 'PLANNED' && (
              <Badge size="sm" variant="light" color="gray" tt="none">
                {t('therapy.planned')}
              </Badge>
            )}
            {trial && <TrialBadge trial={trial} />}
          </Group>
          <Text size="sm">{planText(phase, unit, t, locale)}</Text>
          {trial && <TrialLine trial={trial} catalog={catalog} />}
          <Text size="xs" c="dimmed">
            {status}
          </Text>
        </Stack>
        <Group gap={6} wrap="nowrap">
          {state !== 'PLANNED' && (
            <Switch checked={running} disabled={busy} onChange={() => (running ? turnOff() : void turnOn())} aria-label={t('therapy.switch', { name })} />
          )}
          <Menu position="bottom-end" withinPortal>
            <Menu.Target>
              <ActionIcon variant="subtle" color="gray" aria-label={t('therapy.actions', { name })}>
                <IconDots size={18} />
              </ActionIcon>
            </Menu.Target>
            <Menu.Dropdown>
              {state === 'PLANNED' && (
                <Menu.Item leftSection={<IconPlayerPlay size={16} />} onClick={() => void turnOn()}>
                  {t('therapy.startNow')}
                </Menu.Item>
              )}
              {running && (
                <Menu.Item leftSection={<IconRefresh size={16} />} onClick={() => onOpen({ mode: 'change', phase })}>
                  {t('therapy.changeDose')}
                </Menu.Item>
              )}
              {state !== 'PLANNED' && (
                <>
                  <Menu.Item leftSection={<IconCalendarPause size={16} />} onClick={() => onAsk({ item, what: 'pause' })}>
                    {t(running ? 'therapy.pause' : 'therapy.changeResume')}
                  </Menu.Item>
                  <Menu.Item leftSection={<IconPlayerStop size={16} />} onClick={() => onAsk({ item, what: 'end' })}>
                    {t('therapy.stop')}
                  </Menu.Item>
                </>
              )}
              <Menu.Divider />
              <Menu.Item leftSection={<IconPencil size={16} />} onClick={() => onOpen({ mode: 'edit', phase })}>
                {t('therapy.edit')}
              </Menu.Item>
            </Menu.Dropdown>
          </Menu>
        </Group>
      </Group>
      <Stack gap={4} mt="sm">
        {next.map((later) => (
          <Group key={later.id} gap={6} wrap="nowrap">
            <IconArrowRight size={13} color="var(--mantine-color-dimmed)" style={{ flexShrink: 0 }} />
            <Text size="xs">
              {t(later.endDate ? 'therapy.nextUntil' : 'therapy.next', {
                date: date(later.startDate),
                end: later.endDate ? date(later.endDate) : '',
                plan: planText(later, unit, t, locale),
              })}
            </Text>
          </Group>
        ))}
        {state === 'PAUSED' ? null : phase.countsFrom ? (
          <Text size="xs" c="dimmed">
            {t('therapy.countsAsTaken')}
            {adherence?.skipped ? ` ${t('therapy.skippedSince', { count: adherence.skipped, date: date(countingSince(phase, adherence)) })}` : ''}
          </Text>
        ) : (
          <Group gap="xs">
            <Text size="xs" c="dimmed">
              {t('therapy.onlyEntries')}
            </Text>
            {running && (
              <Button size="compact-xs" variant="light" onClick={() => onOpen({ mode: 'edit', phase, count: true })}>
                {t('therapy.countNow')}
              </Button>
            )}
          </Group>
        )}
      </Stack>
    </Paper>
  );
}

/** The first day on which intakes of the phase counted without an entry. */
function countingSince(phase: ScheduleDto, adherence: AdherenceDto): string {
  return adherence.days.find((day) => day.logged)?.date ?? phase.startDate;
}

function AskTitle({ ask, catalog }: { ask: Ask; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const name = catalog.medications.find((med) => med.id === ask.item.medicationId)?.name ?? '?';
  return <Text fw={700}>{t(ask.what === 'end' ? 'therapy.stopTitle' : 'therapy.pauseTitle', { name })}</Text>;
}

function AskForm({ ask, catalog, onClose }: { ask: Ask; catalog: CatalogDto; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const stop = useStopMedication();
  const { item, what } = ask;
  const tomorrow = shiftDate(today(), 1);
  const running = item.state === 'RUNNING';
  const latest = latestResume(item);
  // On the last day of all there is no day left to come back on.
  const comesBack = latest === null || latest >= tomorrow;
  const back = !running && item.planned.length > 0 ? item.planned[0].startDate : null;
  const [open, setOpen] = useState(what === 'end' || !comesBack || (running ? ask.open === true : back === null));
  const inAWeek = shiftDate(today(), 7);
  const [day, setDay] = useState<string | null>(back ?? (latest !== null && latest < inAWeek ? latest : inAWeek));
  const unit = catalog.medications.find((med) => med.id === item.medicationId)?.unit ?? '';
  const dropped = open ? item.planned : [];
  const incomplete = !open && !day;

  const submit = async () => {
    try {
      await stop.mutateAsync({ id: item.medicationId, input: { baseRev: item.rev, ended: what === 'end', resumeOn: open ? null : day } });
      onClose();
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <Stack>
      {what === 'pause' && comesBack && (
        <>
          <SegmentedControl
            value={open ? 'open' : 'day'}
            onChange={(value) => setOpen(value === 'open')}
            data={[
              { value: 'day', label: t('therapy.pauseDay') },
              { value: 'open', label: t('therapy.pauseOpen') },
            ]}
          />
          {!open && (
            <DayInput label={t('therapy.resumeOn')} description={t('therapy.resumeOnHint')} value={day} onChange={setDay} min={tomorrow} max={latest ?? undefined} />
          )}
        </>
      )}
      <Text size="sm">
        {what === 'end' ? t('therapy.stopHint') : t(running ? 'therapy.pauseHint' : 'therapy.offHint')}
      </Text>
      {dropped.map((phase) => (
        <Text key={phase.id} size="sm" c="var(--mcas-notice)">
          {t('therapy.dropped', { date: formatDateShort(phase.startDate, locale), plan: planText(phase, unit, t, locale) })}
        </Text>
      ))}
      <Text size="xs" c="dimmed">
        {t('therapy.discuss')}
      </Text>
      <Group justify="flex-end">
        <Button variant="default" onClick={onClose}>
          {t('common.cancel')}
        </Button>
        <Button onClick={() => void submit()} loading={stop.isPending} disabled={incomplete}>
          {t(what === 'end' ? 'therapy.stopNow' : running ? 'therapy.pauseNow' : 'common.save')}
        </Button>
      </Group>
    </Stack>
  );
}
