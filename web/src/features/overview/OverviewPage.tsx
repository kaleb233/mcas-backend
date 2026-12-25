import { Alert, Badge, Button, Center, Grid, Group, Loader, Paper, SimpleGrid, Stack, Text, Title, UnstyledButton } from '@mantine/core';
import {
  IconAlertTriangle,
  IconArrowDownRight,
  IconArrowRight,
  IconArrowUpRight,
  IconCup,
  IconFlask2,
  IconInfoCircle,
  IconStethoscope,
  IconToolsKitchen2,
} from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useOverview, type EntryKind } from '../../api/hooks';
import type { ActiveChallengeDto, CatalogDto, KpiDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatNumber, keyLabel, trend, type Trend } from '../../lib/analysis';
import { formatDateShort, formatDateTime, timeOf } from '../../lib/dates';
import { ORGAN_COLORS } from '../../lib/symptoms';
import { EvidenceBadge, SevereBadge } from '../analysis/parts';

const TREND_COLORS: Record<Trend, string> = {
  better: 'var(--mantine-color-teal-7)',
  worse: 'var(--mantine-color-red-7)',
  same: 'var(--mcas-on-surface-variant)',
  neutral: 'var(--mcas-on-surface-variant)',
};

export function OverviewPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const overview = useOverview();
  const catalog = useCatalog();
  const locale = currentLocale();
  const quickAdd = (kind: EntryKind) => void navigate({ to: '/journal', search: { add: kind } });

  const actions = (
    <Group gap="xs">
      <Button variant="light" leftSection={<IconCup size={16} />} onClick={() => quickAdd('drink')}>
        {t('journal.drink')}
      </Button>
      <Button variant="light" leftSection={<IconToolsKitchen2 size={16} />} onClick={() => quickAdd('meal')}>
        {t('journal.meal')}
      </Button>
      <Button variant="light" leftSection={<IconStethoscope size={16} />} onClick={() => quickAdd('symptom')}>
        {t('journal.symptom')}
      </Button>
      <Button variant="light" leftSection={<IconAlertTriangle size={16} />} onClick={() => quickAdd('episode')}>
        {t('journal.episode')}
      </Button>
    </Group>
  );

  if (!overview.data) {
    return (
      <>
        <PageHeader title={t('overview.title')} subtitle={t('overview.subtitle')} right={actions} />
        <Center py="xl">
          <Loader />
        </Center>
      </>
    );
  }
  const data = overview.data;

  return (
    <>
      <PageHeader title={t('overview.title')} subtitle={t('overview.subtitle')} right={actions} />
      {!data.hasData && (
        <Alert color="teal" icon={<IconInfoCircle size={18} />} mb="lg">
          {t('overview.empty')}
        </Alert>
      )}
      {data.activeChallenge && <ActiveChallengeCard challenge={data.activeChallenge} catalog={catalog.data} />}
      <SimpleGrid cols={{ base: 1, xs: 2, md: 3, xl: 5 }} spacing="md" mb="lg">
        {data.kpis.map((kpi) => (
          <KpiTile key={kpi.key} kpi={kpi} spark={data.spark[kpi.key] ?? []} />
        ))}
      </SimpleGrid>
      <Grid gap="lg">
        <Grid.Col span={{ base: 12, md: 7 }}>
          <Paper className="mcas-card" p="md" h="100%">
            <Group justify="space-between" mb="xs">
              <Title order={4}>{t('overview.hints')}</Title>
              <Button variant="subtle" size="xs" rightSection={<IconArrowRight size={14} />} onClick={() => void navigate({ to: '/analysis' })}>
                {t('overview.toAnalysis')}
              </Button>
            </Group>
            {data.hintsFrom && data.hintsTo && (
              <Text size="xs" c="dimmed" mb="sm">
                {t('overview.hintsRange', {
                  from: formatDateShort(data.hintsFrom, locale),
                  to: formatDateShort(data.hintsTo, locale),
                  tested: data.hintsTested,
                })}
              </Text>
            )}
            {data.hints.length === 0 ? (
              <Text size="sm" c="dimmed">
                {t('overview.noHints')}
              </Text>
            ) : (
              <Stack gap={6}>
                {data.hints.map((hint) => (
                  <UnstyledButton
                    key={hint.key}
                    className="mcas-timeline-item"
                    p="xs"
                    onClick={() => void navigate({ to: '/analysis', search: { tab: 'triggers', key: hint.key } })}
                  >
                    <Group justify="space-between" wrap="nowrap">
                      <Stack gap={0}>
                        <Text fw={600}>{keyLabel(hint.key, catalog.data, t)}</Text>
                        <Text size="sm" c="dimmed">
                          {t('analysis.counts', { observed: hint.observed, n: hint.n })} ·{' '}
                          {t('analysis.expected', { value: formatNumber(hint.expected, locale) })}
                        </Text>
                      </Stack>
                      <Group gap={6} wrap="nowrap">
                        {hint.severe && <SevereBadge />}
                        <EvidenceBadge category={hint.category} />
                      </Group>
                    </Group>
                  </UnstyledButton>
                ))}
                <Text size="xs" c="dimmed" mt={4}>
                  {t('analysis.disclaimer')}
                </Text>
              </Stack>
            )}
          </Paper>
        </Grid.Col>
        <Grid.Col span={{ base: 12, md: 5 }}>
          <Paper className="mcas-card" p="md" h="100%">
            <Group justify="space-between" mb="sm">
              <Title order={4}>{t('overview.recent')}</Title>
              <Button variant="subtle" size="xs" rightSection={<IconArrowRight size={14} />} onClick={() => void navigate({ to: '/reactions' })}>
                {t('overview.toReactions')}
              </Button>
            </Group>
            {data.recentReactions.length === 0 ? (
              <Text size="sm" c="dimmed">
                {t('overview.noRecent')}
              </Text>
            ) : (
              <Stack gap="xs">
                {data.recentReactions.map((reaction) => (
                  <Group key={reaction.start} justify="space-between" wrap="nowrap" align="flex-start">
                    <Stack gap={2}>
                      <Text size="sm" fw={600}>
                        {formatDateShort(reaction.date, locale)} · {timeOf(reaction.start)}
                      </Text>
                      <Group gap={4}>
                        {reaction.organSystems.map((organ) => (
                          <Badge key={organ} size="xs" color={ORGAN_COLORS[organ] ?? 'gray'} variant="light">
                            {t(`organ.${organ}`)}
                          </Badge>
                        ))}
                        {reaction.approximate && (
                          <Badge size="xs" variant="outline" color="gray">
                            {t('reaction.approxTime')}
                          </Badge>
                        )}
                      </Group>
                    </Stack>
                    {reaction.grade !== null ? (
                      <Badge color={reaction.grade >= 3 ? 'red' : 'orange'} variant="light" style={{ flexShrink: 0 }}>
                        {t(`reaction.grades.${reaction.grade}`)}
                      </Badge>
                    ) : (
                      <Text size="xs" c="dimmed" style={{ flexShrink: 0 }}>
                        {t('overview.events', { count: reaction.events })}
                      </Text>
                    )}
                  </Group>
                ))}
              </Stack>
            )}
          </Paper>
        </Grid.Col>
      </Grid>
    </>
  );
}

