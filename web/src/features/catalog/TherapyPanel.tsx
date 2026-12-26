import {
  Alert,
  Badge,
  Box,
  Button,
  Group,
  List,
  Modal,
  Paper,
  SegmentedControl,
  SimpleGrid,
  Stack,
  Table,
  Text,
  Title,
  Tooltip,
} from '@mantine/core';
import { IconAlertTriangle, IconArrowDownRight, IconArrowUpRight, IconInfoCircle, IconMinus, IconPlus } from '@tabler/icons-react';
import dayjs from 'dayjs';
import { useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useResumeMedication, useScheduleSuggestions, useSchedules, useTherapyReport } from '../../api/hooks';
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
import { formatDateShort, ISO, shiftDate, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { planText, regularMedications, type RegularMedication } from '../../lib/standing';
import { useModalItem } from '../../lib/useModalItem';
import { adherenceText, PhaseForm, type PhaseTarget } from './PhaseForm';
import { StandingCards } from './StandingCards';

/** The regular medication: what is taken now, how it was before, and what happened after each change. */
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
  const medications = regularMedications(phases, today(), (id) => meds.get(id)?.name ?? '');
  const current = medications.filter((item) => item.state !== 'ENDED');
  const over = new Map(medications.filter((item) => item.state === 'ENDED').map((item) => [item.phase.id, item]));

  return (
    <Stack gap="lg">
      <Group justify="space-between" align="flex-start">
        <Text size="sm" c="dimmed" maw={640}>
          {t('therapy.intro')} {t('therapy.discuss')}
        </Text>
        <Button leftSection={<IconPlus size={18} />} onClick={() => editing.open({ mode: 'new' })}>
          {t('therapy.newPhase')}
        </Button>
      </Group>
      {phases.length === 0 && !schedules.isLoading && (
        <Alert color="teal" variant="light" icon={<IconInfoCircle size={18} />}>
          {t('therapy.noPhases')}
        </Alert>
      )}
      {catalog.data && <StandingCards items={current} catalog={catalog.data} adherence={adherence} onOpen={editing.open} />}
      {phases.length > 0 && (
        <Paper className="mcas-card" p="md">
          <Title order={5} mb="sm">
            {t('therapy.timeline')}
          </Title>
          <PhaseTimeline phases={phases} catalog={catalog.data} />
          <Table.ScrollContainer minWidth={760} mt="lg">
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
                      over={over.get(phase.id)}
                      onEdit={() => editing.open({ mode: 'edit', phase })}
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
            {[...(report.data?.changes ?? [])]
              .sort((a, b) => b.date.localeCompare(a.date))
              .map((change) => (
                <BeforeAfterCard key={`${change.scheduleId}-${change.kind}`} change={change} catalog={catalog.data} />
              ))}
          </SimpleGrid>
        </Stack>
      )}
      <Modal
        opened={editing.opened}
        onClose={editing.close}
        onExitTransitionEnd={editing.onExitTransitionEnd}
        title={<Text fw={700}>{t(editing.item ? FORM_TITLES[editing.item.mode] : 'therapy.tabs.phases')}</Text>}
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

const FORM_TITLES = { new: 'therapy.newPhase', edit: 'therapy.editPhase', change: 'therapy.changeTitle' };

function PhaseRow({
  phase,
  catalog,
  adherence,
  over,
  onEdit,
}: {
  phase: ScheduleDto;
  catalog: CatalogDto | undefined;
  adherence: AdherenceDto | undefined;
  /** Set on the last phase of a medication that is not taken any more. */
  over: RegularMedication | undefined;
  onEdit: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const resume = useResumeMedication();
  const med = catalog?.medications.find((item) => item.id === phase.medicationDefId);
  return (
    <Table.Tr style={{ cursor: 'pointer' }} onClick={onEdit}>
      <Table.Td fw={600}>{med?.name ?? '?'}</Table.Td>
      <Table.Td style={{ whiteSpace: 'nowrap' }}>{formatDateShort(phase.startDate, locale)}</Table.Td>
      <Table.Td style={{ whiteSpace: 'nowrap' }}>
        <Group gap={6}>
          {phase.endDate && formatDateShort(phase.endDate, locale)}
          {phase.startDate > today() ? (
            <Badge variant="light" color="gray">
              {t('therapy.planned')}
            </Badge>
          ) : (
            !phase.endDate && <Badge variant="light">{t('therapy.ongoing')}</Badge>
          )}
        </Group>
      </Table.Td>
      <Table.Td>{planText(phase, med?.unit ?? '', t, locale)}</Table.Td>
      <Table.Td>{phase.rampUpDays ?? 0}</Table.Td>
      <Table.Td>
        {adherence?.last28Ratio !== null && adherence?.last28Ratio !== undefined ? (
          <Tooltip label={adherenceText(adherence, t)} withArrow multiline w={260}>
            <Text size="sm" style={{ fontVariantNumeric: 'tabular-nums' }}>
              {formatPercent(adherence.last28Ratio, locale)}
            </Text>
          </Tooltip>
        ) : (
          <Text size="xs" c="dimmed">
            {phase.timesPerDay === null || phase.timesPerDay === undefined ? t('therapy.noPlan') : '–'}
          </Text>
        )}
      </Table.Td>
      <Table.Td>
        {over && (
          <Button
            size="xs"
            variant="subtle"
            loading={resume.isPending}
            onClick={(event) => {
              event.stopPropagation();
              resume.mutateAsync({ id: over.medicationId, input: { baseRev: over.rev } }).catch(notifyError);
            }}
          >
            {t('therapy.takeAgain')}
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
          {planText(suggestion, med?.unit ?? '', t, locale)} · {t('therapy.intakeDays', { value: suggestion.intakeDays })}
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
  // Two weeks of an open phase that starts later, so there is something to see of it.
  const reach = (phase: ScheduleDto) => phase.endDate ?? (phase.startDate > now ? shiftDate(phase.startDate, 13) : now);
  const last = phases.reduce((max, phase) => (reach(phase) > max ? reach(phase) : max), now);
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
                // An open phase goes on, also beyond today when something later is planned.
                const width = Math.max(0.8, position(dayjs(phase.endDate ?? last).add(1, 'day').format(ISO)) - left);
                return (
                  <Tooltip
                    key={phase.id}
                    withArrow
                    label={`${formatDateShort(phase.startDate, locale)} – ${phase.endDate ? formatDateShort(phase.endDate, locale) : t('therapy.ongoing')} · ${planText(phase, unit(medicationId), t, locale)}`}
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
                        {planText(phase, unit(medicationId), t, locale)}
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

type Metric = 'burden' | 'energy';

const SEGMENT_COLORS: Record<string, string> = { EARLIER: '#cfd8dc', BEFORE: '#e65100', TRIAL: '#b39ddb', RAMP_UP: '#90a4ae', AFTER: '#006b5e' };

const CATEGORY_ICONS: Record<string, ReactNode> = {
  LOWER: <IconArrowDownRight size={12} />,
  HIGHER: <IconArrowUpRight size={12} />,
  NO_CLEAR_DIFFERENCE: <IconMinus size={12} />,
};

function EffectRow({ effect, children }: { effect: TherapyEffectDto; children?: ReactNode }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const digits = effect.metric === 'BURDEN' ? 2 : 1;
  // More energy is better, fewer reactions and less burden are.
  const energy = effect.metric === 'ENERGY';
  const better = energy ? 'HIGHER' : 'LOWER';
  const color = effect.category === better ? 'teal' : effect.category === 'LOWER' || effect.category === 'HIGHER' ? 'red' : 'gray';
  const improvement = energy ? effect.high : effect.low !== null ? -effect.low : null;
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
      {children}
      {effect.low !== null && effect.high !== null && effect.diff !== null && (
        <Text size="xs" c="dimmed" style={{ fontVariantNumeric: 'tabular-nums' }}>
          {t('therapy.diff', {
            value: formatNumber(effect.diff, locale, digits),
            low: formatNumber(effect.low, locale, digits),
            high: formatNumber(effect.high, locale, digits),
          })}
          {effect.category === 'NO_CLEAR_DIFFERENCE' && improvement !== null && improvement > 0 && ` · ${t('therapy.notExcluded', { value: formatNumber(improvement, locale, digits) })}`}
        </Text>
      )}
    </Stack>
  );
}

function BeforeAfterCard({ change, catalog }: { change: TherapyChangeDto; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const name = (id: string | null) => catalog?.medications.find((med) => med.id === id)?.name ?? catalog?.foods.find((food) => food.id === id)?.name ?? '?';
  const effects = [change.reactions, change.burden, ...(change.energy ? [change.energy] : [])];
  const notes: string[] = [];
  if (effects.some((effect) => effect.beforeAboveUsual)) notes.push(t('therapy.aboveUsual'));
  if (effects.some((effect) => effect.daySelectionSensitive)) notes.push(t('therapy.sensitive'));
  if (effects.some((effect) => effect.category === 'NO_CLEAR_DIFFERENCE')) notes.push(t('therapy.lowPower'));
  const weeksWith = (metric: Metric) => change.weeks.filter((week) => week[metric] !== null && week[metric] !== undefined).length;
  const [metric, setMetric] = useState<Metric>(weeksWith('energy') > weeksWith('burden') ? 'energy' : 'burden');
  const label = t(`therapy.metrics.${metric === 'energy' ? 'ENERGY' : 'BURDEN'}`);

  const option: ChartOption = {
    grid: { left: 36, right: 8, top: 10, bottom: 22 },
    tooltip: { trigger: 'axis' },
    xAxis: { type: 'category', data: change.weeks.map((week) => formatDateShort(week.weekStart, locale)), axisLabel: { fontSize: 9 } },
    yAxis: metric === 'energy' ? { type: 'value', min: -3, max: 3, interval: 3, axisLabel: { fontSize: 9 } } : { type: 'value', minInterval: 0.5, axisLabel: { fontSize: 9 } },
    series: [
      {
        name: label,
        type: 'bar',
        barMaxWidth: 12,
        data: change.weeks.map((week) => ({
          value: week[metric] ?? null,
          itemStyle: { color: SEGMENT_COLORS[week.segment] ?? SEGMENT_COLORS.EARLIER, borderRadius: (week[metric] ?? 0) < 0 ? [0, 0, 3, 3] : [3, 3, 0, 0] },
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
        {change.energy && (
          <EffectRow effect={change.energy}>
            <Text size="xs" c="dimmed">
              {t('therapy.energyDays', { before: change.energyDaysBefore ?? 0, after: change.energyDaysAfter ?? 0 })}
            </Text>
          </EffectRow>
        )}
        {change.weeks.length > 0 && (
          <Stack gap={2}>
            <Group justify="space-between" wrap="wrap" gap={6}>
              <Group gap={6}>
                <Text size="xs" c="dimmed">
                  {t('therapy.weeks')}
                </Text>
                <SegmentedControl
                  size="xs"
                  value={metric}
                  onChange={(value) => setMetric(value as Metric)}
                  data={[
                    { value: 'energy', label: t('therapy.weeksEnergy') },
                    { value: 'burden', label: t('therapy.weeksBurden') },
                  ]}
                />
              </Group>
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
                  // Of something in everyday life the title comes along.
                  name: item.kind === 'TRIAL' && !item.refId ? item.detail : item.detail === 'OMIT' ? t('trials.without', { name: name(item.refId) }) : name(item.refId),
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
