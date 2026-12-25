import { Alert, Badge, Button, Checkbox, Chip, Group, List, NumberInput, Paper, Popover, SimpleGrid, Stack, Table, Text, Title } from '@mantine/core';
import { IconAlertTriangle, IconInfoCircle, IconStethoscope } from '@tabler/icons-react';
import { useMemo } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog } from '../../api/hooks';
import type { StandTestEvaluationDto, StandTestReadingDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { currentLocale } from '../../i18n';
import { timeOf } from '../../lib/dates';
import {
  ALARM_SYMPTOMS,
  formatSigned,
  formatValue,
  OVERALL_COLORS,
  PHASE_MINUTES,
  planned,
  readingOf,
  setReading,
  STAND_SYMPTOMS,
  type Phase,
} from '../../lib/vitals';

const toNumber = (value: number | string): number | null => (value === '' || value === undefined ? null : Number(value));

/** Symptoms of one minute as chips (fixed codes, never symptom entries). */
export function SymptomChips({ value, onChange, size = 'sm' }: { value: string[]; onChange: (codes: string[]) => void; size?: 'xs' | 'sm' | 'md' }) {
  const { t } = useTranslation();
  return (
    <Chip.Group multiple value={value} onChange={onChange}>
      <Group gap={6}>
        {STAND_SYMPTOMS.map((code) => (
          <Chip key={code} value={code} size={size} color={ALARM_SYMPTOMS.includes(code) ? 'red' : 'pink'}>
            {t(`standTest.symptoms.${code}`)}
          </Chip>
        ))}
      </Group>
    </Chip.Group>
  );
}

function SymptomPicker({ value, onChange, label }: { value: string[]; onChange: (codes: string[]) => void; label: string }) {
  const { t } = useTranslation();
  return (
    <Popover width={320} position="bottom-end" withArrow shadow="md">
      <Popover.Target>
        <Button size="compact-xs" variant={value.length ? 'light' : 'subtle'} color={value.length ? 'pink' : 'gray'} aria-label={label}>
          {value.length ? t('standTest.symptomCount', { n: value.length }) : '+'}
        </Button>
      </Popover.Target>
      <Popover.Dropdown>
        <SymptomChips value={value} onChange={onChange} size="xs" />
      </Popover.Dropdown>
    </Popover>
  );
}

/** One row per minute: planned measurements are highlighted, any value may be entered. */
export function ReadingsEditor({
  phase,
  minutes,
  readings,
  onChange,
  current,
}: {
  phase: Phase;
  minutes: number[];
  readings: StandTestReadingDto[];
  onChange: (next: StandTestReadingDto[]) => void;
  current?: number | null;
}) {
  const { t } = useTranslation();
  const phaseLabel = t(`standTest.phases.${phase}`);
  const field = (minute: number, key: 'heartRate' | 'systolic' | 'diastolic' | 'spo2', min: number, max: number, plannedField: boolean) => {
    const reading = readingOf(readings, phase, minute);
    return (
      <NumberInput
        size="xs"
        w={72}
        min={min}
        max={max}
        allowDecimal={false}
        hideControls
        value={reading?.[key] ?? ''}
        onChange={(value) => onChange(setReading(readings, phase, minute, { [key]: toNumber(value) }))}
        styles={plannedField ? { input: { background: 'var(--mantine-color-teal-light)' } } : undefined}
        aria-label={`${t(`vitals.${key}`)} ${phaseLabel} ${minute}`}
      />
    );
  };
  return (
    <Table.ScrollContainer minWidth={480}>
      <Table verticalSpacing={4} horizontalSpacing={6}>
        <Table.Thead>
          <Table.Tr>
            <Table.Th>{t('standTest.minute')}</Table.Th>
            <Table.Th>{t('vitals.heartRate')}</Table.Th>
            <Table.Th>{t('vitals.systolic')}</Table.Th>
            <Table.Th>{t('vitals.diastolic')}</Table.Th>
            <Table.Th>{t('vitals.spo2')}</Table.Th>
            <Table.Th>{t('standTest.symptomsShort')}</Table.Th>
          </Table.Tr>
        </Table.Thead>
        <Table.Tbody>
          {minutes.map((minute) => {
            const plan = planned(phase, minute);
            const reading = readingOf(readings, phase, minute);
            return (
              <Table.Tr key={minute} bg={current === minute ? 'var(--mantine-color-pink-light)' : undefined}>
                <Table.Td>
                  <Text size="sm" fw={plan.heartRate || plan.bloodPressure ? 700 : 400}>
                    {minute}
                  </Text>
                </Table.Td>
                <Table.Td>{field(minute, 'heartRate', 20, 250, plan.heartRate)}</Table.Td>
                <Table.Td>{field(minute, 'systolic', 50, 260, plan.bloodPressure)}</Table.Td>
                <Table.Td>{field(minute, 'diastolic', 20, 180, plan.bloodPressure)}</Table.Td>
                <Table.Td>{field(minute, 'spo2', 50, 100, false)}</Table.Td>
                <Table.Td>
                  <SymptomPicker
                    value={reading?.symptoms ?? []}
                    onChange={(symptoms) => onChange(setReading(readings, phase, minute, { symptoms }))}
                    label={`${t('standTest.symptomsShort')} ${phaseLabel} ${minute}`}
                  />
                </Table.Td>
              </Table.Tr>
            );
          })}
        </Table.Tbody>
      </Table>
    </Table.ScrollContainer>
  );
}

export function allMinutes(phase: Phase): number[] {
  const first = phase === 'SUPINE' ? 1 : 0;
  return Array.from({ length: PHASE_MINUTES - first + 1 }, (_, i) => i + first);
}

export function ProtocolInfo({ protocol }: { protocol: string }) {
  const { t } = useTranslation();
  return (
    <Stack gap={4}>
      <Text size="sm">{t(`standTest.protocolHints.${protocol}`)}</Text>
      <Text size="xs" c="dimmed">
        {t('standTest.plan')}
      </Text>
    </Stack>
  );
}

/** Confirmations before a guided test – a confirmation in the browser, not a lock (ADR 0014). */
export function SafetyChecklist({ checked, onChange }: { checked: string[]; onChange: (next: string[]) => void }) {
  const { t } = useTranslation();
  return (
    <Checkbox.Group value={checked} onChange={onChange}>
      <Stack gap="xs">
        {(['helper', 'bed', 'doctor'] as const).map((key) => (
          <Checkbox key={key} value={key} label={t(`standTest.safety.${key}`)} />
        ))}
      </Stack>
    </Checkbox.Group>
  );
}

export const SAFETY_ITEMS = 3;

export function StopSigns() {
  const { t } = useTranslation();
  return (
    <Alert color="red" variant="light" icon={<IconAlertTriangle size={18} />} title={t('standTest.stopTitle')}>
      {t('standTest.stopSigns')}
    </Alert>
  );
}

export function AlarmBanner() {
  const { t } = useTranslation();
  return (
    <Alert color="red" variant="filled" icon={<IconAlertTriangle size={18} />} title={t('standTest.alarmTitle')}>
      {t('standTest.alarm')}
    </Alert>
  );
}

// ---- Results --------------------------------------------------------------------------------

export function OverallResult({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const color = OVERALL_COLORS[evaluation.overall] ?? 'gray';
  return (
    <Alert color={color} variant="light" icon={<IconInfoCircle size={18} />} title={t(`standTest.overallShort.${evaluation.overall}`)}>
      <Stack gap="xs">
        <Text size="sm">{t(`standTest.overall.${evaluation.overall}`)}</Text>
        {evaluation.doctorReasons.length > 0 && (
          <Group gap={6}>
            <Badge color="red" leftSection={<IconStethoscope size={12} />}>
              {t('standTest.doctor')}
            </Badge>
            {evaluation.doctorReasons.map((reason) => (
              <Badge key={reason} variant="light" color="red">
                {t(`standTest.doctorReasons.${reason}`)}
              </Badge>
            ))}
          </Group>
        )}
      </Stack>
    </Alert>
  );
}

export function FindingCards({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const { heartRate: hr, bloodPressure: bp, baseline } = evaluation;
  const minutes = (list: number[]) => list.join(', ');
  // A negative "drop" is a rise; it is no drop at all.
  const dropText = (drop: number) => (drop > 0 ? `${formatValue(drop, locale)} mmHg` : t('standTest.noDrop'));
  return (
    <SimpleGrid cols={{ base: 1, md: 2 }} spacing="lg">
      <Paper className="mcas-card" p="md">
        <Group justify="space-between" mb="xs">
          <Title order={5}>{t('standTest.hrCard')}</Title>
          <Badge variant="light" color={hr.outcome === 'MET' ? 'orange' : hr.outcome === 'UNCLEAR' ? 'yellow' : 'gray'}>
            {t(`standTest.hrOutcomes.${hr.outcome}`)}
          </Badge>
        </Group>
        <Stack gap={4}>
          {baseline.heartRate != null && (
            <Text size="sm">{t('standTest.hrBaseline', { value: formatValue(baseline.heartRate, locale), minutes: minutes(baseline.heartRateMinutes) })}</Text>
          )}
          <Text size="sm" fw={600}>
            {t('standTest.hrCount', { k: hr.readingsMet, n: hr.readings })}
          </Text>
          {hr.maxIncrease != null && hr.maxIncreaseMinute != null && (
            <Text size="sm">{t('standTest.hrMax', { value: formatSigned(hr.maxIncrease, locale), minute: hr.maxIncreaseMinute })}</Text>
          )}
          {hr.maxHeartRate != null && <Text size="sm">{t('standTest.hrPeak', { value: hr.maxHeartRate })}</Text>}
          <Text size="xs" c="dimmed">
            {t('standTest.hrRule')}
          </Text>
        </Stack>
      </Paper>
      <Paper className="mcas-card" p="md">
        <Group justify="space-between" mb="xs">
          <Title order={5}>{t('standTest.bpCard')}</Title>
          <Badge
            variant="light"
            color={bp.outcome === 'ORTHOSTATIC_HYPOTENSION' || bp.outcome === 'DELAYED' ? 'red' : bp.outcome === 'UNCLEAR' ? 'yellow' : 'gray'}
          >
            {t(`standTest.bpOutcomes.${bp.outcome}`)}
            {bp.dropMinute != null ? ` · ${t('standTest.bpDropMinute', { minute: bp.dropMinute })}` : ''}
          </Badge>
        </Group>
        <Stack gap={4}>
          {baseline.systolic != null && baseline.diastolic != null && (
            <Text size="sm">
              {t('standTest.bpBaseline', {
                sys: formatValue(baseline.systolic, locale),
                dia: formatValue(baseline.diastolic, locale),
                minutes: minutes(baseline.bloodPressureMinutes),
              })}
            </Text>
          )}
          {bp.maxSystolicDrop != null && bp.maxDiastolicDrop != null && (
            <Text size="sm" fw={600}>
              {t('standTest.bpMaxDrop', { sys: dropText(bp.maxSystolicDrop), dia: dropText(bp.maxDiastolicDrop) })}
            </Text>
          )}
          <Text size="sm">{t('standTest.bpReadings', { n: bp.readings })}</Text>
          <Text size="xs" c="dimmed">
            {t('standTest.bpRule')}
          </Text>
        </Stack>
      </Paper>
    </SimpleGrid>
  );
}

export function NotesList({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const test = evaluation.test;
  const notes = evaluation.notes.filter((note) => note !== 'ABORTED');
  if (notes.length === 0 && test.status !== 'ABORTED') return null;
  return (
    <Paper className="mcas-card" p="md">
      <Title order={5} mb="xs">
        {t('standTest.notesTitle')}
      </Title>
      <List size="sm" spacing={4}>
        {test.status === 'ABORTED' && (
          <List.Item>
            {test.abortedAtMinute != null
              ? t('standTest.abortedAt', { minute: test.abortedAtMinute, reason: t(`standTest.abortReasons.${test.abortReason ?? 'OTHER'}`) })
              : t('standTest.abortedLying', { reason: t(`standTest.abortReasons.${test.abortReason ?? 'OTHER'}`) })}
          </List.Item>
        )}
        {notes.map((note) => (
          <List.Item key={note}>{t(`standTest.notes.${note}`)}</List.Item>
        ))}
      </List>
    </Paper>
  );
}

/** Pulse and blood pressure over the minutes; the standing part is shaded, the thresholds dashed. */
export function StandTestCharts({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const option = useMemo(() => {
    const points = evaluation.points;
    const labels = points.map((p) => `${p.phase === 'SUPINE' ? t('standTest.phaseShort.SUPINE') : t('standTest.phaseShort.STANDING')}${p.minute}`);
    const firstStanding = points.findIndex((p) => p.phase === 'STANDING');
    const area =
      firstStanding >= 0 ? { silent: true, itemStyle: { color: 'rgba(214, 51, 108, 0.07)' }, data: [[{ xAxis: firstStanding }, { xAxis: points.length - 1 }]] } : undefined;
    const base = (series: unknown[], unit: string): ChartOption => ({
      grid: { left: 44, right: 16, top: 30, bottom: 30 },
      legend: { top: 0, right: 0, textStyle: { fontSize: 11 } },
      tooltip: { trigger: 'axis' },
      xAxis: { type: 'category', data: labels, axisLabel: { fontSize: 10 } },
      yAxis: { type: 'value', scale: true, name: unit, nameTextStyle: { fontSize: 10 } },
      series,
    });
    const hrBase = evaluation.baseline.heartRate;
    const pulse = base(
      [
        {
          name: t('vitals.heartRate'),
          type: 'line',
          connectNulls: true,
          data: points.map((p) => p.heartRate),
          itemStyle: { color: '#d6336c' },
          markArea: area,
          markLine:
            hrBase != null
              ? {
                  silent: true,
                  symbol: 'none',
                  lineStyle: { type: 'dashed', color: '#f76707' },
                  label: { formatter: t('standTest.chartThreshold'), fontSize: 9, position: 'insideEndTop' },
                  data: [{ yAxis: hrBase + 30 }],
                }
              : undefined,
        },
      ],
      '/min',
    );
    const pressure = base(
      [
        { name: t('vitals.systolic'), type: 'line', connectNulls: true, data: points.map((p) => p.systolic), itemStyle: { color: '#1c7ed6' }, markArea: area },
        { name: t('vitals.diastolic'), type: 'line', connectNulls: true, data: points.map((p) => p.diastolic), itemStyle: { color: '#15aabf' } },
      ],
      'mmHg',
    );
    return { pulse, pressure };
  }, [evaluation, t]);
  return (
    <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="lg">
      <Paper className="mcas-card" p="md">
        <Title order={5} mb="xs">
          {t('standTest.chartPulse')}
        </Title>
        <EChart option={option.pulse} height={240} />
      </Paper>
      <Paper className="mcas-card" p="md">
        <Title order={5} mb="xs">
          {t('standTest.chartBp')}
        </Title>
        <EChart option={option.pressure} height={240} />
      </Paper>
    </SimpleGrid>
  );
}

export function PointsTable({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <Paper className="mcas-card" p="md">
      <Title order={5} mb="xs">
        {t('standTest.values')}
      </Title>
      <Table.ScrollContainer minWidth={640}>
        <Table verticalSpacing={4}>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>{t('standTest.phase')}</Table.Th>
              <Table.Th>{t('standTest.minute')}</Table.Th>
              <Table.Th>{t('vitals.heartRate')}</Table.Th>
              <Table.Th>{t('standTest.increase')}</Table.Th>
              <Table.Th>{t('vitals.bloodPressure')}</Table.Th>
              <Table.Th>{t('standTest.drop')}</Table.Th>
              <Table.Th>{t('standTest.pulsePressure')}</Table.Th>
              <Table.Th>{t('vitals.spo2')}</Table.Th>
              <Table.Th>{t('standTest.symptomsShort')}</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {evaluation.points.map((p) => (
              <Table.Tr key={`${p.phase}-${p.minute}`}>
                <Table.Td>{t(`standTest.phases.${p.phase}`)}</Table.Td>
                <Table.Td>{p.minute}</Table.Td>
                <Table.Td>{p.heartRate ?? ''}</Table.Td>
                <Table.Td>
                  {p.hrIncrease != null && (
                    <Text size="sm" fw={p.hrCriterion ? 700 : 400} c={p.hrCriterion ? 'orange' : undefined}>
                      {formatSigned(p.hrIncrease, locale)}
                    </Text>
                  )}
                </Table.Td>
                <Table.Td>{p.systolic != null ? `${p.systolic}/${p.diastolic}` : ''}</Table.Td>
                <Table.Td>
                  {p.systolicDrop != null && p.diastolicDrop != null && (
                    <Text size="sm" fw={p.bpDrop ? 700 : 400} c={p.bpDrop ? 'red' : undefined}>
                      {formatSigned(-p.systolicDrop, locale)}/{formatSigned(-p.diastolicDrop, locale)}
                    </Text>
                  )}
                </Table.Td>
                <Table.Td>{p.pulsePressure ?? ''}</Table.Td>
                <Table.Td>{p.spo2 != null ? `${p.spo2} %` : ''}</Table.Td>
                <Table.Td>
                  <Group gap={4}>
                    {p.symptoms.map((code) => (
                      <Badge key={code} size="xs" variant="light" color={ALARM_SYMPTOMS.includes(code) ? 'red' : 'pink'}>
                        {t(`standTest.symptoms.${code}`)}
                      </Badge>
                    ))}
                  </Group>
                </Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      </Table.ScrollContainer>
    </Paper>
  );
}

export function ConditionsCard({ evaluation }: { evaluation: StandTestEvaluationDto }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const meds = new Map((catalog.data?.medications ?? []).map((m) => [m.id, m]));
  const c = evaluation.conditions;
  const yesNo = (value: boolean) => (value ? t('standTest.yes') : t('standTest.no'));
  const rows: [string, string][] = [
    [t('standTest.condTime'), timeOf(evaluation.test.startTime)],
    [
      t('standTest.condMeds'),
      c.medications.length
        ? c.medications
            .map((m) => `${meds.get(m.medicationDefId)?.name ?? '?'}${m.dose != null ? ` ${m.dose.toLocaleString(currentLocale())} ${meds.get(m.medicationDefId)?.unit ?? ''}` : ''} (${timeOf(m.timestamp)}${m.assumed ? `, ${t('standing.assumed')}` : ''})`)
            .join(', ')
        : t('standTest.none'),
    ],
    [
      t('standTest.condSchedules'),
      c.schedules.length ? c.schedules.map((s) => meds.get(s.medicationDefId)?.name ?? '?').join(', ') : t('standTest.none'),
    ],
    [t('standTest.condMeals'), c.mealsBefore ? `${c.mealsBefore}${c.lastMealTime ? ` (${t('standTest.lastAt', { time: timeOf(c.lastMealTime) })})` : ''}` : t('standTest.none')],
    [t('standTest.condFluid'), `${c.fluidBeforeMl} ml`],
    [t('standTest.condReactionBefore'), yesNo(c.reactionBefore)],
    [t('standTest.condReactionDuring'), yesNo(c.reactionDuring)],
  ];
  return (
    <Paper className="mcas-card" p="md">
      <Title order={5}>{t('standTest.conditions')}</Title>
      <Text size="xs" c="dimmed" mb="xs">
        {t('standTest.conditionsHint')}
      </Text>
      <Table verticalSpacing={4}>
        <Table.Tbody>
          {rows.map(([label, value]) => (
            <Table.Tr key={label}>
              <Table.Td w="40%">
                <Text size="sm" c="dimmed">
                  {label}
                </Text>
              </Table.Td>
              <Table.Td>
                <Text size="sm">{value}</Text>
              </Table.Td>
            </Table.Tr>
          ))}
        </Table.Tbody>
      </Table>
    </Paper>
  );
}
