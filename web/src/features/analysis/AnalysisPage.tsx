import { Chip, Group, Paper, SegmentedControl, Select, Stack, Tabs, Text } from '@mantine/core';
import { IconCalendarStats, IconChartDots3, IconMicroscope } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { AnalysisQuery } from '../../api/hooks';
import { PageHeader } from '../../components/PageHeader';
import { PRIMARY_WINDOWS, SOURCES } from '../../lib/analysis';
import type { AnalysisSearch, AnalysisTab } from '../../router';
import { CorrelationsTab } from './CorrelationsTab';
import { DaysTab } from './DaysTab';
import { TriggerTab } from './TriggerTab';

type Range = '90' | '365' | '730';

export function AnalysisPage() {
  const { t } = useTranslation();
  const search = useSearch({ strict: false }) as AnalysisSearch;
  const navigate = useNavigate();
  const tab: AnalysisTab = search.tab ?? 'triggers';
  const [range, setRange] = useState<Range>('730');
  const [window, setWindow] = useState<string>('0-8');
  const [sources, setSources] = useState<string[]>([...SOURCES]);
  const [minSeverity, setMinSeverity] = useState('2');

  const query: AnalysisQuery = { days: Number(range), window, sources, minSeverity: Number(minSeverity) };
  const setSearch = (next: AnalysisSearch) => void navigate({ to: '/analysis', search: next, replace: true });

  return (
    <>
      <PageHeader
        title={t('analysis.title')}
        subtitle={t('analysis.subtitle')}
        right={
          <SegmentedControl
            value={range}
            onChange={(value) => setRange(value as Range)}
            data={[
              { value: '90', label: t('analysis.range90') },
              { value: '365', label: t('analysis.range365') },
              { value: '730', label: t('analysis.range730') },
            ]}
          />
        }
      />
      <Paper className="mcas-card" p="md" mb="lg">
        <Group gap="xl" align="flex-end" wrap="wrap">
          <Stack gap={4}>
            <Text size="sm" fw={500}>
              {t('analysis.sources')}
            </Text>
            <Chip.Group multiple value={sources} onChange={(value) => value.length > 0 && setSources(value)}>
              <Group gap={6}>
                <Chip value="symptoms" size="sm">
                  {t('analysis.sourceSymptoms')}
                </Chip>
                <Chip value="episodes" size="sm">
                  {t('analysis.sourceEpisodes')}
                </Chip>
                <Chip value="tags" size="sm">
                  {t('analysis.sourceTags')}
                </Chip>
              </Group>
            </Chip.Group>
          </Stack>
          <Stack gap={4}>
            <Text size="sm" fw={500}>
              {t('analysis.minSeverity')}
            </Text>
            <SegmentedControl
              size="xs"
              value={minSeverity}
              onChange={setMinSeverity}
              data={['1', '2', '3'].map((value) => ({ value, label: t(`symptom.severities.${value}`) }))}
            />
          </Stack>
          {tab === 'triggers' && (
            <Select
              label={t('analysis.window')}
              value={window}
              onChange={(value) => value && setWindow(value)}
              data={PRIMARY_WINDOWS.map((value) => ({ value, label: t(`analysis.windows.${value}`) }))}
              allowDeselect={false}
              w={180}
            />
          )}
        </Group>
      </Paper>
      <Tabs value={tab} onChange={(value) => setSearch({ tab: (value as AnalysisTab) ?? 'triggers', key: undefined })} keepMounted={false}>
        <Tabs.List mb="lg">
          <Tabs.Tab value="triggers" leftSection={<IconMicroscope size={16} />}>
            {t('analysis.tabs.triggers')}
          </Tabs.Tab>
          <Tabs.Tab value="days" leftSection={<IconCalendarStats size={16} />}>
            {t('analysis.tabs.days')}
          </Tabs.Tab>
          <Tabs.Tab value="correlations" leftSection={<IconChartDots3 size={16} />}>
            {t('analysis.tabs.correlations')}
          </Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="triggers">
          <TriggerTab query={query} selected={search.key ?? null} onSelect={(key) => setSearch({ tab, key: key ?? undefined })} />
        </Tabs.Panel>
        <Tabs.Panel value="days">
          <DaysTab query={query} />
        </Tabs.Panel>
        <Tabs.Panel value="correlations">
          <CorrelationsTab query={query} />
        </Tabs.Panel>
      </Tabs>
    </>
  );
}
