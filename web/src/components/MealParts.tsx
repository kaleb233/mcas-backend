import { Button, Group, MultiSelect, SegmentedControl, Select, Stack, Text, TextInput } from '@mantine/core';
import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSaveCatalogItem } from '../api/hooks';
import type { FoodDto } from '../api/types.gen';
import { notifyError } from '../lib/notify';

/** The foods of a meal, by category; one that is missing in the catalogue is added right here. */
export function FoodPicker({
  foods,
  value,
  onChange,
  error,
  autoFocus = true,
}: {
  foods: FoodDto[];
  value: string[];
  onChange: (update: (ids: string[]) => string[]) => void;
  error?: string;
  autoFocus?: boolean;
}) {
  const { t } = useTranslation();
  const saveFood = useSaveCatalogItem('foods');
  const [newFood, setNewFood] = useState('');

  const data = useMemo(() => {
    const groups = new Map<string, { value: string; label: string }[]>();
    for (const food of foods) {
      if (!food.isActive && !value.includes(food.id)) continue;
      const group = t(`foodCategory.${food.category}`, { defaultValue: food.category });
      groups.set(group, [...(groups.get(group) ?? []), { value: food.id, label: food.name }]);
    }
    return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([group, items]) => ({ group, items }));
  }, [foods, value, t]);

  const createFood = async () => {
    const name = newFood.trim();
    if (!name) return;
    try {
      const food = await saveFood.mutateAsync({ input: { name } });
      onChange((ids) => [...ids, food.id]);
      setNewFood('');
    } catch (problem) {
      notifyError(problem);
    }
  };

  return (
    <>
      <MultiSelect
        label={t('entry.foods')}
        placeholder={t('entry.foodsPlaceholder')}
        data={data}
        value={value}
        onChange={(ids) => onChange(() => ids)}
        error={error}
        searchable
        clearable
        nothingFoundMessage="–"
        data-autofocus={autoFocus || undefined}
        maxDropdownHeight={280}
      />
      <Group gap="xs" align="flex-end">
        <TextInput
          style={{ flex: 1 }}
          size="xs"
          label={t('entry.newFood')}
          value={newFood}
          onChange={(e) => setNewFood(e.currentTarget.value)}
          onKeyDown={(e) => {
            if (e.key === 'Enter') {
              e.preventDefault();
              void createFood();
            }
          }}
        />
        <Button size="xs" variant="light" onClick={createFood} loading={saveFood.isPending} disabled={!newFood.trim()}>
          {t('entry.createFood')}
        </Button>
      </Group>
    </>
  );
}

export function MealSize({ value, onChange }: { value: string; onChange: (value: string) => void }) {
  const { t } = useTranslation();
  return (
    <Stack gap={4}>
      <Text size="sm" fw={500}>
        {t('entry.size')}
      </Text>
      <SegmentedControl
        value={value}
        onChange={onChange}
        data={(['SNACK', 'SMALL', 'LARGE'] as const).map((size) => ({ value: size, label: t(`entry.sizes.${size}`) }))}
      />
    </Stack>
  );
}

/** How a meal was prepared; null: not said. */
export function MealPreparation({ value, onChange }: { value: string | null; onChange: (value: string | null) => void }) {
  const { t } = useTranslation();
  return (
    <Select
      label={t('entry.preparation')}
      description={t('entry.preparationHint')}
      value={value ?? 'NONE'}
      onChange={(next) => onChange(next === 'NONE' ? null : next)}
      data={(['NONE', 'FRESH', 'LEFTOVER', 'PROCESSED', 'EATING_OUT'] as const).map((preparation) => ({
        value: preparation,
        label: t(`entry.preparations.${preparation}`),
      }))}
      allowDeselect={false}
    />
  );
}
