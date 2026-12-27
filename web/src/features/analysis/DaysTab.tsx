import { Alert, Badge, Center, Group, Loader, Paper, SegmentedControl, Stack, Table, Text } from '@mantine/core';
import { IconInfoCircle } from '@tabler/icons-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useDayAnalysis, type AnalysisQuery } from '../../api/hooks';
import type { DayFeatureDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatNumber, formatPercent, keyLabel } from '../../lib/analysis';
import { EvidenceBadge, RatioScale, SevereBadge } from './parts';

const SIGNAL = new Set(['SUSPICIOUS', 'WATCH']);

export function DaysTab({ query }: { query: AnalysisQuery }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const [outcome, setOutcome] = useState<'reaction' | 'energy'>('reaction');
  const report = useDayAnalysis(query, outcome);
  const catalog = useCatalog();
  const [showAll, setShowAll] = useState(false);

  const label = (feature: DayFeatureDto) =>
    ['FOOD', 'TAG', 'PREPARATION'].includes(feature.kind)
      ? keyLabel(feature.key, catalog.data, t)
      : t(`analysis.days.features.${feature.kind}`);

  const data = report.data;
  const assessed = data?.features.filter((f) => f.category !== 'TOO_LITTLE_DATA') ?? [];
  const shown = showAll ? assessed : assessed.filter((f) => SIGNAL.has(f.category) || f.z >= 1).slice(0, 15);

  return (
    <Stack gap="lg">
      <Paper className="mcas-card" p="md">
        <Stack gap={8}>
          <Group gap="md">
            <Text size="sm" fw={500}>
              {t('analysis.days.outcome')}
            </Text>
            <SegmentedControl
              size="xs"
              value={outcome}
              onChange={(value) => setOutcome(value as 'reaction' | 'energy')}
              data={[
                { value: 'reaction', label: t('analysis.days.outcomeReaction') },
                { value: 'energy', label: t('analysis.days.outcomeEnergy') },
              ]}
            />
          </Group>
          {data && (
            <>
              <Text fw={600}>{t('analysis.days.summary', { bad: data.badDays, days: data.days, tested: data.tested })}</Text>
              <Text size="sm" c="dimmed">
                {data.threshold !== null
                  ? t('analysis.threshold', { threshold: formatNumber(data.threshold, locale, 2) })
                  : t('analysis.noTest')}{' '}
                {t('analysis.chance', { value: formatNumber(data.chanceWatch, locale), tested: data.tested })}
              </Text>
              <Text size="sm" c="dimmed">
                {t('analysis.days.hint')}
              </Text>
            </>
          )}
        </Stack>
      </Paper>
      {!data ? (
        <Center py="xl">
          <Group gap="sm">
            <Loader size="sm" />
            <Text c="dimmed">{t('analysis.loading')}</Text>
          </Group>
        </Center>
      ) : data.badDays === 0 ? (
        <Alert color="gray" icon={<IconInfoCircle size={18} />}>
          {t('analysis.noReactions')}
        </Alert>
      ) : (
        <Paper className="mcas-card" p="md" style={{ opacity: report.isFetching ? 0.6 : 1 }}>
          <Table.ScrollContainer minWidth={760}>
            <Table verticalSpacing={8} highlightOnHover>
              <Table.Tbody>
                {shown.map((feature) => (
                  <Table.Tr key={`${feature.key}@${feature.lag}`}>
                    <Table.Td w={220}>
                      <Text fw={600} size="sm">
                        {label(feature)}
                      </Text>
                      <Group gap={4}>
                        <Badge size="xs" variant="outline" color="gray" tt="none">
                          {t(`analysis.days.lags.${feature.lag}`)}
                        </Badge>
                      </Group>
                    </Table.Td>
                    <Table.Td w={150}>
                      <Stack gap={4} align="flex-start">
                        <EvidenceBadge category={feature.category} size="xs" />
                        {feature.severe && <SevereBadge />}
                      </Stack>
                    </Table.Td>
                    <Table.Td>
                      {feature.category === 'NO_SIGNAL' && feature.z < 1 ? (
                        <Text size="sm" c="dimmed">
                          {t('analysis.noSignal', { n: feature.n, risk: formatPercent(feature.excessRiskUpper, locale) })}
                        </Text>
                      ) : (
                        <Text size="sm">
                          {t('analysis.days.counts', {
                            observed: feature.observed,
                            n: feature.n,
                            rate: formatPercent(feature.n > 0 ? feature.observed / feature.n : null, locale),
                            expected: formatPercent(feature.n > 0 ? feature.expected / feature.n : null, locale),
                          })}
                        </Text>
                      )}
                    </Table.Td>
                    <Table.Td w={180}>
                      <RatioScale ratio={feature.ratio} low={feature.ratioLow} high={feature.ratioHigh} category={feature.category} width={160} />
                    </Table.Td>
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
          {assessed.length > shown.length || showAll ? (
            <Group justify="center" mt="sm">
              <Text
                size="sm"
                c="var(--mantine-primary-color-filled)"
                style={{ cursor: 'pointer' }}
                onClick={() => setShowAll((value) => !value)}
              >
                {showAll ? t('analysis.showLess') : t('analysis.showAll', { count: assessed.length })}
              </Text>
            </Group>
          ) : null}
        </Paper>
      )}
    </Stack>
  );
}
