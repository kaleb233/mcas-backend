import { Group, Paper, SegmentedControl, SimpleGrid, Stack, Switch, Text, Title, useComputedColorScheme } from '@mantine/core';
import { useMemo, useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useChallenges, useDays, useSchedules, useTrials } from '../../api/hooks';
import { EChart, type ChartOption } from '../../components/EChart';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { plannedEnd } from '../../lib/challenges';
import { energyColor } from '../../lib/colors';
import { dateRange, formatDateShort, shiftDate, today } from '../../lib/dates';
import { average, movingAverage, round } from '../../lib/stats';
import { trialName } from '../../lib/trials';
import { POSITIONS, primaryPosition, restingOf, type Position } from '../../lib/vitals';

type Range = '30' | '90' | '180' | '365';

export function TrendsPage() {
  const { t } = useTranslation();
  const dark = useComputedColorScheme('light') === 'dark';
  const [range, setRange] = useState<Range>('90');
  const to = today();
  const from = shiftDate(to, -Number(range) + 1);
  const days = useDays(from, to);
  const catalog = useCatalog();
  const schedules = useSchedules();
  const challenges = useChallenges();
  const trials = useTrials();
  const [showBands, setShowBands] = useState(true);
  const [chosenPosition, setChosenPosition] = useState<Position | null>(null);
  const locale = currentLocale();
  const vitalsPosition: Position = chosenPosition ?? primaryPosition(days.data ?? []) ?? 'SITTING';

  // Phase changes as lines and challenges as bands: long parallel phases as bands would cover everything.
  const marks = useMemo<Marks>(() => {
    const index = new Map(dateRange(from, to).map((date, i) => [date, i]));
    const medName = (id: string) => catalog.data?.medications.find((med) => med.id === id)?.name ?? '?';
    const phases = [...(schedules.data ?? [])].sort((a, b) => a.startDate.localeCompare(b.startDate));
    const lines: Marks['lines'] = [];
    for (const phase of phases) {
      const same = phases.filter((other) => other.medicationDefId === phase.medicationDefId && other.id !== phase.id);
      const continues = same.some((other) => other.endDate !== null && shiftDate(other.endDate, 1) >= phase.startDate && other.startDate < phase.startDate);
      const startIndex = index.get(phase.startDate);
      if (startIndex !== undefined) {
        lines.push({ index: startIndex, label: `${medName(phase.medicationDefId)}: ${t(`therapy.kinds.${continues ? 'DOSE_CHANGE' : 'START'}`)}` });
      }
      if (phase.endDate) {
        const stop = shiftDate(phase.endDate, 1);
        const followed = same.some((other) => other.startDate <= shiftDate(stop, 1) && other.startDate > phase.startDate);
        const stopIndex = index.get(stop);
        if (!followed && stopIndex !== undefined) lines.push({ index: stopIndex, label: `${medName(phase.medicationDefId)}: ${t('therapy.kinds.STOP')}` });
      }
    }
    const areas: Marks['areas'] = [];
    for (const challenge of challenges.data ?? []) {
      if (challenge.status === 'PLANNED') continue;
      const end = plannedEnd(challenge);
      if (end < from || challenge.startDate > to) continue;
      const food = catalog.data?.foods.find((item) => item.id === challenge.foodItemId)?.name ?? '?';
      areas.push({
        from: index.get(challenge.startDate < from ? from : challenge.startDate) ?? 0,
        to: index.get(end > to ? to : end) ?? 0,
        label: t('trends.challengeBand', { name: food }),
      });
    }
    for (const trial of (trials.data ?? []).flatMap((group) => group.trials.filter((item) => !item.held))) {
      if (trial.endDate < from || trial.startDate > to) continue;
      areas.push({
        from: index.get(trial.startDate < from ? from : trial.startDate) ?? 0,
        to: index.get(trial.endDate > to ? to : trial.endDate) ?? 0,
        label: t('trends.trialBand', { name: trialName(trial, catalog.data, t, locale) }),
      });
    }
    return { lines, areas: areas.sort((a, b) => a.from - b.from) };
  }, [schedules.data, challenges.data, trials.data, catalog.data, from, to, t, locale]);

  const series = useMemo(() => {
    const byDate = new Map((days.data ?? []).map((d) => [d.date, d]));
    const dates = dateRange(from, to);
    const pick = <T,>(fn: (d: NonNullable<ReturnType<typeof byDate.get>>) => T | null) =>
      dates.map((date) => {
        const d = byDate.get(date);
        return d ? fn(d) : null;
      });
    return {
      labels: dates.map((d) => formatDateShort(d, locale)),
      energy: pick((d) => d.dailyLog?.energyLevel ?? null),
      fluidDay: pick((d) => d.fluidDayMl || null),
      fluidNight: pick((d) => d.fluidNightMl || null),
      fluidTotal: pick((d) => d.fluidDayMl + d.fluidNightMl || null),
      weightMorning: pick((d) => d.dailyLog?.weightMorningKg ?? null),
      weightEvening: pick((d) => d.dailyLog?.weightEveningKg ?? null),
      urineSg: pick((d) => d.dailyLog?.urinSG ?? null),
      urineVolume: pick((d) => d.dailyLog?.urinVolumeMl ?? null),
      burden: dates.map((date) => byDate.get(date)?.symptomBurden ?? 0),
      reactions: dates.map((date) => byDate.get(date)?.reactionCount ?? 0),
      wakes: pick((d) => d.nightWakeCount || null),
      pulse: pick((d) => restingOf(d, vitalsPosition)?.heartRate ?? null),
      systolic: pick((d) => restingOf(d, vitalsPosition)?.systolic ?? null),
      diastolic: pick((d) => restingOf(d, vitalsPosition)?.diastolic ?? null),
      hasVitals: (days.data ?? []).some((d) => d.vitals.some((v) => v.count > 0)),
    };
  }, [days.data, catalog.data, from, to, locale, vitalsPosition]);

  const base = (extra: Partial<ChartOption> = {}): ChartOption => ({
    grid: { left: 44, right: 16, top: 30, bottom: 30 },
    tooltip: { trigger: 'axis' },
    legend: { top: 0, right: 0, textStyle: { fontSize: 11 } },
    xAxis: { type: 'category', data: series.labels, axisLabel: { fontSize: 10 } },
    ...extra,
  });

  const avgColor = dark ? '#58dbc6' : '#006b5e';

  const energyOption = base({
    yAxis: { type: 'value', min: -3, max: 3, interval: 1 },
    series: [
      {
        name: t('trends.energy'),
        type: 'bar',
        itemStyle: { color: energyColor(1, dark) },
        data: series.energy.map((value) => (value === null ? null : { value, itemStyle: { color: energyColor(value, dark) } })),
        barMaxWidth: 10,
      },
      { name: t('trends.movingAverage'), type: 'line', data: movingAverage(series.energy).map((v) => round(v, 2)), smooth: true, symbol: 'none', lineStyle: { width: 2.5, color: avgColor }, itemStyle: { color: avgColor }, connectNulls: true },
    ],
  });

  const fluidOption = base({
    yAxis: { type: 'value', name: 'ml', nameTextStyle: { fontSize: 10 } },
    series: [
      { name: t('trends.day'), type: 'bar', stack: 'fluid', data: series.fluidDay, itemStyle: { color: dark ? '#58dbc6' : '#006b5e' }, barMaxWidth: 10 },
      { name: t('trends.night'), type: 'bar', stack: 'fluid', data: series.fluidNight, itemStyle: { color: dark ? '#aacbe3' : '#426278' }, barMaxWidth: 10 },
      { name: t('trends.movingAverage'), type: 'line', data: movingAverage(series.fluidTotal).map((v) => round(v, 0)), smooth: true, symbol: 'none', lineStyle: { width: 2.5, color: '#f9a825' }, itemStyle: { color: '#f9a825' }, connectNulls: true },
    ],
  });

  const weightOption = base({
    yAxis: { type: 'value', scale: true, name: 'kg', nameTextStyle: { fontSize: 10 } },
    series: [
      { name: t('trends.morning'), type: 'line', data: series.weightMorning, connectNulls: true, symbolSize: 4 },
      { name: t('trends.evening'), type: 'line', data: series.weightEvening, connectNulls: true, symbolSize: 4 },
    ],
  });

  // One measure per chart: SG and volume have different units, so they get their own charts.
  const urineSgOption = base({
    legend: { show: false },
    yAxis: { type: 'value', min: 1.0, max: 1.03, axisLabel: { formatter: (v: number) => v.toFixed(3) } },
    series: [{ name: t('trends.sg'), type: 'line', data: series.urineSg, connectNulls: true, symbolSize: 4 }],
  });

  const urineVolumeOption = base({
    legend: { show: false },
    yAxis: { type: 'value', name: 'ml', nameTextStyle: { fontSize: 10 } },
    series: [{ name: t('trends.volume'), type: 'bar', data: series.urineVolume, barMaxWidth: 8, itemStyle: { borderRadius: [4, 4, 0, 0] } }],
  });

  // Burden and reaction counts are both small integers per day and share one axis.
  const symptomOption = base({
    yAxis: { type: 'value', minInterval: 1 },
    series: [
      { name: t('trends.burden'), type: 'bar', data: series.burden, itemStyle: { color: dark ? '#eb6263' : '#d32f2f', borderRadius: [4, 4, 0, 0] }, barMaxWidth: 10 },
      { name: t('trends.reactions'), type: 'scatter', data: series.reactions.map((v) => (v > 0 ? v : null)), symbolSize: 8, itemStyle: { color: dark ? '#9887ef' : '#6a4ce2' } },
      { name: t('trends.movingAverage'), type: 'line', data: movingAverage(series.burden).map((v) => round(v, 2)), smooth: true, symbol: 'none', lineStyle: { width: 2, color: avgColor }, itemStyle: { color: avgColor } },
    ],
  });

  const wakeOption = base({
    yAxis: { type: 'value', minInterval: 1 },
    series: [{ name: t('trends.nightWakes'), type: 'bar', data: series.wakes, itemStyle: { color: dark ? '#aacbe3' : '#426278' }, barMaxWidth: 10 }],
  });

  const pulseOption = base({
    yAxis: { type: 'value', scale: true, name: '/min', nameTextStyle: { fontSize: 10 } },
    series: [
      { name: t('vitals.restingPulse'), type: 'line', data: series.pulse, connectNulls: true, symbolSize: 5, itemStyle: { color: '#d6336c' }, lineStyle: { color: '#d6336c' } },
      { name: t('trends.movingAverage'), type: 'line', data: movingAverage(series.pulse).map((v) => round(v, 1)), smooth: true, symbol: 'none', lineStyle: { width: 2.5, color: avgColor }, itemStyle: { color: avgColor }, connectNulls: true },
    ],
  });

  // Systolic and diastolic share the unit, so one axis.
  const bpOption = base({
    yAxis: { type: 'value', scale: true, name: 'mmHg', nameTextStyle: { fontSize: 10 } },
    series: [
      { name: t('vitals.systolic'), type: 'line', data: series.systolic, connectNulls: true, symbolSize: 5, itemStyle: { color: '#1c7ed6' } },
      { name: t('vitals.diastolic'), type: 'line', data: series.diastolic, connectNulls: true, symbolSize: 5, itemStyle: { color: '#15aabf' } },
    ],
  });

  const positionSwitch = (
    <SegmentedControl
      size="xs"
      value={vitalsPosition}
      onChange={(value) => setChosenPosition(value as Position)}
      data={POSITIONS.map((value) => ({ value, label: t(`vitals.positions.${value}`) }))}
    />
  );

  const weights = series.weightMorning.filter((v): v is number => v !== null);
  const kpis = [
    { label: t('trends.avgEnergy'), value: round(average(series.energy), 1)?.toLocaleString(locale) ?? '–' },
    { label: t('trends.avgFluid'), value: `${round(average(series.fluidTotal), 0)?.toLocaleString(locale) ?? '–'} ml` },
    { label: t('trends.symptomDays'), value: String(series.reactions.filter((n) => n > 0).length) },
    {
      label: t('trends.weightChange'),
      value: weights.length >= 2 ? `${(weights[weights.length - 1] - weights[0] > 0 ? '+' : '')}${round(weights[weights.length - 1] - weights[0], 1)?.toLocaleString(locale)} kg` : '–',
    },
  ];

  return (
    <>
      <PageHeader
        title={t('trends.title')}
        subtitle={t('trends.subtitle')}
        right={
          <Group gap="md">
          <Switch label={t('trends.bands')} checked={showBands} onChange={(e) => setShowBands(e.currentTarget.checked)} />
          <SegmentedControl
            value={range}
            onChange={(value) => setRange(value as Range)}
            data={[
              { value: '30', label: t('table.range30') },
              { value: '90', label: t('table.range90') },
              { value: '180', label: '180' },
              { value: '365', label: t('table.range365') },
            ]}
          />
          </Group>
        }
      />
      <Stack gap="lg">
        <SimpleGrid cols={{ base: 2, md: 4 }} spacing="md">
          {kpis.map((kpi) => (
            <Paper key={kpi.label} className="mcas-card" p="md">
              <Text size="xs" c="dimmed">
                {kpi.label}
              </Text>
              <Text fw={700} size="xl">
                {kpi.value}
              </Text>
            </Paper>
          ))}
        </SimpleGrid>
        {(days.data?.length ?? 0) === 0 && !days.isLoading && <Text c="dimmed">{t('trends.noData')}</Text>}
        <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="lg">
          <ChartCard title={t('trends.energy')} option={energyOption} marks={showBands ? marks : null} />
          <ChartCard title={t('trends.symptomTags')} option={symptomOption} marks={showBands ? marks : null} />
          <ChartCard title={t('trends.fluid')} option={fluidOption} marks={showBands ? marks : null} />
          <ChartCard title={t('trends.nightWakes')} option={wakeOption} marks={showBands ? marks : null} />
          <ChartCard title={t('trends.weight')} option={weightOption} marks={showBands ? marks : null} />
          <ChartCard title={`${t('trends.urine')} · ${t('trends.sg')}`} option={urineSgOption} marks={showBands ? marks : null} />
          <ChartCard title={`${t('trends.urine')} · ${t('trends.volume')}`} option={urineVolumeOption} marks={showBands ? marks : null} />
          {series.hasVitals && (
            <>
              <ChartCard title={t('vitals.restingPulse')} option={pulseOption} marks={showBands ? marks : null} right={positionSwitch} />
              <ChartCard title={t('trends.bloodPressure')} option={bpOption} marks={showBands ? marks : null} right={positionSwitch} />
            </>
          )}
        </SimpleGrid>
      </Stack>
    </>
  );
}

