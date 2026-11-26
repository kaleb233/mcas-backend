import {
  Accordion,
  Alert,
  Badge,
  Button,
  Center,
  Drawer,
  Group,
  List,
  Loader,
  Paper,
  SimpleGrid,
  Stack,
  Table,
  Text,
  Title,
  UnstyledButton,
} from '@mantine/core';
import { IconFlask2, IconInfoCircle, IconPill, IconStethoscope, IconUsers } from '@tabler/icons-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useTriggerDetail, useTriggerReport, type AnalysisQuery } from '../../api/hooks';
import type { CatalogDto, TriggerCandidateDto, TriggerReportDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatMinutes, formatNumber, formatPercent, keyLabel } from '../../lib/analysis';
import { formatDateShort, timeOf } from '../../lib/dates';
import { ORGAN_COLORS } from '../../lib/symptoms';
import { EvidenceBadge, LatencyBars, RatioScale, SevereBadge } from './parts';

const SIGNAL = new Set(['SUSPICIOUS', 'WATCH']);
const COLLAPSED_ROWS = 12;

export function TriggerTab({
  query,
  selected,
  onSelect,
}: {
  query: AnalysisQuery;
  selected: string | null;
  onSelect: (key: string | null) => void;
}) {
  const { t } = useTranslation();
  const report = useTriggerReport(query);
  const catalog = useCatalog();

  if (!report.data) {
    return (
      <Center py="xl">
        <Group gap="sm">
          <Loader size="sm" />
          <Text c="dimmed">{t('analysis.loading')}</Text>
        </Group>
      </Center>
    );
  }
  const data = report.data;
  const signal = data.candidates.filter((c) => SIGNAL.has(c.category));
  // Safety first: anything followed by a severe reaction stays visible in the collapsed list.
  const rest = data.candidates.filter((c) => !SIGNAL.has(c.category)).sort((a, b) => Number(b.severe) - Number(a.severe));

  return (
    <Stack gap="lg" style={{ opacity: report.isFetching ? 0.6 : 1, transition: 'opacity 150ms' }}>
      <ReportSummary report={data} catalog={catalog.data} />
      {data.reactions === 0 ? (
        <Alert color="gray" icon={<IconInfoCircle size={18} />}>
          {t('analysis.noReactions')}
        </Alert>
      ) : (
        <>
          {signal.length > 0 && (
            <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="lg">
              {signal.map((candidate) => (
                <CandidateCard
                  key={candidate.key}
                  candidate={candidate}
                  catalog={catalog.data}
                  onOpen={() => onSelect(candidate.key)}
                />
              ))}
            </SimpleGrid>
          )}
          <CandidateTable candidates={rest} catalog={catalog.data} onOpen={onSelect} />
        </>
      )}
      <OccurrenceDrawer query={query} candidateKey={selected} catalog={catalog.data} onClose={() => onSelect(null)} />
    </Stack>
  );
}

