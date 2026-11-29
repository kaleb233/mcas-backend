import { Button, Group, Skeleton, Stack, Text } from '@mantine/core';
import { IconArrowLeft, IconEdit, IconTrash } from '@tabler/icons-react';
import { useNavigate, useParams, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useDeleteStandTest, useStandTestEvaluation } from '../../api/hooks';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatDateLong, timeOf } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import type { StandTestSearch } from '../../router';
import { formValuesOf, StandTestForm } from './StandTestForm';
import { ConditionsCard, FindingCards, NotesList, OverallResult, PointsTable, StandTestCharts } from './StandTestParts';

export function StandTestDetailPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  const { testId } = useParams({ strict: false }) as { testId: string };
  const search = useSearch({ strict: false }) as StandTestSearch;
  const evaluation = useStandTestEvaluation(testId);
  const remove = useDeleteStandTest();
  const [confirming, setConfirming] = useState(false);
  const back = () => void navigate({ to: '/vitals', search: { tab: 'stand-tests' } });
  const setEdit = (edit: boolean) => void navigate({ to: '/vitals/stand-tests/$testId', params: { testId }, search: edit ? { edit: true } : {} });

  if (evaluation.isError) {
    return (
      <Stack align="flex-start">
        <Text>{t(isApiError(evaluation.error, 'not_found') ? 'standTest.notFound' : 'errors.generic')}</Text>
        <Button variant="light" leftSection={<IconArrowLeft size={16} />} onClick={back}>
          {t('vitals.title')}
        </Button>
      </Stack>
    );
  }
  if (!evaluation.data) return <Skeleton h={400} radius="lg" />;
  const data = evaluation.data;
  const test = data.test;
  const title = `${t(`standTest.protocols.${test.protocol}`)} · ${formatDateLong(test.date, locale)}, ${timeOf(test.startTime)}`;

  if (search.edit) {
    return (
      <>
        <PageHeader title={title} subtitle={t('standTest.editHint')} />
        <StandTestForm key={test.rev} initial={formValuesOf(test)} existing={test} onSaved={() => setEdit(false)} onCancel={() => setEdit(false)} />
      </>
    );
  }

  return (
    <>
      <PageHeader
        title={title}
        subtitle={`${t(`standTest.modes.${test.mode}`)} · ${t(`standTest.statuses.${test.status}`)}${test.comment ? ` · ${test.comment}` : ''}`}
        right={
          <Group gap="xs">
            <Button variant="subtle" leftSection={<IconArrowLeft size={16} />} onClick={back}>
              {t('vitals.title')}
            </Button>
            <Button variant="light" leftSection={<IconEdit size={16} />} onClick={() => setEdit(true)}>
              {t('common.edit')}
            </Button>
            <Button
              variant={confirming ? 'filled' : 'subtle'}
              color="red"
              leftSection={<IconTrash size={16} />}
              loading={remove.isPending}
              onClick={async () => {
                if (!confirming) return setConfirming(true);
                try {
                  await remove.mutateAsync({ id: test.id, rev: test.rev });
                  back();
                } catch (error) {
                  notifyError(error);
                }
              }}
            >
              {confirming ? t('common.reallyDelete') : t('common.delete')}
            </Button>
          </Group>
        }
      />
      <Stack gap="lg">
        <OverallResult evaluation={data} />
        <FindingCards evaluation={data} />
        <NotesList evaluation={data} />
        <StandTestCharts evaluation={data} />
        <PointsTable evaluation={data} />
        <ConditionsCard evaluation={data} />
        <Text size="xs" c="dimmed">
          {t('standTest.adolescents')}
        </Text>
      </Stack>
    </>
  );
}
