import { Badge, Button, Group, NumberInput, Popover, SegmentedControl, Stack, Text, UnstyledButton } from '@mantine/core';
import { IconArrowsExchange, IconCalendarPause, IconCheck, IconClock, IconPill, IconX } from '@tabler/icons-react';
import { useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useResumeMedication, useSaveIntakeException, useSchedules } from '../../api/hooks';
import type { CatalogDto, DayDetailDto, MedicationDefDto, StandingIntakeDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { byTime, isDifferent, regularMedications, withoutEntry, type RegularMedication } from '../../lib/standing';
import { useModalItem } from '../../lib/useModalItem';
import { useNow } from '../../lib/useNow';
import { AskModal, type Ask } from '../catalog/AskModal';
import { PhaseModal, type PhaseTarget } from '../catalog/PhaseForm';

/** One time of the day at which regular medication is due: a row of the timeline. */
export interface StandingRow {
  key: string;
  time: number;
  icon: ReactNode;
  color: string;
  title: ReactNode;
  details: string;
  /** Still to come: shown in grey. */
  later: boolean;
}

/**
 * The regular medication in the timeline of a day (ADR 0023). It counts by itself, so every time at which something is due has a row
 * that says so, in grey as long as it is still to come. A click on a medication says what was different, or pauses it. Above them, [notes]
 * tell what the rows cannot: what was paused today, and what is taken but counts with entries only.
 */
export function useStandingDay(day: DayDetailDto, catalog: CatalogDto): { rows: StandingRow[]; notes: ReactNode; dialogs: ReactNode } {
  const { t } = useTranslation();
  const locale = currentLocale();
  const schedules = useSchedules();
  // A page left open: what was still to come counts as soon as its time is there.
  const time = useNow();
  const asking = useModalItem<Ask>();
  const editing = useModalItem<PhaseTarget>();
  const intakes = day.standing ?? [];
  const meds = new Map(catalog.medications.map((med) => [med.id, med]));
  const named = (medicationId: string) => meds.get(medicationId)?.name ?? '?';
  // What is taken from now on can only be changed today.
  const isToday = day.date === today();
  const items = isToday ? regularMedications(schedules.data ?? [], day.date, named) : [];
  const state = new Map(items.map((item) => [item.medicationId, item]));
  const known = new Set([...intakes, ...day.medications].map((item) => item.medicationDefId));
  const paused = items.filter((item) => item.state === 'PAUSED' && intakes.some((intake) => intake.medicationDefId === item.medicationId));
  const silent = withoutEntry(items, day.date, known);
  return {
    rows: byTime(intakes).map(({ time: clock, timestamp, intakes: due }) => {
      const later = timestamp > time;
      return {
        key: `s-${clock}`,
        time: timestamp,
        icon: later ? <IconClock size={18} /> : <IconPill size={18} />,
        color: later ? 'gray' : 'grape',
        title: (
          <Group gap={6} my={2}>
            {[...due].sort((a, b) => named(a.medicationDefId).localeCompare(named(b.medicationDefId))).map((intake) => {
              const item = state.get(intake.medicationDefId);
              return (
                <IntakeButton
                  key={intake.medicationDefId}
                  intake={intake}
                  med={meds.get(intake.medicationDefId)}
                  later={later}
                  hint={t(isToday ? 'standing.hintToday' : 'standing.hint')}
                  onPause={item?.state === 'RUNNING' && !intake.trialId ? () => asking.open({ item, what: 'pause' }) : undefined}
                />
              );
            })}
          </Group>
        ),
        // Where something was left out, its button says so.
        details: !due.every((intake) => intake.taken) ? t('standing.title') : later ? t('standing.rowLater', { time: clock }) : t('standing.row'),
        later,
      };
    }),
    notes: (paused.length > 0 || silent.length > 0) && (
      <Stack gap={6} data-testid="standing-notes">
        {paused.map((item) => (
          <Group key={item.medicationId} gap={6}>
            <IconPill size={16} color="var(--mantine-color-grape-6)" />
            <Text size="sm">{named(item.medicationId)}</Text>
            <Off item={item} />
          </Group>
        ))}
        {silent.map((item) => (
          <Group key={item.medicationId} gap={6}>
            <IconPill size={16} color="var(--mantine-color-grape-6)" />
            <Text size="sm">{[named(item.medicationId), item.phase.dose === null ? '' : `${item.phase.dose.toLocaleString(locale)} ${meds.get(item.medicationId)?.unit ?? ''}`.trim()].filter(Boolean).join(' ')}</Text>
            <Text size="xs" c="dimmed">
              {t('therapy.onlyEntries')}
            </Text>
            <Button size="compact-xs" variant="light" onClick={() => editing.open({ mode: 'edit', phase: item.phase, count: true })}>
              {t('therapy.countNow')}
            </Button>
          </Group>
        ))}
      </Stack>
    ),
    dialogs: (
      <>
        <AskModal asking={asking} catalog={catalog} />
        <PhaseModal editing={editing} catalog={catalog} />
      </>
    ),
  };
}

/** Switched off today: what was due before that still counts, so the line alone would not tell. */
function Off({ item }: { item: RegularMedication }) {
  const { t } = useTranslation();
  const resume = useResumeMedication();
  const back = item.planned[0]?.startDate;
  return (
    <>
      <Text size="xs" c="dimmed">
        {t('therapy.paused')}, {back ? t('therapy.resumesOn', { date: formatDateShort(back, currentLocale()) }) : t('therapy.offUntilFurther')}
      </Text>
      <Button
        size="compact-xs"
        variant="light"
        loading={resume.isPending}
        onClick={() => void resume.mutateAsync({ id: item.medicationId, input: { baseRev: item.rev } }).catch(notifyError)}
      >
        {t('therapy.takeAgain')}
      </Button>
    </>
  );
}

function IntakeButton({ intake, med, later, hint, onPause }: { intake: StandingIntakeDto; med: MedicationDefDto | undefined; later: boolean; hint: string; onPause?: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const [opened, setOpened] = useState(false);
  const other = intake.taken && isDifferent(intake);
  const state = !intake.taken ? 'skipped' : other ? 'other' : later ? 'later' : 'taken';
  const look = {
    taken: { color: 'grape', variant: 'light', icon: <IconCheck size={12} />, text: undefined },
    // Fainter than what counts already, and still readable (4.5 : 1 on both backgrounds).
    later: { color: 'gray', variant: 'outline', icon: <IconClock size={12} />, text: 'light-dark(#6b7472, #9aa3a1)' },
    // Black on orange, in the dark too: it has to stand out and stay readable.
    skipped: { color: '#ff922b', variant: 'filled', icon: <IconX size={12} />, text: '#1b1b1b' },
    other: { color: 'orange', variant: 'light', icon: <IconArrowsExchange size={12} />, text: undefined },
  }[state];
  const dose = (value: number | null) => (value === null ? '' : `${value.toLocaleString(locale)} ${med?.unit ?? ''}`.trim());
  const amount = state === 'other' && intake.plannedDose !== null ? t('standing.instead', { dose: dose(intake.dose), planned: dose(intake.plannedDose) }) : dose(intake.taken ? intake.dose : intake.plannedDose);
  const label = [[med?.name ?? '?', amount].filter(Boolean).join(' '), state === 'skipped' ? t('standing.skipped') : ''].filter(Boolean).join(' · ');
  return (
    <Popover opened={opened} onChange={setOpened} position="bottom-start" withArrow shadow="md" trapFocus>
      <Popover.Target>
        <UnstyledButton title={opened ? undefined : hint} onClick={() => setOpened(!opened)} aria-label={t('standing.change', { name: med?.name ?? '?', time: intake.time, state: t(`standing.states.${state}`) })}>
          <Badge color={look.color} variant={look.variant} c={look.text} leftSection={look.icon} tt="none" style={{ cursor: 'pointer', borderColor: state === 'later' ? 'var(--mcas-outline-variant)' : undefined }}>
            {label}
          </Badge>
        </UnstyledButton>
      </Popover.Target>
      <Popover.Dropdown>{opened && <IntakeForm intake={intake} unit={med?.unit ?? ''} onPause={onPause} onDone={() => setOpened(false)} />}</Popover.Dropdown>
    </Popover>
  );
}

type Choice = 'planned' | 'skipped' | 'other';

function IntakeForm({ intake, unit, onPause, onDone }: { intake: StandingIntakeDto; unit: string; onPause?: () => void; onDone: () => void }) {
  const { t } = useTranslation();
  const save = useSaveIntakeException();
  const [choice, setChoice] = useState<Choice>(!intake.taken ? 'skipped' : isDifferent(intake) ? 'other' : 'planned');
  const [dose, setDose] = useState<number | string>(intake.dose ?? intake.plannedDose ?? '');
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        save
          .mutateAsync({
            medicationDefId: intake.medicationDefId,
            date: intake.date,
            time: intake.notedTime,
            taken: choice !== 'skipped',
            dose: choice === 'other' && dose !== '' ? Number(dose) : null,
            baseRev: intake.rev,
          })
          .then(onDone, notifyError);
      }}
    >
      <Stack gap="sm">
        <SegmentedControl
          size="xs"
          value={choice}
          onChange={(value) => setChoice(value as Choice)}
          data={(['planned', 'skipped', 'other'] as const).map((value) => ({ value, label: t(`standing.choices.${value}`) }))}
        />
        {choice === 'other' && (
          <NumberInput label={t('entry.dose')} value={dose} onChange={setDose} min={0} decimalScale={3} rightSection={<Text size="xs">{unit}</Text>} rightSectionWidth={48} required />
        )}
        <Group justify={onPause ? 'space-between' : 'flex-end'}>
          {onPause && (
            <Button
              size="xs"
              variant="subtle"
              leftSection={<IconCalendarPause size={14} />}
              onClick={() => {
                onDone();
                onPause();
              }}
            >
              {t('therapy.pause')}
            </Button>
          )}
          <Button size="xs" type="submit" loading={save.isPending}>
            {t('common.save')}
          </Button>
        </Group>
      </Stack>
    </form>
  );
}
