import { Alert, Badge, Button, Group, Paper, SimpleGrid, Stack, Table, Text, Title } from '@mantine/core';
import { IconArrowRight, IconInfoCircle, IconPlus } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useChallenges } from '../../api/hooks';
import type { ChallengeDto, FoodDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { nextOpenStep, plannedEnd, toleranceForVerdict } from '../../lib/challenges';
import { TOLERANCE_COLORS } from '../../lib/colors';
import { formatDateShort } from '../../lib/dates';
import type { ChallengesSearch } from '../../router';
import { ChallengeWizard } from './ChallengeWizard';
import { TrialTabs } from '../trials/TrialsPage';
import { StatusBadge, VerdictBadge } from './parts';

export function ChallengesPage() {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as ChallengesSearch;
  const challenges = useChallenges();
  const catalog = useCatalog();
  const [wizardOpen, setWizardOpen] = useState(false);
  const foods = new Map((catalog.data?.foods ?? []).map((food) => [food.id, food]));
  const list = challenges.data ?? [];
  const active = list.filter((challenge) => challenge.status === 'ACTIVE');
  const planned = list.filter((challenge) => challenge.status === 'PLANNED');
  const finished = list.filter((challenge) => challenge.status === 'DONE' || challenge.status === 'ABORTED');
  const open = (id: string) => void navigate({ to: '/challenges/$challengeId', params: { challengeId: id } });
  const closeWizard = () => {
    setWizardOpen(false);
    if (search.new) void navigate({ to: '/challenges', search: {} });
  };

  return (
    <>
      <PageHeader
        title={t('trials.title')}
        subtitle={t('challenges.subtitle')}
        right={
          <Button leftSection={<IconPlus size={18} />} onClick={() => setWizardOpen(true)}>
            {t('challenges.newChallenge')}
          </Button>
        }
      />
      <TrialTabs value="challenges" />
      {list.length === 0 && !challenges.isLoading && (
        <Alert color="teal" variant="light" icon={<IconInfoCircle size={18} />}>
          {t('challenges.empty')}
        </Alert>
      )}
      <Stack gap="lg">
        {[
          { key: 'active', items: active },
          { key: 'planned', items: planned },
        ].map(
          ({ key, items }) =>
            items.length > 0 && (
              <Stack key={key} gap="sm">
                <Title order={4}>{t(`challenges.sections.${key}`)}</Title>
                <SimpleGrid cols={{ base: 1, md: 2, xl: 3 }} spacing="md">
                  {items.map((challenge) => (
                    <ChallengeCard key={challenge.id} challenge={challenge} food={foods.get(challenge.foodItemId)} onOpen={() => open(challenge.id)} />
                  ))}
                </SimpleGrid>
              </Stack>
            ),
        )}
        {finished.length > 0 && (
          <Stack gap="sm">
            <Title order={4}>{t('challenges.sections.finished')}</Title>
            <Paper className="mcas-card" p="md">
              <Table.ScrollContainer minWidth={640}>
                <Table highlightOnHover verticalSpacing="xs">
                  <Table.Thead>
                    <Table.Tr>
                      <Table.Th>{t('challenges.food')}</Table.Th>
                      <Table.Th>{t('challenges.startDate')}</Table.Th>
                      <Table.Th>{t('challenges.status')}</Table.Th>
                      <Table.Th>{t('challenges.result')}</Table.Th>
                      <Table.Th>{t('challenges.catalog')}</Table.Th>
                    </Table.Tr>
                  </Table.Thead>
                  <Table.Tbody>
                    {finished.map((challenge) => {
                      const food = foods.get(challenge.foodItemId);
                      const adopted = food !== undefined && toleranceForVerdict(challenge.verdict) === food.tolerance;
                      return (
                        <Table.Tr key={challenge.id} style={{ cursor: 'pointer' }} onClick={() => open(challenge.id)}>
                          <Table.Td fw={600}>{food?.name ?? '?'}</Table.Td>
                          <Table.Td>{formatDateShort(challenge.startDate, locale)}</Table.Td>
                          <Table.Td>
                            <StatusBadge status={challenge.status} />
                          </Table.Td>
                          <Table.Td>
                            <VerdictBadge verdict={challenge.verdict} />
                          </Table.Td>
                          <Table.Td>
                            {food && (
                              <Group gap={6}>
                                <Badge size="sm" variant="light" color={TOLERANCE_COLORS[food.tolerance] ?? 'gray'}>
                                  {t(`tolerance.${food.tolerance}`, { defaultValue: food.tolerance })}
                                </Badge>
                                {adopted && (
                                  <Text size="xs" c="dimmed">
                                    {t('challenges.adopted')}
                                  </Text>
                                )}
                              </Group>
                            )}
                          </Table.Td>
                        </Table.Tr>
                      );
                    })}
                  </Table.Tbody>
                </Table>
              </Table.ScrollContainer>
            </Paper>
          </Stack>
        )}
      </Stack>
      <ChallengeWizard opened={wizardOpen || !!search.new} initialFoodId={search.new} onClose={closeWizard} />
    </>
  );
}

function ChallengeCard({ challenge, food, onOpen }: { challenge: ChallengeDto; food: FoodDto | undefined; onOpen: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const next = nextOpenStep(challenge);
  return (
    <Paper className="mcas-card" p="md">
      <Stack gap="xs">
        <Group justify="space-between" wrap="nowrap">
          <Title order={4}>{food?.name ?? '?'}</Title>
          <StatusBadge status={challenge.status} />
        </Group>
        <Text size="sm" c="dimmed">
          {t('challenges.startDate')}: {formatDateShort(challenge.startDate, locale)} ·{' '}
          {challenge.steps.length} {t('challenges.steps')}
        </Text>
        <Text size="sm">
          {next
            ? t('challenges.nextStep', { date: formatDateShort(next.date, locale), amount: next.step.amount })
            : t('challenges.observationUntil', { date: formatDateShort(plannedEnd(challenge), locale) })}
        </Text>
        <Group justify="flex-end">
          <Button variant="light" size="xs" rightSection={<IconArrowRight size={14} />} onClick={onOpen}>
            {t('challenges.open')}
          </Button>
        </Group>
      </Stack>
    </Paper>
  );
}