function KpiTile({ kpi, spark }: { kpi: KpiDto; spark: (number | null)[] }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const digits = kpi.key === 'fluid' || kpi.aggregate === 'sum' ? 0 : 1;
  const unit = kpi.key === 'fluid' ? ' ml' : '';
  const format = (value: number | null) => (value === null ? '–' : `${formatNumber(value, locale, digits)}${unit}`);
  const direction = trend(kpi.key, kpi.last7, kpi.previous7);
  const arrow: Record<Trend, ReactNode> = {
    better: kpi.last7 !== null && kpi.previous7 !== null && kpi.last7 > kpi.previous7 ? <IconArrowUpRight size={14} /> : <IconArrowDownRight size={14} />,
    worse: kpi.last7 !== null && kpi.previous7 !== null && kpi.last7 > kpi.previous7 ? <IconArrowUpRight size={14} /> : <IconArrowDownRight size={14} />,
    same: <IconArrowRight size={14} />,
    neutral: null,
  };
  return (
    <Paper className="mcas-card" p="md">
      <Text size="sm" c="dimmed">
        {t(`overview.kpis.${kpi.key}`)}
      </Text>
      <Text fw={650} fz={28} lh={1.2}>
        {format(kpi.last7)}
      </Text>
      <Group gap={4} c={TREND_COLORS[direction]} mih={20}>
        {arrow[direction]}
        <Text size="xs" c="inherit">
          {kpi.previous7 === null && kpi.last7 !== null ? t('overview.noPrevious') : t('overview.previous', { value: format(kpi.previous7) })}
        </Text>
      </Group>
      <Sparkline values={spark} bars={kpi.key === 'reactions'} label={t('overview.sparkHint')} />
      <Text size="xs" c="dimmed">
        {t('overview.last30', { value: format(kpi.last30) })}
      </Text>
    </Paper>
  );
}

