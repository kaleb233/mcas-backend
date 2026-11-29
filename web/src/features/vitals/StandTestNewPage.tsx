import { Button, Paper, SimpleGrid, Stack, Text, Title } from '@mantine/core';
import { IconArrowLeft, IconPencil, IconPlayerPlay } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import type { StandTestDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { timeOf } from '../../lib/dates';
import { clearDraft, loadDraft } from '../../lib/vitals';
import type { StandTestNewSearch } from '../../router';
import { emptyFormValues, StandTestForm, type StandTestFormValues } from './StandTestForm';
import { GuidedStandTest } from './StandTestRunner';

/** The unsaved guided test of this browser, as a test entered afterwards. */
function fromDraft(): StandTestFormValues | null {
  const draft = loadDraft();
  if (!draft) return null;
  return { ...emptyFormValues(), date: draft.date, time: timeOf(draft.startedAt), protocol: draft.protocol, readings: draft.readings };
}

export function StandTestNewPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as StandTestNewSearch;
  const [initial] = useState(() => (search.fromDraft ? fromDraft() : null) ?? emptyFormValues());
  const back = () => void navigate({ to: '/vitals', search: { tab: 'stand-tests' } });
  const open = (test: StandTestDto) => void navigate({ to: '/vitals/stand-tests/$testId', params: { testId: test.id } });

  return (
    <>
      <PageHeader
        title={t('standTest.new')}
        subtitle={search.mode === 'guided' ? t('standTest.guidedHint') : search.mode === 'manual' ? t('standTest.manualHint') : undefined}
        right={
          <Button variant="subtle" leftSection={<IconArrowLeft size={16} />} onClick={back}>
            {t('vitals.title')}
          </Button>
        }
      />
      {search.mode === 'guided' && <GuidedStandTest onSaved={open} />}
      {search.mode === 'manual' && (
        <StandTestForm
          initial={initial}
          onSaved={(test) => {
            if (search.fromDraft) clearDraft();
            open(test);
          }}
          onCancel={back}
        />
      )}
      {!search.mode && (
        <SimpleGrid cols={{ base: 1, md: 2 }} spacing="lg" maw={900}>
          <Paper className="mcas-card" p="lg">
            <Stack>
              <Title order={4}>{t('standTest.guided')}</Title>
              <Text size="sm">{t('standTest.guidedHint')}</Text>
              <Button leftSection={<IconPlayerPlay size={16} />} onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'guided' } })}>
                {t('standTest.guided')}
              </Button>
            </Stack>
          </Paper>
          <Paper className="mcas-card" p="lg">
            <Stack>
              <Title order={4}>{t('standTest.manual')}</Title>
              <Text size="sm">{t('standTest.manualHint')}</Text>
              <Button
                variant="light"
                leftSection={<IconPencil size={16} />}
                onClick={() => void navigate({ to: '/vitals/stand-tests/new', search: { mode: 'manual' } })}
              >
                {t('standTest.manual')}
              </Button>
            </Stack>
          </Paper>
        </SimpleGrid>
      )}
    </>
  );
}
