import {
  Anchor,
  Badge,
  Button,
  Group,
  Modal,
  Paper,
  SegmentedControl,
  Select,
  SimpleGrid,
  Stack,
  Switch,
  Table,
  Tabs,
  Text,
  Textarea,
  TextInput,
} from '@mantine/core';
import { IconApple, IconFlask2, IconPlus, IconSearch, IconToolsKitchen2 } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useChallenges, useFoodStats, useSaveCatalogItem, useTrials } from '../../api/hooks';
import type { ChallengeDto, FoodDto, FoodStatDto, TrialGroupDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatPercent } from '../../lib/analysis';
import { TOLERANCE_COLORS } from '../../lib/colors';
import { formatDateShort } from '../../lib/dates';
import { useModalItem } from '../../lib/useModalItem';
import { EvidenceBadge, SevereBadge } from '../analysis/parts';
import { InChallengeBadge, VerdictBadge } from '../challenges/parts';
import { StateBadge } from '../trials/parts';
import type { FoodsSearch, FoodsTab } from '../../router';
import { CatalogActions, runSave } from './CatalogShared';
import { UsualMealsPanel } from './UsualMeals';

const CATEGORIES = ['MEAT', 'FISH', 'DAIRY', 'GRAIN', 'VEGETABLE', 'FRUIT', 'SWEET', 'OTHER'] as const;
const TOLERANCES = ['UNKNOWN', 'SAFE', 'DOSE_DEPENDENT', 'AVOID', 'TESTING'] as const;

