import { Alert, Badge, Button, Grid, Group, Paper, SegmentedControl, Skeleton, Stack, Table, Tabs, Text, Title } from '@mantine/core';
import { IconHeartbeat, IconPlayerPlay, IconPlus, IconWalk } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useStandTests, useVitalsReport } from '../../api/hooks';
import type { VitalDto, VitalsReportDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatDateShort, shiftDate, timeOf, today } from '../../lib/dates';
import { clearDraft, formatSigned, formatValue, loadDraft, OVERALL_COLORS, POSITIONS, type Position } from '../../lib/vitals';
import type { VitalsSearch, VitalsTab } from '../../router';
import { EntryModal, type EditTarget } from '../journal/EntryModal';

type Range = '30' | '90' | '365';

const COLORS = { pulse: '#d6336c', systolic: '#1c7ed6', diastolic: '#15aabf', during: '#fa5252', point: '#adb5bd' };

export function VitalsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as VitalsSearch;
  const tab: VitalsTab = search.tab ?? 'measurements';
  const [edit, setEdit] = useState<{ date: string; target: EditTarget } | null>(null);
  return (
    <>
      <PageHeader
        title={t('vitals.title')}
        subtitle={t('vitals.subtitle')}
        right={
          <Group gap="xs">
            <Button variant="light" leftSection={<IconPlus size={16} />} onClick={() => setEdit({ date: today(), target: { kind: 'vital' } })}>
              {t('vitals.add')}
            </Button>
            <Button variant="light" leftSection={<IconWalk size={16} />} onClick={() => void navigate({ to: '/vitals/stand-tests/new' })}>
              {t('standTest.new')}
            </Button>
          </Group>
        }
      />
      <Tabs
        value={tab}
        onChange={(value) => void navigate({ to: '/vitals', search: { tab: (value as VitalsTab) ?? 'measurements' } })}
        keepMounted={false}
      >
        <Tabs.List mb="lg">
          <Tabs.Tab value="measurements" leftSection={<IconHeartbeat size={16} />}>
            {t('vitals.tabMeasurements')}
          </Tabs.Tab>
          <Tabs.Tab value="stand-tests" leftSection={<IconWalk size={16} />}>
            {t('vitals.tabStandTests')}
          </Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="measurements">
          <MeasurementsTab onEdit={(entry) => setEdit({ date: entry.date, target: { kind: 'vital', entry } })} />
        </Tabs.Panel>
        <Tabs.Panel value="stand-tests">
          <StandTestsTab />
        </Tabs.Panel>
      </Tabs>
      <EntryModal date={edit?.date ?? today()} target={edit?.target ?? null} onClose={() => setEdit(null)} />
    </>
  );
}

function MeasurementsTab({ onEdit }: { onEdit: (entry: VitalDto) => void }) {
  const { t } = useTranslation();
  const [range, setRange] = useState<Range>('90');
  const [chosen, setChosen] = useState<Position | null>(null);
  const to = today();
  const from = shiftDate(to, -Number(range) + 1);
  const report = useVitalsReport(from, to);
  const position: Position = chosen ?? (report.data?.primaryPosition as Position | null) ?? 'SITTING';

  if (!report.data) return <Skeleton h={320} radius="lg" />;
  const data = report.data;
  return (
    <Stack gap="lg">
      <Group justify="space-between" wrap="wrap">
        <SegmentedControl
          value={position}
          onChange={(value) => setChosen(value as Position)}
          data={POSITIONS.map((value) => ({ value, label: t(`vitals.positions.${value}`) }))}
          aria-label={t('vitals.position')}
        />
        <SegmentedControl
          value={range}
          onChange={(value) => setRange(value as Range)}
          data={[
            { value: '30', label: t('table.range30') },
            { value: '90', label: t('table.range90') },
            { value: '365', label: t('table.range365') },
          ]}
        />
      </Group>
      {data.entries.length === 0 ? (
        <Text c="dimmed">{t('vitals.empty')}</Text>
      ) : (
        <>
          <Grid gap="lg">
            <Grid.Col span={{ base: 12, lg: 6 }}>
              <Paper className="mcas-card" p="md">
                <Title order={5} mb="xs">
                  {t('vitals.chartPulse')}
                </Title>
                <VitalChart report={data} position={position} kind="pulse" />
              </Paper>
            </Grid.Col>
            <Grid.Col span={{ base: 12, lg: 6 }}>
              <Paper className="mcas-card" p="md">
                <Title order={5} mb="xs">
                  {t('vitals.chartBp')}
                </Title>
                <VitalChart report={data} position={position} kind="bp" />
              </Paper>
            </Grid.Col>
          </Grid>
          <Text size="xs" c="dimmed">
            {t('vitals.restingHint')}
          </Text>
          <MeasurementList report={data} onEdit={onEdit} />
        </>
      )}
    </Stack>
  );
}

