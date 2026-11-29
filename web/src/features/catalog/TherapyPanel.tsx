import {
  Alert,
  Badge,
  Box,
  Button,
  Group,
  List,
  Modal,
  NumberInput,
  Paper,
  Select,
  SimpleGrid,
  Stack,
  Table,
  Text,
  Textarea,
  Title,
  Tooltip,
} from '@mantine/core';
import { DatePickerInput } from '@mantine/dates';
import { IconAlertTriangle, IconArrowDownRight, IconArrowUpRight, IconCalendar, IconInfoCircle, IconMinus, IconPlus } from '@tabler/icons-react';
import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import { useMemo, useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import {
  useCatalog,
  useChangeSchedule,
  useDeleteSchedule,
  useSaveSchedule,
  useScheduleSuggestions,
  useSchedules,
  useTherapyReport,
} from '../../api/hooks';
import type {
  AdherenceDto,
  CatalogDto,
  ScheduleDto,
  ScheduleSuggestionDto,
  TherapyChangeDto,
  TherapyEffectDto,
} from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { currentLocale } from '../../i18n';
import { formatNumber, formatPercent } from '../../lib/analysis';
import { defaultRampUp } from '../../lib/challenges';
import { formatDateShort, ISO, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { useModalItem } from '../../lib/useModalItem';

type PhaseTarget =
  | { mode: 'new'; suggestion?: ScheduleSuggestionDto }
  | { mode: 'edit'; phase: ScheduleDto }
  | { mode: 'change'; phase: ScheduleDto };

export function TherapyPanel() {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const schedules = useSchedules();
  const report = useTherapyReport();
  const suggestions = useScheduleSuggestions();
  const editing = useModalItem<PhaseTarget>();
  const phases = schedules.data ?? [];
  const meds = new Map((catalog.data?.medications ?? []).map((med) => [med.id, med]));
  const adherence = new Map((report.data?.adherence ?? []).map((item) => [item.scheduleId, item]));

  return (
    <Stack gap="lg">
      <Group justify="flex-end">
        <Button leftSection={<IconPlus size={18} />} onClick={() => editing.open({ mode: 'new' })}>
          {t('therapy.newPhase')}
        </Button>
      </Group>
      {phases.length === 0 && !schedules.isLoading && (
        <Alert color="teal" variant="light" icon={<IconInfoCircle size={18} />}>
          {t('therapy.noPhases')}
        </Alert>
      )}
      {phases.length > 0 && (
        <Paper className="mcas-card" p="md">
          <Title order={5} mb="sm">
            {t('therapy.timeline')}
          </Title>
          <PhaseTimeline phases={phases} catalog={catalog.data} />
        </Paper>
      )}
      {phases.length > 0 && (
        <Paper className="mcas-card" p="md">
          <Table.ScrollContainer minWidth={760}>
            <Table highlightOnHover verticalSpacing="xs">
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>{t('therapy.medication')}</Table.Th>
                  <Table.Th>{t('therapy.start')}</Table.Th>
                  <Table.Th>{t('therapy.end')}</Table.Th>
                  <Table.Th>{t('therapy.dose')}</Table.Th>
                  <Table.Th>{t('therapy.rampUp')}</Table.Th>
                  <Table.Th>
                    {t('therapy.adherence')} · {t('therapy.adherence28')}
                  </Table.Th>
                  <Table.Th />
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {[...phases]
                  .sort((a, b) => (meds.get(a.medicationDefId)?.name ?? '').localeCompare(meds.get(b.medicationDefId)?.name ?? '') || a.startDate.localeCompare(b.startDate))
                  .map((phase) => (
                    <PhaseRow
                      key={phase.id}
                      phase={phase}
                      catalog={catalog.data}
                      adherence={adherence.get(phase.id)}
                      onEdit={() => editing.open({ mode: 'edit', phase })}
                      onChange={() => editing.open({ mode: 'change', phase })}
                    />
                  ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Paper>
      )}
      {(suggestions.data?.length ?? 0) > 0 && (
        <Paper className="mcas-card" p="md">
          <Title order={5}>{t('therapy.suggestions')}</Title>
          <Text size="xs" c="dimmed" mb="sm">
            {t('therapy.suggestionsHint')}
          </Text>
          <Stack gap="xs">
            {suggestions.data?.map((suggestion) => (
              <SuggestionRow
                key={`${suggestion.medicationDefId}-${suggestion.startDate}`}
                suggestion={suggestion}
                catalog={catalog.data}
                onAdopt={() => editing.open({ mode: 'new', suggestion })}
              />
            ))}
          </Stack>
        </Paper>
      )}
      {(report.data?.changes.length ?? 0) > 0 && (
        <Stack gap="sm">
          <Group justify="space-between" align="flex-end">
            <Stack gap={2}>
              <Title order={4}>{t('therapy.beforeAfter')}</Title>
              <Text size="xs" c="dimmed">
                {t('therapy.beforeAfterHint')}
              </Text>
            </Stack>
            {report.data && report.data.comparisons > 0 && (
              <Text size="xs" c="dimmed">
                {t('therapy.chance', { n: report.data.comparisons, expected: formatNumber(report.data.comparisons * 0.05, currentLocale()) })}
              </Text>
            )}
          </Group>
          <Alert color="gray" variant="light" icon={<IconInfoCircle size={18} />}>
            {t('therapy.caveat')}
          </Alert>
          <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="md">
            {report.data?.changes.map((change) => (
              <BeforeAfterCard key={`${change.scheduleId}-${change.kind}`} change={change} catalog={catalog.data} />
            ))}
          </SimpleGrid>
        </Stack>
      )}
      <Modal
        opened={editing.opened}
        onClose={editing.close}
        onExitTransitionEnd={editing.onExitTransitionEnd}
        title={<Text fw={700}>{editing.item?.mode === 'change' ? t('therapy.changeDose') : t('therapy.tabs.phases')}</Text>}
        size="lg"
      >
        {editing.item !== null && catalog.data && (
          <PhaseForm
            target={editing.item}
            catalog={catalog.data}
            adherence={editing.item.mode === 'edit' ? adherence.get(editing.item.phase.id) : undefined}
            onClose={editing.close}
          />
        )}
      </Modal>
    </Stack>
  );
}

function doseLabel(phase: { dose: number | null; timesPerDay: number | null }, unit: string, t: TFunction) {
  const dose = phase.dose !== null ? `${phase.dose.toLocaleString()} ${unit}` : '';
  const times = phase.timesPerDay !== null ? t('therapy.perDay', { value: phase.timesPerDay }) : '';
  return [dose, times].filter(Boolean).join(' · ') || '–';
}

function PhaseRow({
  phase,
  catalog,
  adherence,
  onEdit,
  onChange,
}: {
  phase: ScheduleDto;
  catalog: CatalogDto | undefined;
  adherence: AdherenceDto | undefined;
  onEdit: () => void;
  onChange: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const med = catalog?.medications.find((item) => item.id === phase.medicationDefId);
  return (
    <Table.Tr style={{ cursor: 'pointer' }} onClick={onEdit}>
      <Table.Td fw={600}>{med?.name ?? '?'}</Table.Td>
      <Table.Td>{formatDateShort(phase.startDate, locale)}</Table.Td>
      <Table.Td>{phase.endDate ? formatDateShort(phase.endDate, locale) : <Badge variant="light">{t('therapy.ongoing')}</Badge>}</Table.Td>
      <Table.Td>{doseLabel(phase, med?.unit ?? '', t)}</Table.Td>
      <Table.Td>{phase.rampUpDays ?? 0}</Table.Td>
      <Table.Td>
        {adherence?.last28Ratio !== null && adherence?.last28Ratio !== undefined ? (
          <Tooltip label={t('therapy.adherenceHint')} withArrow multiline w={260}>
            <Text size="sm" style={{ fontVariantNumeric: 'tabular-nums' }}>
              {formatPercent(adherence.last28Ratio, locale)}
            </Text>
          </Tooltip>
        ) : (
          <Text size="xs" c="dimmed">
            {phase.timesPerDay === null ? t('therapy.noPlan') : '–'}
          </Text>
        )}
      </Table.Td>
      <Table.Td>
        {!phase.endDate && (
          <Button
            size="xs"
            variant="subtle"
            onClick={(event) => {
              event.stopPropagation();
              onChange();
            }}
          >
            {t('therapy.changeDose')}
          </Button>
        )}
      </Table.Td>
    </Table.Tr>
  );
}

function SuggestionRow({ suggestion, catalog, onAdopt }: { suggestion: ScheduleSuggestionDto; catalog: CatalogDto | undefined; onAdopt: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const med = catalog?.medications.find((item) => item.id === suggestion.medicationDefId);
  return (
    <Group justify="space-between" wrap="nowrap">
      <Stack gap={0}>
        <Text fw={600}>{med?.name ?? '?'}</Text>
        <Text size="xs" c="dimmed">
          {formatDateShort(suggestion.startDate, locale)} – {suggestion.endDate ? formatDateShort(suggestion.endDate, locale) : t('therapy.ongoing')} ·{' '}
          {doseLabel(suggestion, med?.unit ?? '', t)} · {t('therapy.intakeDays', { value: suggestion.intakeDays })}
        </Text>
      </Stack>
      <Button size="xs" variant="light" leftSection={<IconPlus size={14} />} onClick={onAdopt}>
        {t('therapy.adopt')}
      </Button>
    </Group>
  );
}

/** One row per medication with its phases as bars over the whole span, plus a line for today. */
function PhaseTimeline({ phases, catalog }: { phases: ScheduleDto[]; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const now = today();
  const first = phases.reduce((min, phase) => (phase.startDate < min ? phase.startDate : min), now);
  const last = phases.reduce((max, phase) => ((phase.endDate ?? now) > max ? (phase.endDate ?? now) : max), now);
  const total = Math.max(1, dayjs(last).diff(dayjs(first), 'day') + 1);
  const position = (date: string) => (dayjs(date).diff(dayjs(first), 'day') / total) * 100;
  const rows = new Map<string, ScheduleDto[]>();
  for (const phase of phases) rows.set(phase.medicationDefId, [...(rows.get(phase.medicationDefId) ?? []), phase]);
  const name = (id: string) => catalog?.medications.find((med) => med.id === id)?.name ?? '?';
  const unit = (id: string) => catalog?.medications.find((med) => med.id === id)?.unit ?? '';

  return (
    <Stack gap={6}>
      {[...rows.entries()]
        .sort(([a], [b]) => name(a).localeCompare(name(b)))
        .map(([medicationId, list]) => (
          <Group key={medicationId} gap="sm" wrap="nowrap">
            <Text size="sm" w={160} truncate fw={500}>
              {name(medicationId)}
            </Text>
            <Box pos="relative" h={24} style={{ flex: 1, background: 'var(--mcas-surface-container)', borderRadius: 6 }}>
              {list.map((phase) => {
                const left = position(phase.startDate);
                const width = Math.max(0.8, position(dayjs(phase.endDate ?? now).add(1, 'day').format(ISO)) - left);
                return (
                  <Tooltip
                    key={phase.id}
                    withArrow
                    label={`${formatDateShort(phase.startDate, locale)} – ${phase.endDate ? formatDateShort(phase.endDate, locale) : t('therapy.ongoing')} · ${doseLabel(phase, unit(medicationId), t)}`}
                  >
                    <Box
                      pos="absolute"
                      top={2}
                      h={20}
                      left={`${left}%`}
                      w={`${width}%`}
                      bg="var(--mantine-primary-color-light)"
                      style={{ borderRadius: 5, borderLeft: '3px solid var(--mantine-primary-color-filled)', overflow: 'hidden' }}
                    >
                      <Text size="10px" px={4} lh="20px" truncate>
                        {doseLabel(phase, unit(medicationId), t)}
                      </Text>
                    </Box>
                  </Tooltip>
                );
              })}
              <Tooltip label={t('therapy.today')} withArrow>
                <Box pos="absolute" top={0} h={24} w={2} left={`${position(now)}%`} bg="var(--mantine-color-red-6)" />
              </Tooltip>
            </Box>
          </Group>
        ))}
      <Group justify="space-between" ml={172}>
        <Text size="xs" c="dimmed">
          {formatDateShort(first, locale)}
        </Text>
        <Text size="xs" c="dimmed">
          {last === now ? t('therapy.today') : formatDateShort(last, locale)}
        </Text>
      </Group>
    </Stack>
  );
}

const SEGMENT_COLORS: Record<string, string> = { EARLIER: '#cfd8dc', BEFORE: '#e65100', RAMP_UP: '#90a4ae', AFTER: '#006b5e' };

const CATEGORY_ICONS: Record<string, ReactNode> = {
  LOWER: <IconArrowDownRight size={12} />,
  HIGHER: <IconArrowUpRight size={12} />,
  NO_CLEAR_DIFFERENCE: <IconMinus size={12} />,
};

function EffectRow({ effect }: { effect: TherapyEffectDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const digits = effect.metric === 'BURDEN' ? 2 : 1;
  const color = effect.category === 'LOWER' ? 'teal' : effect.category === 'HIGHER' ? 'red' : 'gray';
  return (
    <Stack gap={2}>
      <Group justify="space-between" wrap="nowrap" align="flex-start">
        <Text size="sm" fw={500}>
          {t(`therapy.metrics.${effect.metric}`)}
        </Text>
        <Badge size="sm" variant="light" color={color} leftSection={CATEGORY_ICONS[effect.category]} tt="none">
          {t(`therapy.categories.${effect.category}`)}
        </Badge>
      </Group>
      <Text size="sm" style={{ fontVariantNumeric: 'tabular-nums' }}>
        {t('therapy.beforeShort')} {formatNumber(effect.before, locale, digits)} → {t('therapy.afterShort')} {formatNumber(effect.after, locale, digits)}
      </Text>
      {effect.low !== null && effect.high !== null && effect.diff !== null && (
        <Text size="xs" c="dimmed" style={{ fontVariantNumeric: 'tabular-nums' }}>
          {t('therapy.diff', {
            value: formatNumber(effect.diff, locale, digits),
            low: formatNumber(effect.low, locale, digits),
            high: formatNumber(effect.high, locale, digits),
          })}
          {effect.category === 'NO_CLEAR_DIFFERENCE' && effect.low < 0 && ` · ${t('therapy.notExcluded', { value: formatNumber(-effect.low, locale, digits) })}`}
        </Text>
      )}
    </Stack>
  );
}

function BeforeAfterCard({ change, catalog }: { change: TherapyChangeDto; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const name = (id: string | null) => catalog?.medications.find((med) => med.id === id)?.name ?? catalog?.foods.find((food) => food.id === id)?.name ?? '?';
  const notes: string[] = [];
  if (change.burden.beforeAboveUsual || change.reactions.beforeAboveUsual) notes.push(t('therapy.aboveUsual'));
  if (change.burden.daySelectionSensitive || change.reactions.daySelectionSensitive) notes.push(t('therapy.sensitive'));
  if (change.reactions.category === 'NO_CLEAR_DIFFERENCE' || change.burden.category === 'NO_CLEAR_DIFFERENCE') notes.push(t('therapy.lowPower'));

  const option: ChartOption = {
    grid: { left: 36, right: 8, top: 10, bottom: 22 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: change.weeks.map((week) => formatDateShort(week.weekStart, locale)), axisLabel: { fontSize: 9 } },
    yAxis: { type: 'value', minInterval: 0.5, axisLabel: { fontSize: 9 } },
    series: [
      {
        name: t('therapy.metrics.BURDEN'),
        type: 'bar',
        barMaxWidth: 12,
        data: change.weeks.map((week) => ({
          value: week.burden,
          itemStyle: { color: SEGMENT_COLORS[week.segment] ?? SEGMENT_COLORS.EARLIER, borderRadius: [3, 3, 0, 0] },
        })),
      },
    ],
  };

  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="sm">
        <Group justify="space-between" wrap="nowrap">
          <Title order={5}>
            {name(change.medicationDefId)} · {t(`therapy.kinds.${change.kind}`)} {formatDateShort(change.date, locale)}
          </Title>
          {change.rampUpDays > 0 && (
            <Badge size="xs" variant="outline" color="gray" tt="none">
              {t('therapy.rampUpShort', { value: change.rampUpDays })}
            </Badge>
          )}
        </Group>
        <Text size="xs" c="dimmed">
          {change.beforeFrom && change.beforeTo && `${formatDateShort(change.beforeFrom, locale)} – ${formatDateShort(change.beforeTo, locale)}`}
          {' → '}
          {change.afterFrom && change.afterTo && `${formatDateShort(change.afterFrom, locale)} – ${formatDateShort(change.afterTo, locale)}`}
          {' · '}
          {t('therapy.days', { included: change.beforeIncluded + change.afterIncluded, total: change.beforeDays + change.afterDays })}
        </Text>
        <EffectRow effect={change.reactions} />
        <EffectRow effect={change.burden} />
        {change.weeks.length > 0 && (
          <Stack gap={2}>
            <Group justify="space-between" wrap="wrap" gap={6}>
              <Text size="xs" c="dimmed">
                {t('therapy.weeks')} · {t('therapy.metrics.BURDEN')}
              </Text>
              <Group gap={8}>
                {Object.entries(SEGMENT_COLORS)
                  .filter(([segment]) => change.weeks.some((week) => week.segment === segment))
                  .map(([segment, color]) => (
                    <Group key={segment} gap={4} wrap="nowrap">
                      <Box w={8} h={8} style={{ borderRadius: 2, background: color }} />
                      <Text size="xs" c="dimmed">
                        {t(`therapy.segments.${segment}`)}
                      </Text>
                    </Group>
                  ))}
              </Group>
            </Group>
            <EChart option={option} height={120} />
          </Stack>
        )}
        {notes.map((note) => (
          <Text key={note} size="xs" c="dimmed">
            {note}
          </Text>
        ))}
        {change.confounders.length > 0 && (
          <List size="xs" spacing={2} icon={<IconAlertTriangle size={12} color="var(--mantine-color-orange-6)" />}>
            {change.confounders.map((item, index) => (
              <List.Item key={`${item.kind}-${index}`}>
                {t(`therapy.confounders.${item.kind}`, {
                  name: name(item.refId),
                  kind: item.detail ? t(`therapy.kinds.${item.detail}`, { defaultValue: item.detail }) : '',
                  date: item.date ? formatDateShort(item.date, locale) : '',
                  side: item.detail ? t(`therapy.${item.detail === 'BEFORE' ? 'beforeShort' : 'afterShort'}`) : '',
                  value: item.value !== null ? formatPercent(item.value, locale) : '',
                  defaultValue: item.kind,
                })}
              </List.Item>
            ))}
          </List>
        )}
      </Stack>
    </Paper>
  );
}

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
  const locale = currentLocale();
  const save = useSaveSchedule();
  const change = useChangeSchedule();
  const remove = useDeleteSchedule();
  const phase = target.mode === 'new' ? undefined : target.phase;
  const suggestion = target.mode === 'new' ? target.suggestion : undefined;
  const medications = catalog.medications.filter((med) => med.isActive || med.id === phase?.medicationDefId);
  const [medicationId, setMedicationId] = useState<string | null>(phase?.medicationDefId ?? suggestion?.medicationDefId ?? null);
  const [start, setStart] = useState<string>(target.mode === 'change' ? today() : (phase?.startDate ?? suggestion?.startDate ?? today()));
  const [end, setEnd] = useState<string | null>(phase?.endDate ?? suggestion?.endDate ?? null);
  const [dose, setDose] = useState<number | string>(phase?.dose ?? suggestion?.dose ?? '');
  const [timesPerDay, setTimesPerDay] = useState<number | string>(phase?.timesPerDay ?? suggestion?.timesPerDay ?? '');
  const initialRampUp = phase?.rampUpDays ?? defaultRampUp(catalog.medications.find((med) => med.id === medicationId)?.kind);
  const [rampUp, setRampUp] = useState<number | string>(target.mode === 'change' ? 0 : initialRampUp);
  const [comment, setComment] = useState(phase?.comment ?? '');
  const [confirming, setConfirming] = useState(false);
  const busy = save.isPending || change.isPending;
  const numberOrNull = (value: number | string) => (value === '' ? null : Number(value));

  const submit = async () => {
    if (!medicationId) return;
    try {
      if (target.mode === 'change') {
        await change.mutateAsync({
          id: target.phase.id,
          input: {
            date: start,
            dose: numberOrNull(dose),
            timesPerDay: numberOrNull(timesPerDay),
            rampUpDays: numberOrNull(rampUp),
            comment: comment.trim() || null,
            baseRev: target.phase.rev,
          },
        });
      } else {
        await save.mutateAsync({
          id: phase?.id,
          input: {
            medicationDefId: medicationId,
            startDate: start,
            endDate: end,
            dose: numberOrNull(dose),
            timesPerDay: numberOrNull(timesPerDay),
            rampUpDays: numberOrNull(rampUp),
            comment: comment.trim() || null,
            baseRev: phase?.rev ?? null,
          },
        });
      }
      onClose();
    } catch (error) {
      notifyError(error);
    }
  };

  const dateInput = (label: string, value: string | null, onChange: (value: string | null) => void, clearable = false) => (
    <DatePickerInput
      label={label}
      value={value}
      onChange={(next) => onChange(next ? dayjs(next).format(ISO) : null)}
      valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
      leftSection={<IconCalendar size={16} />}
      clearable={clearable}
      placeholder={clearable ? t('therapy.ongoing') : undefined}
    />
  );

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <Stack>
        <Select
          label={t('therapy.medication')}
          data={medications.map((med) => ({ value: med.id, label: med.name }))}
          value={medicationId}
          onChange={(value) => {
            setMedicationId(value);
            if (!phase) setRampUp(defaultRampUp(catalog.medications.find((med) => med.id === value)?.kind));
          }}
          disabled={target.mode !== 'new'}
          searchable
          required
        />
        <SimpleGrid cols={{ base: 1, sm: 2 }}>
          {dateInput(target.mode === 'change' ? t('therapy.changeDate') : t('therapy.start'), start, (value) => value && setStart(value))}
          {target.mode !== 'change' && dateInput(t('therapy.end'), end, setEnd, true)}
        </SimpleGrid>
        <SimpleGrid cols={{ base: 1, sm: 3 }}>
          <NumberInput label={t('therapy.dose')} value={dose} onChange={setDose} min={0} decimalScale={3} />
          <NumberInput label={t('therapy.timesPerDay')} value={timesPerDay} onChange={setTimesPerDay} min={1} max={24} allowDecimal={false} />
          <NumberInput label={t('therapy.rampUp')} value={rampUp} onChange={setRampUp} min={0} max={180} allowDecimal={false} />
        </SimpleGrid>
        <Text size="xs" c="dimmed">
          {t('therapy.rampUpHint')}
        </Text>
        <Textarea label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={1} />
        {adherence && <AdherenceDetail adherence={adherence} />}
        <Group justify="space-between" mt="md">
          {target.mode === 'edit' ? (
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
          ) : (
            <span />
          )}
          <Group gap="sm">
            <Button variant="default" onClick={onClose}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" loading={busy} disabled={!medicationId}>
              {t('common.save')}
            </Button>
          </Group>
        </Group>
      </Stack>
    </form>
  );
}

/** Weekly adherence as bars and the last 12 weeks as a day grid. */
function AdherenceDetail({ adherence }: { adherence: AdherenceDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const recent = useMemo(() => adherence.days.slice(-84), [adherence.days]);
  const option: ChartOption = {
    grid: { left: 36, right: 8, top: 10, bottom: 22 },
    tooltip: { trigger: 'axis', valueFormatter: (value: number) => formatPercent(value, locale) },
    xAxis: { type: 'category', data: adherence.weeks.map((week) => formatDateShort(week.weekStart, locale)), axisLabel: { fontSize: 9 } },
    yAxis: { type: 'value', min: 0, max: 1, axisLabel: { fontSize: 9, formatter: (value: number) => formatPercent(value, locale) } },
    series: [{ name: t('therapy.adherence'), type: 'bar', barMaxWidth: 12, data: adherence.weeks.map((week) => week.ratio), itemStyle: { color: '#006b5e' } }],
  };
  return (
    <Stack gap={6}>
      <Text size="sm" fw={500}>
        {t('therapy.adherence')}
      </Text>
      <Text size="xs" c="dimmed">
        {t('therapy.adherenceDetail', {
          taken: adherence.taken,
          planned: adherence.planned,
          logged: adherence.loggedDays,
          unlogged: adherence.unloggedDays,
        })}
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
