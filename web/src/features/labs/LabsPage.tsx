import {
  ActionIcon,
  Alert,
  Anchor,
  Badge,
  Button,
  Grid,
  Group,
  Paper,
  SegmentedControl,
  Skeleton,
  Stack,
  Table,
  Tabs,
  Text,
  TextInput,
  Title,
  UnstyledButton,
} from '@mantine/core';
import { IconArrowDown, IconArrowUp, IconEdit, IconPaperclip, IconPlus, IconSearch } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAttachments, useCatalog, useLabReport, useLabResults } from '../../api/hooks';
import type { AttachmentDto, LabResultDto, LabTestDto, LabTestReportDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { contentUrl, displayName } from '../../lib/attachments';
import { formatDateShort, timeOf } from '../../lib/dates';
import {
  CATEGORY_COLORS,
  CONTEXT_COLORS,
  flagOf,
  formatLabValue,
  formatReference,
  LAB_CATEGORIES,
  labTestName,
  newestFirst,
} from '../../lib/labs';
import { useModalItem } from '../../lib/useModalItem';
import type { LabsSearch, LabsTab } from '../../router';
import { AttachmentGrid, UploadArea } from './AttachmentParts';
import { LabChart } from './LabChart';
import { LabReportModal, LabValueModal, type LabPreset, type LabTarget } from './LabForms';
import { TryptaseCard } from './TryptaseCard';

export function LabsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as LabsSearch;
  const tab: LabsTab = search.tab ?? 'results';
  return (
    <>
      <PageHeader title={t('labs.title')} subtitle={t('labs.subtitle')} />
      <Tabs value={tab} onChange={(value) => void navigate({ to: '/labs', search: { tab: (value as LabsTab) ?? 'results' } })} keepMounted={false}>
        <Tabs.List mb="lg">
          <Tabs.Tab value="results">{t('labs.tabResults')}</Tabs.Tab>
          <Tabs.Tab value="files">{t('labs.tabFiles')}</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="results">
          <ResultsTab testId={search.test} onSelect={(test) => void navigate({ to: '/labs', search: { tab: 'results', test } })} />
        </Tabs.Panel>
        <Tabs.Panel value="files">
          <FilesTab />
        </Tabs.Panel>
      </Tabs>
    </>
  );
}

// ---- Lab values -------------------------------------------------------------------------------

function ResultsTab({ testId, onSelect }: { testId?: string; onSelect: (testId: string) => void }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const report = useLabReport();
  const value = useModalItem<LabTarget>();
  const reportForm = useModalItem<LabPreset>();
  const tests = new Map((catalog.data?.labTests ?? []).map((test) => [test.id, test]));
  const reports = report.data?.tests ?? [];
  const selectedId = testId && reports.some((item) => item.labTestId === testId) ? testId : reports[0]?.labTestId;
  const selected = reports.find((item) => item.labTestId === selectedId);

  return (
    <Stack gap="lg">
      <Group justify="flex-end">
        <Button variant="light" leftSection={<IconPlus size={16} />} onClick={() => value.open({})}>
          {t('labs.addValue')}
        </Button>
        <Button leftSection={<IconPlus size={16} />} onClick={() => reportForm.open({})}>
          {t('labs.addReport')}
        </Button>
      </Group>
      {(report.data?.tryptase.length ?? 0) > 0 && <TryptaseCard rules={report.data!.tryptase} />}
      {report.isLoading || !catalog.data ? (
        <Skeleton h={320} radius="lg" />
      ) : reports.length === 0 ? (
        <Paper className="mcas-card" p="xl">
          <Text c="dimmed">{t('labs.empty')}</Text>
        </Paper>
      ) : (
        <Grid gap="lg">
          <Grid.Col span={{ base: 12, md: 4 }}>
            <TestList reports={reports} tests={tests} selectedId={selectedId} onSelect={onSelect} />
          </Grid.Col>
          <Grid.Col span={{ base: 12, md: 8 }}>
            {selected && tests.get(selected.labTestId) ? (
              <TestDetail key={selected.labTestId} report={selected} test={tests.get(selected.labTestId)!} onEdit={(entry) => value.open({ entry })} />
            ) : (
              <Text c="dimmed">{t('labs.selectTest')}</Text>
            )}
          </Grid.Col>
        </Grid>
      )}
      <LabValueModal target={value.item} opened={value.opened} onClose={value.close} onExitTransitionEnd={value.onExitTransitionEnd} />
      <LabReportModal preset={reportForm.item} opened={reportForm.opened} onClose={reportForm.close} onExitTransitionEnd={reportForm.onExitTransitionEnd} />
    </Stack>
  );
}