export function FoodsPage() {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const stats = useFoodStats();
  const challenges = useChallenges();
  const trials = useTrials();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as FoodsSearch;
  const tab: FoodsTab = search.tab ?? 'catalog';
  const locale = currentLocale();
  const activeFoods = useMemo(
    () => new Set((challenges.data ?? []).filter((challenge) => challenge.status === 'ACTIVE').map((challenge) => challenge.foodItemId)),
    [challenges.data],
  );
  const lastChallenge = useMemo(() => {
    const latest = new Map<string, ChallengeDto>();
    for (const challenge of challenges.data ?? []) {
      if (challenge.status !== 'DONE' && challenge.status !== 'ABORTED') continue;
      const known = latest.get(challenge.foodItemId);
      if (!known || known.startDate < challenge.startDate) latest.set(challenge.foodItemId, challenge);
    }
    return latest;
  }, [challenges.data]);
  const tried = useMemo(() => new Map((trials.data ?? []).map((group) => [group.trials[0].foodItemId, group])), [trials.data]);
  const statsByFood = useMemo(() => new Map((stats.data?.foods ?? []).map((stat) => [stat.foodId, stat])), [stats.data]);
  const [query, setQuery] = useState('');
  const [category, setCategory] = useState<string | null>(null);
  const [showArchived, setShowArchived] = useState(false);
  const editing = useModalItem<FoodDto | 'new'>();

  const foods = useMemo(
    () =>
      (catalog.data?.foods ?? []).filter(
        (food) =>
          (showArchived || food.isActive) &&
          (!category || food.category === category) &&
          food.name.toLowerCase().includes(query.trim().toLowerCase()),
      ),
    [catalog.data, query, category, showArchived],
  );

  return (
    <>
      <PageHeader
        title={t('foods.title')}
        subtitle={t('foods.subtitle')}
        right={
          tab === 'catalog' && (
            <Button leftSection={<IconPlus size={18} />} onClick={() => editing.open('new')}>
              {t('common.newItem')}
            </Button>
          )
        }
      />
      <Tabs value={tab} onChange={(value) => void navigate({ to: '/foods', search: { tab: (value as FoodsTab) ?? undefined } })} mb="md">
        <Tabs.List>
          <Tabs.Tab value="catalog" leftSection={<IconApple size={16} />}>
            {t('foods.tabs.catalog')}
          </Tabs.Tab>
          <Tabs.Tab value="usual" leftSection={<IconToolsKitchen2 size={16} />}>
            {t('usualMeals.title')}
          </Tabs.Tab>
        </Tabs.List>
      </Tabs>
      {tab === 'usual' && <UsualMealsPanel />}
      {tab === 'catalog' && (
        <Paper className="mcas-card" p="md">
          <Group mb="md" gap="sm" wrap="wrap">
            <TextInput
              leftSection={<IconSearch size={16} />}
              placeholder={t('foods.search')}
              value={query}
              onChange={(e) => setQuery(e.currentTarget.value)}
              w={240}
            />
            <Select
              placeholder={t('common.category')}
              data={CATEGORIES.map((value) => ({ value, label: t(`foodCategory.${value}`) }))}
              value={category}
              onChange={setCategory}
              clearable
              w={200}
            />
            <Switch label={t('common.showArchived')} checked={showArchived} onChange={(e) => setShowArchived(e.currentTarget.checked)} />
            <Text size="sm" c="dimmed" ml="auto">
              {t('foods.count', { count: foods.length })}
            </Text>
          </Group>
          {stats.data && (
            <Text size="xs" c="dimmed" mb="xs">
              {t('foods.statsHint', {
                from: formatDateShort(stats.data.from, locale),
                to: formatDateShort(stats.data.to, locale),
                window: stats.data.window.replace('-', '–'),
              })}
            </Text>
          )}
          <Table.ScrollContainer minWidth={980}>
            <Table highlightOnHover verticalSpacing="xs">
              <Table.Thead>
                <Table.Tr>
                  <Table.Th>{t('common.name')}</Table.Th>
                  <Table.Th>{t('common.category')}</Table.Th>
                  <Table.Th>{t('foods.histamineLevel')}</Table.Th>
                  <Table.Th>{t('foods.flags')}</Table.Th>
                  <Table.Th>{t('foods.tolerance')}</Table.Th>
                  <Table.Th ta="right">{t('foods.eaten')}</Table.Th>
                  <Table.Th>{t('foods.lastEaten')}</Table.Th>
                  <Table.Th>{t('foods.afterwards')}</Table.Th>
                  <Table.Th>{t('foods.evidence')}</Table.Th>
                </Table.Tr>
              </Table.Thead>
              <Table.Tbody>
                {foods.map((food) => (
                  <Table.Tr key={food.id} style={{ cursor: 'pointer', opacity: food.isActive ? 1 : 0.55 }} onClick={() => editing.open(food)}>
                    <Table.Td fw={600}>
                      {food.name}
                      {!food.isActive && (
                        <Badge ml={6} size="xs" variant="outline" color="gray">
                          {t('common.archived')}
                        </Badge>
                      )}
                    </Table.Td>
                    <Table.Td>{t(`foodCategory.${food.category}`, { defaultValue: food.category })}</Table.Td>
                    <Table.Td>{food.histamineLevel ?? '–'}</Table.Td>
                    <Table.Td>
                      <Group gap={4}>
                        {food.isHistamineRich && <Badge size="xs" color="red" variant="light">{t('foods.histamineRich')}</Badge>}
                        {food.isLiberator && <Badge size="xs" color="orange" variant="light">{t('foods.liberator')}</Badge>}
                        {food.isDaoBlocker && <Badge size="xs" color="grape" variant="light">{t('foods.daoBlocker')}</Badge>}
                        {food.isProteinRich && <Badge size="xs" color="blue" variant="light">{t('foods.proteinRich')}</Badge>}
                      </Group>
                    </Table.Td>
                    <Table.Td>
                      <Group gap={4}>
                        <Badge color={TOLERANCE_COLORS[food.tolerance] ?? 'gray'} variant="light">
                          {t(`tolerance.${food.tolerance}`, { defaultValue: food.tolerance })}
                        </Badge>
                        {activeFoods.has(food.id) && <InChallengeBadge />}
                        {tried.get(food.id)?.state === 'RUNNING' && (
                          <Badge variant="light" color="teal">
                            {t('trials.badge')}
                          </Badge>
                        )}
                      </Group>
                    </Table.Td>
                    <FoodStatCells stat={statsByFood.get(food.id)} locale={locale} />
                  </Table.Tr>
                ))}
              </Table.Tbody>
            </Table>
          </Table.ScrollContainer>
        </Paper>
      )}
      <Modal opened={editing.opened} onClose={editing.close} onExitTransitionEnd={editing.onExitTransitionEnd} title={<Text fw={700}>{t('foods.title')}</Text>} size="lg">
        {editing.item !== null && (
          <FoodForm
            food={editing.item === 'new' ? undefined : editing.item}
            lastChallenge={editing.item === 'new' ? undefined : lastChallenge.get(editing.item.id)}
            trials={editing.item === 'new' ? undefined : tried.get(editing.item.id)}
            onStartTrial={(food) => {
              editing.close();
              void navigate({ to: '/trials', search: { food: food.id } });
            }}
            onStartChallenge={(food) => {
              editing.close();
              void navigate({ to: '/challenges', search: { new: food.id } });
            }}
            onClose={editing.close}
          />
        )}
      </Modal>
    </>
  );
}