/** 30 days: the earlier days in the de-emphasis tone, the last 7 in the accent. */
function Sparkline({ values, bars, label }: { values: (number | null)[]; bars: boolean; label: string }) {
  const width = 160;
  const height = 34;
  const present = values.filter((v): v is number => v !== null);
  if (present.length === 0) return <div style={{ height }} />;
  const min = bars ? 0 : Math.min(...present);
  const max = Math.max(...present);
  const span = max - min || 1;
  const step = width / Math.max(values.length - 1, 1);
  const y = (value: number) => height - 3 - ((value - min) / span) * (height - 6);
  const recentFrom = values.length - 7;
  const muted = 'var(--mcas-outline-variant)';
  const accent = 'var(--mantine-primary-color-filled)';

  if (bars) {
    const barWidth = Math.max(2, width / values.length - 2);
    return (
      <svg width={width} height={height} role="img" aria-label={label} style={{ display: 'block', margin: '6px 0 2px' }}>
        {values.map((value, i) =>
          value === null || value === 0 ? null : (
            <rect
              key={i}
              x={i * (width / values.length)}
              y={y(value)}
              width={barWidth}
              height={height - 3 - y(value)}
              rx={1.5}
              fill={i >= recentFrom ? accent : muted}
            />
          ),
        )}
      </svg>
    );
  }

  // Gaps are bridged: a sparkline shows the direction, the exact days are in the trends.
  const points = (from: number, to: number) =>
    values
      .map((value, i) => (value === null || i < from || i > to ? null : `${i * step},${y(value)}`))
      .filter((point): point is string => point !== null)
      .join(' ');
  const segments = [
    { points: points(0, recentFrom), recent: false },
    { points: points(recentFrom - 1, values.length - 1), recent: true },
  ];

  return (
    <svg width={width} height={height} role="img" aria-label={label} style={{ display: 'block', margin: '6px 0 2px' }}>
      {segments.map((segment, i) => (
        <polyline
          key={i}
          points={segment.points}
          fill="none"
          stroke={segment.recent ? accent : muted}
          strokeWidth={2}
          strokeLinejoin="round"
          strokeLinecap="round"
        />
      ))}
    </svg>
  );
}

function ActiveChallengeCard({ challenge, catalog }: { challenge: ActiveChallengeDto; catalog: CatalogDto | undefined }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  const food = catalog?.foods.find((item) => item.id === challenge.foodItemId);
  return (
    <Paper className="mcas-card" p="md" mb="lg">
      <Group justify="space-between" wrap="wrap" gap="sm">
        <Group gap="sm" wrap="nowrap">
          <IconFlask2 size={28} color="var(--mantine-primary-color-filled)" />
          <Stack gap={2}>
            <Group gap={8}>
              <Title order={4}>{t('challenges.card.title')}</Title>
              <Text fw={600}>{food?.name ?? '?'}</Text>
              <Badge variant="outline" color="gray" tt="none">
                {t(`challenges.stages.${challenge.stage}`)}
              </Badge>
            </Group>
            <Text size="sm" c="dimmed">
              {challenge.nextStepDate && challenge.nextStepAmount
                ? t('challenges.nextStep', { date: formatDateShort(challenge.nextStepDate, locale), amount: challenge.nextStepAmount })
                : challenge.observationEnd
                  ? t('challenges.observationUntil', { date: formatDateTime(challenge.observationEnd, locale) })
                  : ''}
            </Text>
          </Stack>
        </Group>
        <Group gap="xs">
          {challenge.abortRecommended && (
            <Badge color="red" variant="filled" leftSection={<IconAlertTriangle size={12} />}>
              {t('challenges.card.abort')}
            </Badge>
          )}
          {challenge.safetyRequired && (
            <Badge color="red" variant="outline" leftSection={<IconStethoscope size={12} />}>
              {t('challenges.card.safety')}
            </Badge>
          )}
          {challenge.confounders > 0 && (
            <Badge color="orange" variant="light">
              {t('challenges.card.confounders', { count: challenge.confounders })}
            </Badge>
          )}
          <Button
            variant="light"
            size="xs"
            rightSection={<IconArrowRight size={14} />}
            onClick={() => void navigate({ to: '/challenges/$challengeId', params: { challengeId: challenge.id } })}
          >
            {t('challenges.open')}
          </Button>
        </Group>
      </Group>
    </Paper>
  );
}