function FlagIcon({ flag }: { flag: string | null | undefined }) {
  const { t } = useTranslation();
  if (flag === 'HIGH') return <IconArrowUp size={14} color="var(--mantine-color-red-6)" aria-label={t('labs.high')} />;
  if (flag === 'LOW') return <IconArrowDown size={14} color="var(--mantine-color-blue-6)" aria-label={t('labs.low')} />;
  return null;
}

function TestList({
  reports,
  tests,
  selectedId,
  onSelect,
}: {
  reports: LabTestReportDto[];
  tests: Map<string, LabTestDto>;
  selectedId?: string;
  onSelect: (testId: string) => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="md">
        {LAB_CATEGORIES.map((category) => {
          const items = reports.filter((item) => tests.get(item.labTestId)?.category === category);
          if (items.length === 0) return null;
          return (
            <Stack key={category} gap={4}>
              <Text size="xs" fw={700} tt="uppercase" c="dimmed">
                {t(`labCategory.${category}`)}
              </Text>
              {items.map((item) => {
                const test = tests.get(item.labTestId);
                const latest = item.latest;
                const active = item.labTestId === selectedId;
                return (
                  <UnstyledButton
                    key={item.labTestId}
                    onClick={() => onSelect(item.labTestId)}
                    p={6}
                    style={{
                      borderRadius: 'var(--mantine-radius-md)',
                      background: active ? 'var(--mantine-primary-color-light)' : undefined,
                    }}
                  >
                    <Group justify="space-between" wrap="nowrap" gap="xs">
                      <Text size="sm" fw={600} truncate>
                        {labTestName(test, t)}
                      </Text>
                      <Group gap={4} wrap="nowrap">
                        {latest && (
                          <Text size="sm">
                            {formatLabValue(latest, locale)} {latest.unit ?? ''}
                          </Text>
                        )}
                        <FlagIcon flag={item.latestFlag} />
                      </Group>
                    </Group>
                    <Text size="xs" c="dimmed">
                      {latest ? formatDateShort(latest.date, locale) : ''} · {t('labs.values', { n: item.count })}
                    </Text>
                  </UnstyledButton>
                );
              })}
            </Stack>
          );
        })}
      </Stack>
    </Paper>
  );
}

