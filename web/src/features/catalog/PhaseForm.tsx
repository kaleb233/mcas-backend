import { ActionIcon, Alert, Box, Button, Group, Modal, NumberInput, Select, SimpleGrid, Stack, Switch, Text, Textarea, Tooltip } from '@mantine/core';
import { DatePickerInput, TimeInput } from '@mantine/dates';
import { IconAlertTriangle, IconCalendar, IconPlus, IconX } from '@tabler/icons-react';
import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useChangeSchedule, useDeleteSchedule, useReadDay, useSaveSchedule } from '../../api/hooks';
import type { AdherenceDto, CatalogDto, ScheduleDto, ScheduleSuggestionDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { currentLocale } from '../../i18n';
import { formatPercent } from '../../lib/analysis';
import { defaultRampUp } from '../../lib/challenges';
import { formatDateShort, ISO, shiftDate, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { broughtAlong, canCount, cleanTimes, countsSince, nextTime } from '../../lib/standing';
import type { useModalItem } from '../../lib/useModalItem';

/**
 * What the form is about: a new medication, a correction of a phase (from its first day on), or a change from a day on,
 * for good or up to another day.
 */
export type PhaseTarget =
  | { mode: 'new'; suggestion?: ScheduleSuggestionDto }
  | { mode: 'edit'; phase: ScheduleDto; count?: boolean }
  | { mode: 'change'; phase: ScheduleDto };

const FORM_TITLES = { new: 'therapy.newPhase', edit: 'therapy.editPhase', change: 'therapy.changeTitle' };

/** The form of a phase in its dialog, from the medication's page or from the day. */
export function PhaseModal({
  editing,
  catalog,
  adherence,
}: {
  editing: ReturnType<typeof useModalItem<PhaseTarget>>;
  catalog: CatalogDto;
  adherence?: Map<string, AdherenceDto>;
}) {
  const { t } = useTranslation();
  return (
    <Modal
      opened={editing.opened}
      onClose={editing.close}
      onExitTransitionEnd={editing.onExitTransitionEnd}
      title={<Text fw={700}>{t(editing.item ? FORM_TITLES[editing.item.mode] : 'therapy.tabs.phases')}</Text>}
      size="lg"
    >
      {editing.item !== null && (
        <PhaseForm
          target={editing.item}
          catalog={catalog}
          adherence={editing.item.mode === 'edit' ? adherence?.get(editing.item.phase.id) : undefined}
          onClose={editing.close}
        />
      )}
    </Modal>
  );
}

const numberOrNull = (value: number | string) => (value === '' ? null : Number(value));

function PhaseForm({
  target,
  catalog,
  adherence,
  onClose,
}: {
  target: PhaseTarget;
  catalog: CatalogDto;
  adherence: AdherenceDto | undefined;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const save = useSaveSchedule();
  const change = useChangeSchedule();
  const remove = useDeleteSchedule();
  const readDay = useReadDay();
  const phase = target.mode === 'new' ? undefined : target.phase;
  const suggestion = target.mode === 'new' ? target.suggestion : undefined;
  const from = phase ?? suggestion;
  const changing = target.mode === 'change';
  const medications = catalog.medications.filter((med) => med.isActive || med.id === phase?.medicationDefId);
  const medication = (id: string | null) => catalog.medications.find((med) => med.id === id);
  const [medicationId, setMedicationId] = useState<string | null>(from?.medicationDefId ?? null);
  const [start, setStart] = useState<string>(changing ? firstChangeDay(target.phase) : (from?.startDate ?? today()));
  const [end, setEnd] = useState<string | null>(changing ? null : (from?.endDate ?? null));
  const [dose, setDose] = useState<number | string>(from?.dose ?? '');
  const [times, setTimes] = useState<string[]>(from?.times ?? []);
  const [timesPerDay, setTimesPerDay] = useState<number | string>(from?.timesPerDay ?? '');
  const [everyDays, setEveryDays] = useState<number | string>(phase?.everyDays ?? 1);
  const [counts, setCounts] = useState(phase ? Boolean(phase.countsFrom) || (target.mode === 'edit' && Boolean(target.count)) : true);
  const [rampUp, setRampUp] = useState<number | string>(changing ? 0 : (phase?.rampUpDays ?? defaultRampUp(medication(medicationId)?.kind)));
  const [comment, setComment] = useState(changing ? '' : (phase?.comment ?? ''));
  const [confirming, setConfirming] = useState(false);
  const [attempted, setAttempted] = useState(false);
  const clean = cleanTimes(times);
  const over = !changing && !canCount(phase, end, today());
  const standing = changing ? Boolean(target.phase.countsFrom) : counts && !over;
  const timesMissing = standing && clean.length === 0;
  const unit = medication(medicationId)?.unit ?? '';

  const submit = async () => {
    setAttempted(true);
    if (!medicationId || timesMissing) return;
    const plan = {
      dose: numberOrNull(dose),
      timesPerDay: clean.length > 0 ? clean.length : numberOrNull(timesPerDay),
      rampUpDays: numberOrNull(rampUp),
      comment: comment.trim() || null,
      times: clean,
      everyDays: Number(everyDays) || 1,
    };
    try {
      if (target.mode === 'change') {
        await change.mutateAsync({ id: target.phase.id, input: { ...plan, date: start, until: end, baseRev: target.phase.rev } });
      } else {
        // Another last day replaces the moment at which it was switched off.
        const reopened = phase !== undefined && end !== phase.endDate;
        const since = async () => {
          const entered = (await readDay(today())).medications.filter((entry) => entry.medicationDefId === medicationId);
          return countsSince(entered.map((entry) => entry.timestamp), Date.now());
        };
        await save.mutateAsync({
          id: phase?.id,
          input: {
            ...plan,
            medicationDefId: medicationId,
            startDate: start,
            endDate: end,
            countsFrom: standing ? phase?.countsFrom || (await since()) : 0,
            countsUntil: reopened ? 0 : (phase?.countsUntil ?? 0),
            paused: reopened ? false : (phase?.paused ?? false),
            baseRev: phase?.rev ?? null,
          },
        });
      }
      onClose();
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <Stack>
        {target.mode === 'edit' && (
          <Text size="sm" c="dimmed">
            {t('therapy.editHint')}
          </Text>
        )}
        {changing && (
          <Text size="sm" c="dimmed">
            {t('therapy.changeHint')} {t('therapy.discuss')}
          </Text>
        )}
        <Select
          label={t('therapy.medication')}
          data={medications.map((med) => ({ value: med.id, label: med.name }))}
          value={medicationId}
          onChange={(value) => {
            setMedicationId(value);
            if (phase) return;
            const before = medication(medicationId);
            const picked = medication(value);
            setRampUp(broughtAlong(rampUp, defaultRampUp(before?.kind), defaultRampUp(picked?.kind)));
            setDose(broughtAlong(dose, before?.defaultDose ?? null, picked?.defaultDose ?? null));
          }}
          disabled={target.mode !== 'new'}
          searchable
          required
        />
        <SimpleGrid cols={{ base: 1, sm: 2 }}>
          <DayInput
            label={changing ? t('therapy.changeDate') : t('therapy.start')}
            description={target.mode === 'new' ? t('therapy.startHint') : undefined}
            value={start}
            onChange={(value) => value && setStart(value)}
            min={changing ? shiftDate(target.phase.startDate, 1) : undefined}
            max={changing ? (target.phase.endDate ?? undefined) : undefined}
          />
          <DayInput
            label={changing ? t('therapy.changeUntil') : t('therapy.end')}
            description={changing ? t('therapy.changeUntilHint') : target.mode === 'new' ? t('therapy.endHint') : undefined}
            placeholder={changing ? t('therapy.forGood') : t('therapy.openEnd')}
            value={end}
            onChange={setEnd}
            min={start}
            clearable
          />
        </SimpleGrid>
        <SimpleGrid cols={{ base: 1, sm: 2 }}>
          <NumberInput
            label={t('therapy.dose')}
            value={dose}
            onChange={setDose}
            min={0}
            decimalScale={3}
            rightSection={<Text size="xs">{unit}</Text>}
            rightSectionWidth={48}
          />
          <NumberInput label={t('therapy.rhythm')} value={everyDays} onChange={setEveryDays} min={1} max={365} allowDecimal={false} />
        </SimpleGrid>
        <TimesInput value={times} onChange={setTimes} missing={timesMissing} attempted={attempted} />
        {!changing && !over && (
          <Switch
            label={t('therapy.counts')}
            description={t(phase?.countsFrom ? 'therapy.countsWhole' : 'therapy.countsHint')}
            checked={counts}
            onChange={(event) => setCounts(event.currentTarget.checked)}
          />
        )}
        {/* Editing is about the whole phase: without the switch, nothing it has counted so far is left. */}
        {!changing && !counts && Boolean(phase?.countsFrom) && (
          <Alert color="yellow" icon={<IconAlertTriangle size={18} />} title={t('therapy.uncount')}>
            {t('therapy.uncountText')}
          </Alert>
        )}
        {!standing && clean.length === 0 && (
          <NumberInput label={t('therapy.timesPerDay')} value={timesPerDay} onChange={setTimesPerDay} min={1} max={24} allowDecimal={false} />
        )}
        <NumberInput label={t('therapy.rampUp')} description={t('therapy.rampUpHint')} value={rampUp} onChange={setRampUp} min={0} max={180} allowDecimal={false} />
        <Textarea label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={1} />
        {adherence && <AdherenceDetail adherence={adherence} />}
        <Group justify="space-between" mt="md">
          {target.mode === 'edit' ? (
            <Tooltip label={t('therapy.deleteHint')} withArrow multiline w={280}>
              <Button
                variant={confirming ? 'filled' : 'subtle'}
                color="red"
                loading={remove.isPending}
                onClick={async () => {
                  if (!confirming) return setConfirming(true);
                  try {
                    await remove.mutateAsync({ id: target.phase.id, rev: target.phase.rev });
                    onClose();
                  } catch (error) {
                    notifyError(error);
                    setConfirming(false);
                  }
                }}
              >
                {confirming ? t('common.reallyDelete') : t('therapy.deletePhase')}
              </Button>
            </Tooltip>
          ) : (
            <span />
          )}
          <Group gap="sm">
            <Button variant="default" onClick={onClose}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" loading={save.isPending || change.isPending} disabled={!medicationId}>
              {t('common.save')}
            </Button>
          </Group>
        </Group>
      </Stack>
    </form>
  );
}

/** A change begins today at the earliest that makes sense: after the first day of the phase, and before it ends. */
function firstChangeDay(phase: ScheduleDto): string {
  const second = shiftDate(phase.startDate, 1);
  const day = today() > second ? today() : second;
  return phase.endDate !== null && day > phase.endDate ? phase.endDate : day;
}

export function DayInput({
  label,
  description,
  placeholder,
  value,
  onChange,
  min,
  max,
  clearable = false,
}: {
  label: string;
  description?: string;
  placeholder?: string;
  value: string | null;
  onChange: (value: string | null) => void;
  min?: string;
  max?: string;
  clearable?: boolean;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <DatePickerInput
      label={label}
      description={description}
      inputWrapperOrder={['label', 'input', 'description', 'error']}
      value={value}
      onChange={(next) => onChange(next ? dayjs(next).format(ISO) : null)}
      valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
      leftSection={<IconCalendar size={16} />}
      clearable={clearable}
      clearButtonProps={{ 'aria-label': t('therapy.clearDate') }}
      placeholder={placeholder}
      minDate={min}
      maxDate={max}
    />
  );
}

/** Clock times; where one is [missing] it says so, in red only after the person has [attempted] to save. */
export function TimesInput({
  value,
  onChange,
  missing,
  attempted,
  label,
}: {
  value: string[];
  onChange: (value: string[]) => void;
  missing: boolean;
  attempted: boolean;
  label?: string;
}) {
  const { t } = useTranslation();
  return (
    <Stack gap={4}>
      <Text size="sm" fw={500}>
        {label ?? t('therapy.times')}
      </Text>
      <Group gap="xs">
        {value.map((time, index) => (
          <TimeInput
            // The position is the identity: a time may be changed to one that is there already.
            key={index}
            aria-label={t('therapy.timeN', { n: index + 1 })}
            value={time}
            onChange={(event) => onChange(value.map((old, at) => (at === index ? event.currentTarget.value : old)))}
            rightSection={
              <ActionIcon variant="subtle" color="gray" size="sm" aria-label={t('therapy.removeTime', { time })} onClick={() => onChange(value.filter((_, at) => at !== index))}>
                <IconX size={14} />
              </ActionIcon>
            }
          />
        ))}
        {value.length < 24 && (
          <Button variant="light" size="sm" leftSection={<IconPlus size={14} />} onClick={() => onChange([...value, nextTime(value)])}>
            {t('therapy.addTime')}
          </Button>
        )}
      </Group>
      {missing && (
        <Text size="xs" c={attempted ? 'red' : 'dimmed'}>
          {t('therapy.timesMissing')}
        </Text>
      )}
    </Stack>
  );
}

/** Weekly adherence as bars and the last 12 weeks as a day grid. */
function AdherenceDetail({ adherence }: { adherence: AdherenceDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const recent = useMemo(() => adherence.days.slice(-84), [adherence.days]);
  // Weeks of which nothing is known before the first one that counts would only squeeze the rest.
  const weeks = adherence.weeks.slice(Math.max(0, adherence.weeks.findIndex((week) => week.ratio !== null)));
  const option: ChartOption = {
    grid: { left: 36, right: 8, top: 10, bottom: 22 },
    tooltip: { trigger: 'axis', valueFormatter: (value: number) => formatPercent(value, locale) },
    xAxis: { type: 'category', data: weeks.map((week) => formatDateShort(week.weekStart, locale)), axisLabel: { fontSize: 9 } },
    yAxis: { type: 'value', min: 0, max: 1, axisLabel: { fontSize: 9, formatter: (value: number) => formatPercent(value, locale) } },
    series: [{ name: t('therapy.adherence'), type: 'bar', barMaxWidth: 12, data: weeks.map((week) => week.ratio), itemStyle: { color: '#006b5e' } }],
  };
  return (
    <Stack gap={6}>
      <Text size="sm" fw={500}>
        {t('therapy.adherence')}
      </Text>
      <Text size="xs" c="dimmed">
        {adherenceText(adherence, t)}
      </Text>
      {adherence.weeks.some((week) => week.ratio !== null) && <EChart option={option} height={110} />}
      <Group gap={2}>
        {recent.map((day) => {
          const ratio = day.planned > 0 ? Math.min(1, day.taken / day.planned) : null;
          const background = !day.logged
            ? 'var(--mcas-surface-container-high)'
            : ratio === null
              ? 'var(--mcas-outline-variant)'
              : ratio >= 1
                ? 'var(--mantine-color-teal-6)'
                : ratio > 0
                  ? 'var(--mantine-color-yellow-5)'
                  : 'var(--mantine-color-red-6)';
          return (
            <Tooltip key={day.date} label={`${formatDateShort(day.date, locale)}: ${day.logged ? `${day.taken}/${day.planned}` : '–'}`} withArrow>
              <Box w={10} h={10} style={{ borderRadius: 2, background }} />
            </Tooltip>
          );
        })}
      </Group>
    </Stack>
  );
}

/** What the adherence rests on: where intakes count without an entry, only what was left out was entered. */
export function adherenceText(adherence: AdherenceDto, t: TFunction): string {
  const values = { taken: adherence.taken, planned: adherence.planned, logged: adherence.loggedDays, unlogged: adherence.unloggedDays, skipped: adherence.skipped ?? 0 };
  return t(adherence.assumed || adherence.skipped ? 'therapy.adherenceStanding' : 'therapy.adherenceDetail', values);
}