/** Daily resting values as a line, single measurements of the position as points (red: during a reaction). */
function VitalChart({ report, position, kind }: { report: VitalsReportDto; position: Position; kind: 'pulse' | 'bp' }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const option = useMemo<ChartOption>(() => {
    const noon = (date: string) => dayjs(`${date}T12:00`).valueOf();
    const during = new Set(report.duringReactionIds);
    const entries = report.entries.filter((entry) => entry.position === position);
    const resting = report.days
      .map((day) => ({ date: day.date, value: day.positions.find((p) => p.position === position && p.count > 0) }))
      .filter((day) => day.value);
    const pointStyle = (entry: VitalDto) => ({ color: during.has(entry.id) ? COLORS.during : COLORS.point });
    const series =
      kind === 'pulse'
        ? [
            {
              name: t('vitals.restingPulse'),
              type: 'line',
              data: resting.filter((day) => day.value?.heartRate != null).map((day) => [noon(day.date), day.value?.heartRate]),
              lineStyle: { color: COLORS.pulse, width: 2 },
              itemStyle: { color: COLORS.pulse },
              symbolSize: 6,
            },
            {
              name: t('vitals.measurements'),
              type: 'scatter',
              data: entries.filter((e) => e.heartRate != null).map((e) => ({ value: [e.timestamp, e.heartRate], itemStyle: pointStyle(e) })),
              itemStyle: { color: COLORS.point },
              symbolSize: 6,
            },
          ]
        : [
            {
              name: t('vitals.systolic'),
              type: 'line',
              data: resting.filter((day) => day.value?.systolic != null).map((day) => [noon(day.date), day.value?.systolic]),
              lineStyle: { color: COLORS.systolic, width: 2 },
              itemStyle: { color: COLORS.systolic },
              symbolSize: 6,
            },
            {
              name: t('vitals.diastolic'),
              type: 'line',
              data: resting.filter((day) => day.value?.diastolic != null).map((day) => [noon(day.date), day.value?.diastolic]),
              lineStyle: { color: COLORS.diastolic, width: 2 },
              itemStyle: { color: COLORS.diastolic },
              symbolSize: 6,
            },
            {
              name: t('vitals.measurements'),
              type: 'scatter',
              data: entries
                .filter((e) => e.systolic != null)
                .flatMap((e) => [
                  { value: [e.timestamp, e.systolic], itemStyle: pointStyle(e) },
                  { value: [e.timestamp, e.diastolic], itemStyle: pointStyle(e) },
                ]),
              itemStyle: { color: COLORS.point },
              symbolSize: 5,
            },
          ];
    return {
      grid: { left: 44, right: 16, top: 30, bottom: 30 },
      legend: { top: 0, right: 0, textStyle: { fontSize: 11 } },
      tooltip: { trigger: 'item', valueFormatter: (value: number) => formatValue(value, locale) },
      xAxis: {
        type: 'time',
        boundaryGap: ['2%', '2%'],
        axisLabel: { hideOverlap: true, formatter: (value: number) => new Intl.DateTimeFormat(locale, { day: '2-digit', month: '2-digit' }).format(value) },
      },
      yAxis: { type: 'value', scale: true, name: kind === 'pulse' ? '/min' : 'mmHg', nameTextStyle: { fontSize: 10 } },
      series,
    };
  }, [report, position, kind, t, locale]);
  return <EChart option={option} height={260} />;
}