function ReportSummary({ report, catalog }: { report: TriggerReportDto; catalog?: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const medications = new Map(catalog?.medications.map((m) => [m.id, m.name]) ?? []);
  return (
    <Paper className="mcas-card" p="md">
      <Stack gap={6}>
        <Text fw={600}>
          {t('analysis.summary', { reactions: report.reactions, days: report.observedDays, tested: report.tested })}
        </Text>
        <Text size="sm" c="dimmed">
          {report.threshold !== null
            ? t('analysis.threshold', { threshold: formatNumber(report.threshold, locale, 2) })
            : t('analysis.noTest')}{' '}
          {t('analysis.chance', { value: formatNumber(report.chanceWatch, locale), tested: report.tested })}
        </Text>
        {report.approximateReactions > 0 && (
          <Text size="sm" c="dimmed">
            {t('analysis.approximate', { count: report.approximateReactions })}
          </Text>
        )}
        <Text size="sm" fw={500}>
          {t('analysis.disclaimer')}
        </Text>
        <Accordion variant="unstyled" chevronPosition="left" styles={{ control: { paddingLeft: 0 }, content: { paddingLeft: 0 } }}>
          <Accordion.Item value="method">
            <Accordion.Control>
              <Text size="sm" fw={500}>
                {t('analysis.method')}
              </Text>
            </Accordion.Control>
            <Accordion.Panel>
              <Stack gap="xs">
                {(t('analysis.methodText', { returnObjects: true }) as string[]).map((paragraph) => (
                  <Text key={paragraph} size="sm" c="dimmed">
                    {paragraph}
                  </Text>
                ))}
                <Text size="sm" fw={500}>
                  {t('analysis.blocks')}
                </Text>
                <Group gap={6}>
                  {report.blocks.map((block) => (
                    <Badge key={block.from} variant="outline" color="gray" tt="none" fw={500}>
                      {formatDateShort(block.from, locale)} – {formatDateShort(block.to, locale)} ·{' '}
                      {t(`analysis.blockReasons.${block.reason}`, { name: block.refId ? (medications.get(block.refId) ?? '?') : '' })}
                    </Badge>
                  ))}
                </Group>
              </Stack>
            </Accordion.Panel>
          </Accordion.Item>
        </Accordion>
      </Stack>
    </Paper>
  );
}

function CandidateCard({ candidate, catalog, onOpen }: { candidate: TriggerCandidateDto; catalog?: CatalogDto; onOpen: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const label = keyLabel(candidate.key, catalog, t);
  const names = (keys: { key: string }[]) => keys.map((item) => keyLabel(item.key, catalog, t)).join(', ');
  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="sm">
        <Group justify="space-between" wrap="nowrap" align="flex-start">
          <Stack gap={2}>
            <Group gap={8}>
              <Title order={4}>{label}</Title>
              <Badge size="xs" variant="outline" color="gray">
                {t(`analysis.kinds.${candidate.kind}`)}
              </Badge>
            </Group>
            <Text size="sm">
              <Text span fw={700}>
                {t('analysis.counts', { observed: candidate.observed, n: candidate.n })}
              </Text>{' '}
              · {t('analysis.expected', { value: formatNumber(candidate.expected, locale) })}
            </Text>
          </Stack>
          <EvidenceBadge category={candidate.category} />
        </Group>
        <Group gap="md" wrap="wrap">
          <RatioScale ratio={candidate.ratio} low={candidate.ratioLow} high={candidate.ratioHigh} category={candidate.category} />
          {candidate.ratio !== null && (
            <Text size="sm" style={{ fontVariantNumeric: 'tabular-nums' }}>
              {t('analysis.ratio', { value: formatNumber(candidate.ratio, locale) })}{' '}
              <Text span c="dimmed" size="sm">
                ({t('analysis.ratioRange', { low: formatNumber(candidate.ratioLow, locale), high: formatNumber(candidate.ratioHigh, locale) })})
              </Text>
            </Text>
          )}
          {candidate.medianLatencyMin !== null && (
            <Text size="sm" c="dimmed">
              {t('analysis.typically', { value: formatMinutes(candidate.medianLatencyMin) })}
            </Text>
          )}
        </Group>
        <LatencyBars bins={candidate.latency} />
        <Stack gap={4}>
          {candidate.sameMeal.length > 0 && (
            <Text size="sm">
              <IconUsers size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
              {t('analysis.sameMeal', { names: names(candidate.sameMeal) })}
            </Text>
          )}
          {candidate.before.length > 0 && (
            <Text size="sm">
              <IconUsers size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
              {t('analysis.before', { share: formatPercent(candidate.before[0].share, locale), names: names(candidate.before) })}
            </Text>
          )}
          {candidate.without && (
            <Text size="sm">
              {t('analysis.without', {
                name: keyLabel(candidate.without.key, catalog, t),
                observed: candidate.without.observed,
                n: candidate.without.n,
                expected: formatNumber(candidate.without.expected, locale),
              })}
            </Text>
          )}
          {candidate.masked > 0 && (
            <Text size="sm" c="dimmed">
              <IconPill size={14} style={{ verticalAlign: -2, marginRight: 6 }} />
              {t('analysis.masked', { count: candidate.masked })}
            </Text>
          )}
        </Stack>
        {candidate.severe ? (
          <Alert color="red" variant="light" icon={<IconStethoscope size={18} />} p="xs">
            <Text size="sm">{t('analysis.severe')}</Text>
          </Alert>
        ) : (
          <Group gap={6}>
            <IconFlask2 size={16} />
            <Text size="sm">{t('analysis.testHint')}</Text>
          </Group>
        )}
        <Group justify="flex-end">
          <Button variant="light" size="xs" onClick={onOpen}>
            {t('analysis.occurrences')}
          </Button>
        </Group>
      </Stack>
    </Paper>
  );
}

function CandidateTable({
  candidates,
  catalog,
  onOpen,
}: {
  candidates: TriggerCandidateDto[];
  catalog?: CatalogDto;
  onOpen: (key: string) => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const [expanded, setExpanded] = useState(false);
  if (candidates.length === 0) return null;
  const shown = expanded ? candidates : candidates.slice(0, COLLAPSED_ROWS);
  return (
    <Paper className="mcas-card" p="md">
      <Table.ScrollContainer minWidth={720}>
        <Table highlightOnHover verticalSpacing={6}>
          <Table.Tbody>
            {shown.map((candidate) => (
              <Table.Tr key={candidate.key} style={{ cursor: 'pointer' }} onClick={() => onOpen(candidate.key)}>
                <Table.Td w={200}>
                  <UnstyledButton fw={600}>{keyLabel(candidate.key, catalog, t)}</UnstyledButton>
                  <Text size="xs" c="dimmed">
                    {t(`analysis.kinds.${candidate.kind}`)}
                  </Text>
                </Table.Td>
                <Table.Td w={150}>
                  <Stack gap={4} align="flex-start">
                    <EvidenceBadge category={candidate.category} size="xs" />
                    {candidate.severe && <SevereBadge />}
                  </Stack>
                </Table.Td>
                <Table.Td>
                  {candidate.category === 'NO_SIGNAL' ? (
                    <Text size="sm">
                      {t('analysis.noSignal', { n: candidate.n, risk: formatPercent(candidate.excessRiskUpper, locale) })}
                    </Text>
                  ) : (
                    <Text size="sm" c="dimmed">
                      {t(`analysis.categoryHints.${candidate.category}`)}
                      {candidate.notAssessable > 0 && ` · ${t('analysis.notAssessableCount', { count: candidate.notAssessable })}`}
                    </Text>
                  )}
                </Table.Td>
                <Table.Td w={140} style={{ fontVariantNumeric: 'tabular-nums' }}>
                  <Text size="sm">{t('analysis.counts', { observed: candidate.observed, n: candidate.n })}</Text>
                  <Text size="xs" c="dimmed">
                    {t('analysis.expected', { value: formatNumber(candidate.expected, locale) })}
                  </Text>
                </Table.Td>
                <Table.Td w={180}>
                  <RatioScale ratio={candidate.ratio} low={candidate.ratioLow} high={candidate.ratioHigh} category={candidate.category} width={160} />
                </Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      </Table.ScrollContainer>
      {candidates.length > COLLAPSED_ROWS && (
        <Group justify="center" mt="sm">
          <Button variant="subtle" size="xs" onClick={() => setExpanded((value) => !value)}>
            {expanded ? t('analysis.showLess') : t('analysis.showAll', { count: candidates.length })}
          </Button>
        </Group>
      )}
    </Paper>
  );
}

function OccurrenceDrawer({
  query,
  candidateKey,
  catalog,
  onClose,
}: {
  query: AnalysisQuery;
  candidateKey: string | null;
  catalog?: CatalogDto;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const detail = useTriggerDetail(candidateKey, query);
  const [lastKey, setLastKey] = useState(candidateKey);
  if (candidateKey !== null && candidateKey !== lastKey) setLastKey(candidateKey);
  const shownKey = candidateKey ?? lastKey;
  const foods = new Map(catalog?.foods.map((food) => [food.id, food.name]) ?? []);
  const data = detail.data?.candidate.key === shownKey ? detail.data : undefined;

  return (
    <Drawer
      opened={candidateKey !== null}
      onClose={onClose}
      position="right"
      size="xl"
      title={
        <Group gap="sm">
          <Text fw={700}>{shownKey ? keyLabel(shownKey, catalog, t) : ''}</Text>
          {data && <EvidenceBadge category={data.candidate.category} size="xs" />}
        </Group>
      }
    >
      {!data ? (
        <Center py="xl">
          <Loader size="sm" />
        </Center>
      ) : (
        <Stack gap="md">
          <Text size="sm" c="dimmed">
            {t('analysis.occurrencesHint')} ({t(`analysis.windows.${data.window}`)})
          </Text>
          <Table verticalSpacing={6} striped>
            <Table.Tbody>
              {data.occurrences.map((occurrence) => (
                <Table.Tr key={`${occurrence.time}-${occurrence.mealId ?? occurrence.dayTagId}`}>
                  <Table.Td w={120} style={{ fontVariantNumeric: 'tabular-nums' }}>
                    <Text size="sm" fw={500}>
                      {formatDateShort(occurrence.date, locale)}
                    </Text>
                    <Text size="xs" c="dimmed">
                      {timeOf(occurrence.time)}
                    </Text>
                  </Table.Td>
                  <Table.Td>
                    {occurrence.foodIds.length > 0 && (
                      <Text size="sm">{occurrence.foodIds.map((id) => foods.get(id) ?? '?').join(', ')}</Text>
                    )}
                    <Group gap={4} mt={2}>
                      <Badge size="xs" variant={occurrence.status === 'COUNTED' ? 'light' : 'outline'} color="gray">
                        {t(`analysis.statuses.${occurrence.status}`)}
                      </Badge>
                      {occurrence.recent && occurrence.status === 'COUNTED' && (
                        <Badge size="xs" variant="outline" color="gray">
                          {t('analysis.recent')}
                        </Badge>
                      )}
                      {occurrence.expected !== null && (
                        <Text size="xs" c="dimmed">
                          {t('analysis.comparison', { value: formatPercent(occurrence.expected, locale) })}
                        </Text>
                      )}
                    </Group>
                  </Table.Td>
                  <Table.Td w={220}>
                    {occurrence.reactionStart !== null ? (
                      <Stack gap={2}>
                        <Text size="sm" fw={600}>
                          {t('analysis.reactionAfter', { delay: formatMinutes(occurrence.delayMin) })}
                        </Text>
                        <Group gap={4}>
                          {occurrence.grade !== null && (
                            <Badge size="xs" color={occurrence.grade >= 3 ? 'red' : 'orange'} variant="light">
                              {t(`reaction.grades.${occurrence.grade}`)}
                            </Badge>
                          )}
                          {occurrence.organSystems.map((organ) => (
                            <Badge key={organ} size="xs" color={ORGAN_COLORS[organ] ?? 'gray'} variant="light">
                              {t(`organ.${organ}`)}
                            </Badge>
                          ))}
                          {occurrence.approximate && (
                            <Badge size="xs" variant="outline" color="gray">
                              {t('reaction.approxTime')}
                            </Badge>
                          )}
                        </Group>
                      </Stack>
                    ) : (
                      <Text size="sm" c="dimmed">
                        {t('analysis.noReaction')}
                      </Text>
                    )}
                  </Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
          <List size="xs" c="dimmed" spacing={2}>
            <List.Item>{t(`analysis.categoryHints.${data.candidate.category}`)}</List.Item>
          </List>
        </Stack>
      )}
    </Drawer>
  );
}
