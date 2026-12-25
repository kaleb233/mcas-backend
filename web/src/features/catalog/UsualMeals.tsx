import { Button, Group, Modal, Paper, Stack, Table, Text, TextInput } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { IconPlus } from '@tabler/icons-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useSaveCatalogItem } from '../../api/hooks';
import type { FoodDto, UsualMealDto } from '../../api/types.gen';
import { FoodPicker, MealPreparation, MealSize } from '../../components/MealParts';
import { useModalItem } from '../../lib/useModalItem';
import { CatalogActions, runSave } from './CatalogShared';

/** What the person eats much the same most days, remembered once and entered in the journal with one click. */
export function UsualMealsPanel() {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const editing = useModalItem<UsualMealDto | 'new'>();
  const meals = catalog.data?.usualMeals ?? [];
  const foods = new Map((catalog.data?.foods ?? []).map((food) => [food.id, food.name]));

  return (
    <Paper className="mcas-card" p="md">
      <Group justify="space-between" align="flex-start" mb="md" gap="md">
        <Text size="sm" c="dimmed" maw={640}>
          {t('usualMeals.intro')}
        </Text>
        <Button leftSection={<IconPlus size={18} />} onClick={() => editing.open('new')}>
          {t('usualMeals.add')}
        </Button>
      </Group>
      {catalog.data && meals.length === 0 && (
        <Text c="dimmed" py="md">
          {t('usualMeals.empty')}
        </Text>
      )}
      {meals.length > 0 && (
        <Table.ScrollContainer minWidth={640}>
          <Table highlightOnHover verticalSpacing="xs">
            <Table.Thead>
              <Table.Tr>
                <Table.Th w={90}>{t('common.time')}</Table.Th>
                <Table.Th>{t('common.name')}</Table.Th>
                <Table.Th>{t('entry.foods')}</Table.Th>
                <Table.Th>{t('entry.size')}</Table.Th>
                <Table.Th>{t('entry.preparation')}</Table.Th>
              </Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {meals.map((meal) => (
                <Table.Tr key={meal.id} style={{ cursor: 'pointer' }} onClick={() => editing.open(meal)}>
                  <Table.Td style={{ fontVariantNumeric: 'tabular-nums' }}>{meal.time}</Table.Td>
                  <Table.Td fw={600}>{meal.name}</Table.Td>
                  <Table.Td>{meal.foodIds.map((id) => foods.get(id) ?? '?').join(', ') || t('usualMeals.noFoods')}</Table.Td>
                  <Table.Td>{t(`entry.sizes.${meal.size}`, { defaultValue: meal.size })}</Table.Td>
                  <Table.Td>{meal.preparation ? t(`entry.preparations.${meal.preparation}`, { defaultValue: meal.preparation }) : '–'}</Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
        </Table.ScrollContainer>
      )}
      <Modal
        opened={editing.opened}
        onClose={editing.close}
        onExitTransitionEnd={editing.onExitTransitionEnd}
        title={<Text fw={700}>{t('usualMeals.one')}</Text>}
        size="lg"
      >
        {editing.item !== null && catalog.data && (
          <UsualMealForm meal={editing.item === 'new' ? undefined : editing.item} foods={catalog.data.foods} onClose={editing.close} />
        )}
      </Modal>
    </Paper>
  );
}

/** What a meal in the journal brings along when it is to be remembered. */
export type UsualMealPreset = Pick<UsualMealDto, 'time' | 'foodIds' | 'size' | 'preparation'>;

export function UsualMealForm({ meal, preset, foods, onClose }: { meal?: UsualMealDto; preset?: UsualMealPreset; foods: FoodDto[]; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('usual-meals');
  const start = meal ?? preset;
  const [name, setName] = useState(meal?.name ?? '');
  const [time, setTime] = useState(start?.time ?? '');
  const [foodIds, setFoodIds] = useState<string[]>(start?.foodIds ?? []);
  const [size, setSize] = useState(start?.size ?? 'LARGE');
  const [preparation, setPreparation] = useState<string | null>(start?.preparation ?? null);
  const [tried, setTried] = useState(false);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        setTried(true);
        if (foodIds.length === 0) return;
        void runSave(
          () => save.mutateAsync({ id: meal?.id, input: { name, time, foodIds, size, preparation, baseRev: meal?.rev ?? null } }),
          onClose,
        );
      }}
    >
      <Stack>
        <Group grow align="flex-start">
          <TextInput
            label={t('common.name')}
            placeholder={t('usualMeals.namePlaceholder')}
            value={name}
            onChange={(e) => setName(e.currentTarget.value)}
            required
            data-autofocus={!meal || undefined}
          />
          <TimeInput label={t('usualMeals.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
        </Group>
        <FoodPicker foods={foods} value={foodIds} onChange={setFoodIds} error={tried && foodIds.length === 0 ? t('usualMeals.foodsMissing') : undefined} autoFocus={false} />
        <MealSize value={size} onChange={setSize} />
        <MealPreparation value={preparation} onChange={setPreparation} />
        {meal && (
          <Text size="xs" c="dimmed">
            {t('usualMeals.changeHint')}
          </Text>
        )}
        <CatalogActions kind="usual-meals" item={meal} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}