function MeasurementList({ report, onEdit }: { report: VitalsReportDto; onEdit: (entry: VitalDto) => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const during = new Set(report.duringReactionIds);
  return (
    <Paper className="mcas-card" p="md">
      <Title order={5} mb="xs">
        {t('vitals.list')}
      </Title>
      <Table.ScrollContainer minWidth={560}>
        <Table highlightOnHover verticalSpacing={6}>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>{t('common.date')}</Table.Th>
              <Table.Th>{t('vitals.position')}</Table.Th>
              <Table.Th>{t('vitals.heartRate')}</Table.Th>
              <Table.Th>{t('vitals.bloodPressure')}</Table.Th>
              <Table.Th>{t('vitals.spo2')}</Table.Th>
              <Table.Th>{t('common.comment')}</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {report.entries.map((entry) => (
              <Table.Tr key={entry.id} style={{ cursor: 'pointer' }} onClick={() => onEdit(entry)}>
                <Table.Td>
                  {formatDateShort(entry.date, locale)} {timeOf(entry.timestamp)}
                </Table.Td>
                <Table.Td>{t(`vitals.positions.${entry.position}`)}</Table.Td>
                <Table.Td>{entry.heartRate ?? ''}</Table.Td>
                <Table.Td>{entry.systolic != null ? `${entry.systolic}/${entry.diastolic}` : ''}</Table.Td>
                <Table.Td>{entry.spo2 != null ? `${entry.spo2} %` : ''}</Table.Td>
                <Table.Td>
                  <Group gap={6} wrap="nowrap">
                    {during.has(entry.id) && (
                      <Badge size="xs" variant="light" color="red" title={t('vitals.duringReactionHint')}>
                        {t('vitals.duringReaction')}
                      </Badge>
                    )}
                    <Text size="sm" truncate>
                      {entry.comment ?? ''}
                    </Text>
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

function StandTestsTab() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  const tests = useStandTests();
  const [draft, setDraft] = useState(loadDraft);
  return (
    <Stack gap="lg">
      {draft && (
        <Alert color="yellow" title={t('standTest.draftFound', { time: `${formatDateShort(draft.date, locale)} ${timeOf(draft.startedAt)}` })}>
          <Group gap="xs" mt="xs">
            <Button size="xs" onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'guided' } })}>
              {t('standTest.draftOpen')}
            </Button>
            <Button size="xs" variant="light" onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'manual', fromDraft: true } })}>
              {t('standTest.draftSaveManual')}
            </Button>
            <Button
              size="xs"
              variant="subtle"
              color="red"
              onClick={() => {
                clearDraft();
                setDraft(null);
              }}
            >
              {t('standTest.draftDiscard')}
            </Button>
          </Group>
        </Alert>
      )}
      <Group gap="xs">
        <Button leftSection={<IconPlayerPlay size={16} />} onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'guided' } })}>
          {t('standTest.guided')}
        </Button>
        <Button variant="light" leftSection={<IconPlus size={16} />} onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'manual' } })}>
          {t('standTest.manual')}
        </Button>
      </Group>
      {!tests.data ? (
        <Skeleton h={160} radius="lg" />
      ) : tests.data.length === 0 ? (
        <Text c="dimmed">{t('standTest.listEmpty')}</Text>
      ) : (
        <Paper className="mcas-card" p="md">
          <Table.ScrollContainer minWidth={560}>
            <Table highlightOnHover verticalSpacing={8}>
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>{t('common.date')}</Table.Th>
                  <Table.Th>{t('standTest.protocol')}</Table.Th>
                  <Table.Th>{t('standTest.result')}</Table.Th>
                  <Table.Th>{t('standTest.maxIncrease')}</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {tests.data.map((item) => (
                  <Table.Tr
                    key={item.test.id}
                    style={{ cursor: 'pointer' }}
                    onClick={() => void navigate({ to: '/vitals/stand-tests/$testId', params: { testId: item.test.id } })}
                  >
                    <Table.Td>
                      {formatDateShort(item.test.date, locale)} {timeOf(item.test.startTime)}
                    </Table.Td>
                    <Table.Td>
                      <Text size="sm">{t(`standTest.protocols.${item.test.protocol}`)}</Text>
                      <Text size="xs" c="dimmed">
                        {t(`standTest.modes.${item.test.mode}`)} · {t(`standTest.statuses.${item.test.status}`)}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Group gap={6}>
                        <Badge variant="light" color={OVERALL_COLORS[item.overall] ?? 'gray'}>
                          {t(`standTest.overallShort.${item.overall}`)}
                        </Badge>
                        {item.discussWithDoctor && (
                          <Badge variant="light" color="red">
                            {t('standTest.doctor')}
                          </Badge>
                        )}
                      </Group>
                    </Table.Td>
                    <Table.Td>{item.maxHrIncrease != null ? `${formatSigned(item.maxHrIncrease, locale)} /min` : '–'}</Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Paper>
      )}
    </Stack>
  );
}