function TestDetail({ report, test, onEdit }: { report: LabTestReportDto; test: LabTestDto; onEdit: (entry: LabResultDto) => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const results = useLabResults({ testId: test.id });
  const attachments = useAttachments();
  const files = new Map((attachments.data ?? []).map((attachment) => [attachment.id, attachment]));
  const [seriesIndex, setSeriesIndex] = useState('0');
  const series = report.series[Number(seriesIndex)] ?? report.series[0];
  const converted = series?.points.some((point) => point.converted);

  return (
    <Paper className="mcas-card" p="lg">
      <Stack gap="md">
        <Group justify="space-between" wrap="wrap">
          <Stack gap={2}>
            <Title order={4}>{labTestName(test, t)}</Title>
            <Group gap={6}>
              <Badge variant="light" color={CATEGORY_COLORS[test.category] ?? 'gray'}>
                {t(`labCategory.${test.category}`)}
              </Badge>
              <Badge variant="outline" color="gray">
                {t(`specimen.${test.specimen}`)}
              </Badge>
            </Group>
          </Stack>
          {report.series.length > 1 && (
            <SegmentedControl
              size="xs"
              value={seriesIndex}
              onChange={setSeriesIndex}
              data={report.series.map((item, index) => ({ value: String(index), label: item.unit ?? t('labs.noUnit') }))}
            />
          )}
        </Group>
        {series && series.points.length > 0 && <LabChart series={series} />}
        {converted && (
          <Text size="xs" c="dimmed">
            {t('labs.convertedHint', { unit: series.unit ?? '' })}
          </Text>
        )}
        <Table.ScrollContainer minWidth={560}>
          <Table highlightOnHover verticalSpacing={6}>
            <Table.Thead>
              <Table.Tr>
                <Table.Th>{t('common.date')}</Table.Th>
                <Table.Th>{t('labs.value')}</Table.Th>
                <Table.Th>{t('labs.reference')}</Table.Th>
                <Table.Th>{t('labs.context')}</Table.Th>
                <Table.Th />
              </Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {newestFirst(results.data ?? []).map((result) => {
                const flag = flagOf(result);
                const file = result.attachmentId ? files.get(result.attachmentId) : undefined;
                const episodeId = result.episodeId;
                return (
                  <Table.Tr key={result.id}>
                    <Table.Td>
                      {formatDateShort(result.date, locale)}
                      {result.timestamp ? ` ${timeOf(result.timestamp)}` : ''}
                    </Table.Td>
                    <Table.Td>
                      <Group gap={4} wrap="nowrap">
                        <Text size="sm" fw={600}>
                          {formatLabValue(result, locale)} {result.unit ?? ''}
                        </Text>
                        <FlagIcon flag={flag} />
                      </Group>
                      {result.comment && (
                        <Text size="xs" c="dimmed">
                          {result.comment}
                        </Text>
                      )}
                    </Table.Td>
                    <Table.Td>
                      <Text size="sm" c="dimmed">
                        {formatReference(result, locale)}
                      </Text>
                    </Table.Td>
                    <Table.Td>
                      <Group gap={4}>
                        <Badge size="sm" variant="light" color={CONTEXT_COLORS[result.context] ?? 'gray'}>
                          {t(`labs.contexts.${result.context}`)}
                        </Badge>
                        {episodeId && (
                          <Anchor size="xs" onClick={() => void navigate({ to: '/reactions', search: { episode: episodeId } })}>
                            {t('labs.openReaction')}
                          </Anchor>
                        )}
                      </Group>
                    </Table.Td>
                    <Table.Td>
                      <Group gap={2} justify="flex-end" wrap="nowrap">
                        {file && (
                          <ActionIcon component="a" href={contentUrl(file.id)} target="_blank" rel="noopener" variant="subtle" aria-label={`${t('labs.openReport')}: ${displayName(file)}`}>
                            <IconPaperclip size={16} />
                          </ActionIcon>
                        )}
                        <ActionIcon variant="subtle" onClick={() => onEdit(result)} aria-label={t('common.edit')}>
                          <IconEdit size={16} />
                        </ActionIcon>
                      </Group>
                    </Table.Td>
                  </Table.Tr>
                );
              })}
            </Table.Tbody>
          </Table>
        </Table.ScrollContainer>
        {(results.data?.length ?? 0) === 0 && !results.isLoading && <Text c="dimmed">{t('labs.noValuesForTest')}</Text>}
      </Stack>
    </Paper>
  );
}

// ---- Documents and photos ---------------------------------------------------------------------

type KindFilter = 'all' | 'PHOTO' | 'DOCUMENT';

function FilesTab() {
  const { t } = useTranslation();
  const attachments = useAttachments();
  const [kind, setKind] = useState<KindFilter>('all');
  const [query, setQuery] = useState('');
  const [editRequest, setEditRequest] = useState<AttachmentDto | null>(null);
  const needle = query.trim().toLowerCase();
  const list = (attachments.data ?? []).filter(
    (attachment) =>
      (kind === 'all' || attachment.kind === kind) &&
      (!needle || displayName(attachment).toLowerCase().includes(needle) || attachment.fileName.toLowerCase().includes(needle)),
  );
  return (
    <Stack gap="lg">
      <UploadArea context={{}} onUploaded={(created) => created.length === 1 && setEditRequest(created[0])} />
      <Group justify="space-between" wrap="wrap">
        <SegmentedControl
          value={kind}
          onChange={(value) => setKind(value as KindFilter)}
          data={[
            { value: 'all', label: t('common.all') },
            { value: 'PHOTO', label: t('files.photos') },
            { value: 'DOCUMENT', label: t('files.documents') },
          ]}
        />
        <TextInput
          placeholder={t('files.search')}
          leftSection={<IconSearch size={16} />}
          value={query}
          onChange={(e) => setQuery(e.currentTarget.value)}
          w={260}
          aria-label={t('files.search')}
        />
      </Group>
      {attachments.isLoading ? (
        <Skeleton h={240} radius="lg" />
      ) : (
        <AttachmentGrid
          attachments={list}
          grouped
          editRequest={editRequest}
          onEditRequestHandled={() => setEditRequest(null)}
          empty={
            <Paper className="mcas-card" p="xl">
              <Text c="dimmed">{t('files.empty')}</Text>
            </Paper>
          }
        />
      )}
      {attachments.data?.some((attachment) => attachment.available === false) && (
        <Alert color="yellow" variant="light">
          {t('files.missingHint')}
        </Alert>
      )}
    </Stack>
  );
}