interface Marks {
  lines: { index: number; label: string }[];
  areas: { from: number; to: number; label: string }[];
}

/** Room for a name above a band is scarce, and the next one begins soon. */
const short = (name: string) => (name.length > 26 ? `${name.slice(0, 25)}…` : name);

/** Adds phase lines and the bands of trials and challenges to the first series (category indices on the x-axis). */
function withMarks(option: ChartOption, marks: Marks, dark: boolean): ChartOption {
  const series = (option.series as Record<string, unknown>[] | undefined) ?? [];
  if (series.length === 0) return option;
  const labels = (option.xAxis as { data?: unknown[] } | undefined)?.data ?? [];
  // At the edges the name of a band goes inwards, or it would be cut off.
  const place = (area: Marks['areas'][number]) => (area.to > labels.length * 0.9 ? 'insideTopRight' : area.from < labels.length * 0.1 ? 'insideTopLeft' : 'insideTop');
  const first = {
    ...series[0],
    markLine: {
      silent: true,
      symbol: 'none',
      lineStyle: { type: 'dashed', color: '#8e24aa', width: 1 },
      label: { formatter: '{b}', fontSize: 9, position: 'insideEndTop' },
      data: marks.lines.map((line) => ({ xAxis: line.index, name: line.label })),
    },
    markArea: {
      silent: true,
      itemStyle: { color: 'rgba(25, 118, 210, 0.10)' },
      label: { fontSize: 9, color: dark ? '#64b5f6' : '#1565c0', textBorderWidth: 0 },
      // Neighbours in two lines, so that their names stay apart.
      data: marks.areas.map((area, index) => [{ xAxis: area.from, name: short(area.label), label: { position: place(area), distance: index % 2 ? 17 : 5 } }, { xAxis: area.to }]),
    },
  };
  // With bars, bands begin and end at ticks: one for each day, or a short trial would vanish between two labels.
  const xAxis = { ...(option.xAxis as Record<string, unknown> | undefined), axisTick: { show: false, interval: 0 } };
  return { ...option, xAxis, series: [first, ...series.slice(1)] };
}

function ChartCard({ title, option, marks, right }: { title: string; option: ChartOption; marks: Marks | null; right?: ReactNode }) {
  const dark = useComputedColorScheme('light') === 'dark';
  const shown = useMemo(() => (marks && (marks.lines.length > 0 || marks.areas.length > 0) ? withMarks(option, marks, dark) : option), [option, marks, dark]);
  return (
    <Paper className="mcas-card" p="md">
      <Group justify="space-between" mb="xs">
        <Title order={5}>{title}</Title>
        {right}
      </Group>
      <EChart option={shown} height={240} />
    </Paper>
  );
}