function FoodStatCells({ stat, locale }: { stat?: FoodStatDto; locale: string }) {
  const { t } = useTranslation();
  if (!stat) {
    return (
      <>
        <Table.Td ta="right">0</Table.Td>
        <Table.Td>–</Table.Td>
        <Table.Td>–</Table.Td>
        <Table.Td miw={160} />
      </>
    );
  }
  return (
    <>
      <Table.Td ta="right" style={{ fontVariantNumeric: 'tabular-nums' }}>
        {stat.eaten}
      </Table.Td>
      <Table.Td style={{ fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>{stat.lastEaten ? formatDateShort(stat.lastEaten, locale) : '–'}</Table.Td>
      <Table.Td style={{ fontVariantNumeric: 'tabular-nums', whiteSpace: 'nowrap' }}>
        {stat.n > 0 ? (
          <>
            <Text size="sm">
              {stat.observed}/{stat.n} · {formatPercent(stat.observed / stat.n, locale)}
            </Text>
            <Text size="xs" c="dimmed">
              {t('analysis.expected', { value: formatPercent(stat.expected / stat.n, locale) })}
            </Text>
          </>
        ) : (
          '–'
        )}
      </Table.Td>
      <Table.Td miw={160}>
        <Stack gap={4} align="flex-start">
          {stat.n > 0 || stat.category === 'NOT_ASSESSABLE' ? <EvidenceBadge category={stat.category} size="xs" /> : null}
          {stat.severe && <SevereBadge />}
        </Stack>
      </Table.Td>
    </>
  );
}

function FoodForm({
  food,
  lastChallenge,
  trials,
  onStartTrial,
  onStartChallenge,
  onClose,
}: {
  food?: FoodDto;
  lastChallenge?: ChallengeDto;
  trials?: TrialGroupDto;
  onStartTrial: (food: FoodDto) => void;
  onStartChallenge: (food: FoodDto) => void;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const save = useSaveCatalogItem('foods');
  const [name, setName] = useState(food?.name ?? '');
  const [category, setCategory] = useState<string>(food?.category ?? 'OTHER');
  const [histamine, setHistamine] = useState<string>(food?.histamineLevel === null || food?.histamineLevel === undefined ? '' : String(food.histamineLevel));
  const [flags, setFlags] = useState({
    isProteinRich: food?.isProteinRich ?? false,
    isHistamineRich: food?.isHistamineRich ?? false,
    isLiberator: food?.isLiberator ?? false,
    isDaoBlocker: food?.isDaoBlocker ?? false,
  });
  const [tolerance, setTolerance] = useState<string>(food?.tolerance ?? 'UNKNOWN');
  const [notes, setNotes] = useState(food?.notes ?? '');
  const [active, setActive] = useState(food?.isActive ?? true);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: food?.id,
              input: {
                name,
                category,
                histamineLevel: histamine === '' ? null : Number(histamine),
                ...flags,
                tolerance,
                notes: notes.trim() || null,
                isActive: active,
                baseRev: food?.rev ?? null,
              },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <SimpleGrid cols={{ base: 1, sm: 2 }}>
          <TextInput label={t('common.name')} value={name} onChange={(e) => setName(e.currentTarget.value)} required data-autofocus />
          <Select
            label={t('common.category')}
            data={CATEGORIES.map((value) => ({ value, label: t(`foodCategory.${value}`) }))}
            value={category}
            onChange={(value) => setCategory(value ?? 'OTHER')}
            allowDeselect={false}
          />
        </SimpleGrid>
        <Stack gap={4}>
          <Text size="sm" fw={500}>
            {t('foods.histamineLevel')}
          </Text>
          <SegmentedControl
            value={histamine}
            onChange={setHistamine}
            data={[{ value: '', label: t('foods.histamineUnknown') }, ...['0', '1', '2', '3'].map((value) => ({ value, label: value }))]}
          />
        </Stack>
        <SimpleGrid cols={2} spacing="xs">
          <Switch label={t('foods.histamineRich')} checked={flags.isHistamineRich} onChange={(e) => setFlags({ ...flags, isHistamineRich: e.currentTarget.checked })} />
          <Switch label={t('foods.liberator')} checked={flags.isLiberator} onChange={(e) => setFlags({ ...flags, isLiberator: e.currentTarget.checked })} />
          <Switch label={t('foods.daoBlocker')} checked={flags.isDaoBlocker} onChange={(e) => setFlags({ ...flags, isDaoBlocker: e.currentTarget.checked })} />
          <Switch label={t('foods.proteinRich')} checked={flags.isProteinRich} onChange={(e) => setFlags({ ...flags, isProteinRich: e.currentTarget.checked })} />
        </SimpleGrid>
        <Select
          label={t('foods.tolerance')}
          description={t('foods.toleranceHint')}
          data={TOLERANCES.map((value) => ({ value, label: t(`tolerance.${value}`) }))}
          value={tolerance}
          onChange={(value) => setTolerance(value ?? 'UNKNOWN')}
          allowDeselect={false}
        />
        {food && (
          <Group justify="space-between" gap="xs">
            <Stack gap={4}>
              {trials && (
                <Group gap={6}>
                  <Anchor size="sm" onClick={() => void navigate({ to: '/trials/$trialId', params: { trialId: trials.trialId } })}>
                    {t('trials.count', { count: trials.trials.length })}
                  </Anchor>
                  <StateBadge group={trials} />
                </Group>
              )}
              {lastChallenge && (
                <Group gap={6}>
                  <Text size="sm">
                    {t('challenges.lastVerdict', {
                      verdict: lastChallenge.verdict ? t(`challenges.verdicts.${lastChallenge.verdict}`) : t(`challenges.statuses.${lastChallenge.status}`),
                      date: formatDateShort(lastChallenge.startDate, locale),
                    })}
                  </Text>
                  <VerdictBadge verdict={lastChallenge.verdict} size="xs" />
                </Group>
              )}
            </Stack>
            <Group gap="xs">
              <Button size="xs" variant="light" leftSection={<IconFlask2 size={14} />} onClick={() => onStartTrial(food)}>
                {t('trials.startFor')}
              </Button>
              <Button size="xs" variant="subtle" onClick={() => onStartChallenge(food)}>
                {t('challenges.startFor')}
              </Button>
            </Group>
          </Group>
        )}
        <Textarea label={t('foods.notes')} value={notes} onChange={(e) => setNotes(e.currentTarget.value)} autosize minRows={2} />
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="foods" item={food} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}
