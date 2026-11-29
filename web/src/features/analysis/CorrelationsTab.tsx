import { Alert, Badge, Center, Grid, Group, Loader, Paper, Stack, Table, Text, Title, Tooltip, useComputedColorScheme } from '@mantine/core';
import { IconInfoCircle } from '@tabler/icons-react';
import { useTranslation } from 'react-i18next';
import { useCorrelations, type AnalysisQuery } from '../../api/hooks';
import type { CorrelationDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import { currentLocale } from '../../i18n';
import { formatNumber } from '../../lib/analysis';

/** Diverging pair blue ↔ red with a neutral grey midpoint (light / dark steps). */
const DIVERGING = {
  light: { negative: '#ec4647', neutral: '#efefef', positive: '#2370cd' },
  dark: { negative: '#eb6263', neutral: '#383838', positive: '#338ced' },
};

const excludesZero = (pair: CorrelationDto) => pair.low > 0 || pair.high < 0;

export function CorrelationsTab({ query }: { query: AnalysisQuery }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const dark = useComputedColorScheme('light') === 'dark';
  const report = useCorrelations(query);

  if (!report.data) {
    return (
      <Center py="xl">
        <Loader size="sm" />
      </Center>
    );
  }
  const data = report.data;
  if (data.pairs.length === 0) {
    return (
      <Alert color="gray" icon={<IconInfoCircle size={18} />}>
        {t('analysis.correlations.none')}
      </Alert>
    );
  }

  const name = (key: string) => {
    const label = t(`analysis.correlations.series.${key}`, { defaultValue: key });
    // Resting values come from one body position; say which.
    return (key === 'restingHr' || key === 'systolic') && data.vitalsPosition ? `${label} (${t(`vitals.positionsInline.${data.vitalsPosition}`)})` : label;
  };
  const series = data.series;
  const lag0 = data.pairs.filter((pair) => pair.lag === 0);
  const byPair = new Map<string, CorrelationDto>();
  for (const pair of lag0) {
    byPair.set(`${pair.x}|${pair.y}`, pair);
    byPair.set(`${pair.y}|${pair.x}`, pair);
  }
  const maxAbs = Math.max(0.3, ...lag0.map((pair) => Math.abs(pair.rho)));
  const limit = Math.ceil(maxAbs * 10) / 10;
  const colors = dark ? DIVERGING.dark : DIVERGING.light;

  const cells: [number, number, number, string][] = [];
  series.forEach((x, i) =>
    series.forEach((y, j) => {
      if (i === j) return;
      const pair = byPair.get(`${x}|${y}`);
      if (pair) cells.push([i, j, pair.rho, `${pair.x}|${pair.y}`]);
    }),
  );

  const option: ChartOption = {
    grid: { left: 130, right: 16, top: 8, bottom: 110 },
    tooltip: {
      formatter: (params: { value: [number, number, number, string] }) => {
        const pair = byPair.get(params.value[3]);
        if (!pair) return '';
        return `${name(pair.x)} × ${name(pair.y)}<br/>ρ = ${formatNumber(pair.rho, locale, 2)} (${formatNumber(pair.low, locale, 2)} … ${formatNumber(
          pair.high,
          locale,
          2,
        )})<br/>${t('analysis.correlations.pairs', { n: pair.n })}${pair.robust ? ` · ${t('analysis.correlations.robust')}` : ''}`;
      },
    },
    xAxis: {
      type: 'category',
      data: series.map(name),
      axisLabel: { rotate: 40, fontSize: 11 },
      splitArea: { show: false },
      axisTick: { show: false },
    },
    yAxis: { type: 'category', data: series.map(name), axisLabel: { fontSize: 11 }, axisTick: { show: false }, inverse: true },
    visualMap: {
      dimension: 2,
      min: -limit,
      max: limit,
      calculable: false,
      orient: 'horizontal',
      left: 'center',
      bottom: 0,
      itemHeight: 140,
      itemWidth: 10,
      text: [formatNumber(limit, locale), formatNumber(-limit, locale)],
      inRange: { color: [colors.negative, colors.neutral, colors.positive] },
      textStyle: { fontSize: 11 },
    },
    series: [
      {
        type: 'heatmap',
        data: cells,
        itemStyle: { borderColor: dark ? '#202423' : '#ffffff', borderWidth: 2, borderRadius: 4 },
        label: {
          show: true,
          fontSize: 10,
          formatter: (params: { value: [number, number, number, string] }) => {
            const pair = byPair.get(params.value[3]);
            return pair && excludesZero(pair) ? formatNumber(pair.rho, locale, 2) : '';
          },
          color: dark ? '#ffffff' : '#191919',
        },
        emphasis: { itemStyle: { borderColor: dark ? '#ffffff' : '#191919', borderWidth: 1 } },
      },
    ],
  };

  const strongest = [...data.pairs]
    .filter(excludesZero)
    .sort((a, b) => Math.abs(b.rho) - Math.abs(a.rho))
    .slice(0, 12);

  return (
    <Stack gap="lg" style={{ opacity: report.isFetching ? 0.6 : 1 }}>
      <Text size="sm" c="dimmed">
        {t('analysis.correlations.direction')}
      </Text>
      <Grid gap="lg">
        <Grid.Col span={{ base: 12, lg: 7 }}>
          <Paper className="mcas-card" p="md">
            <Title order={5}>{t('analysis.correlations.matrix')}</Title>
            <Text size="xs" c="dimmed" mb="xs">
              {t('analysis.correlations.matrixHint')}
            </Text>
            <EChart option={option} height={Math.max(360, series.length * 34 + 130)} />
          </Paper>
        </Grid.Col>
        <Grid.Col span={{ base: 12, lg: 5 }}>
          <Paper className="mcas-card" p="md">
            <Title order={5} mb="xs">
              {t('analysis.correlations.strongest')}
            </Title>
            {strongest.length === 0 ? (
              <Text size="sm" c="dimmed">
                {t('analysis.correlations.none')}
              </Text>
            ) : (
              <Table verticalSpacing={6}>
                <Table.Tbody>
                  {strongest.map((pair) => (
                    <Table.Tr key={`${pair.x}|${pair.y}|${pair.lag}`}>
                      <Table.Td>
                        <Text size="sm" fw={600}>
                          {pair.lag === 0 ? `${name(pair.x)} ↔ ${name(pair.y)}` : `${name(pair.x)} → ${name(pair.y)}`}
                        </Text>
                        <Group gap={4}>
                          <Badge size="xs" variant="outline" color="gray" tt="none">
                            {pair.lag === 0 ? t('analysis.correlations.lag0') : t('analysis.correlations.lag1')}
                          </Badge>
                          {pair.robust && (
                            <Tooltip label={t('analysis.correlations.robustHint', { count: data.pairs.length })} withArrow>
                              <Badge size="xs" variant="light" color="teal">
                                {t('analysis.correlations.robust')}
                              </Badge>
                            </Tooltip>
                          )}
                        </Group>
                      </Table.Td>
                      <Table.Td w={150} style={{ fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>
                        <Text size="sm" fw={600}>
                          ρ = {formatNumber(pair.rho, locale, 2)}
                        </Text>
                        <Text size="xs" c="dimmed">
                          {formatNumber(pair.low, locale, 2)} … {formatNumber(pair.high, locale, 2)}
                        </Text>
                        <Text size="xs" c="dimmed">
                          {t('analysis.correlations.pairs', { n: pair.n })}
                        </Text>
                      </Table.Td>
                    </Table.Tr>
                  ))}
                </Table.Tbody>
              </Table>
            )}
          </Paper>
        </Grid.Col>
      </Grid>
    </Stack>
  );
}
