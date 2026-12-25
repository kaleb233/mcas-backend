import { Button, Group, Text } from '@mantine/core';
import { IconCheck, IconPlus, IconToolsKitchen2 } from '@tabler/icons-react';
import { useRef } from 'react';
import { useTranslation } from 'react-i18next';
import { useEnterUsualMeal } from '../../api/hooks';
import type { DayUsualMealDto, MealDto } from '../../api/types.gen';
import { timeOf } from '../../lib/dates';
import { eatenAt, randomId } from '../../lib/evening';
import { notifyError } from '../../lib/notify';
import type { EditTarget } from './EntryModal';

/** The usual meals of a day in one line: a click enters one, or opens the entry that stands for it. */
export function UsualMealsDay({
  date,
  usualMeals,
  meals,
  onEdit,
}: {
  date: string;
  usualMeals: DayUsualMealDto[];
  meals: MealDto[];
  onEdit: (target: EditTarget) => void;
}) {
  const { t } = useTranslation();
  const enter = useEnterUsualMeal();
  // The entry that was deleted from this day stays deleted; this is a new one – the same one for every click until it is there.
  const newIds = useRef(new Map<string, string>());
  const add = ({ meal, removed }: DayUsualMealDto) => {
    const key = `${date}/${meal.id}`;
    if (removed && !newIds.current.has(key)) newIds.current.set(key, randomId());
    enter.mutate(
      { id: meal.id, input: { date, timestamp: eatenAt(meal, date, Date.now()), newId: removed ? newIds.current.get(key) : null } },
      { onSuccess: () => newIds.current.delete(key), onError: notifyError },
    );
  };
  if (usualMeals.length === 0) return null;
  const entries = new Map(meals.map((meal) => [meal.id, meal]));
  return (
    <Group gap={6} data-testid="usual-meals-day">
      <IconToolsKitchen2 size={16} color="var(--mantine-color-orange-6)" />
      <Text size="sm" fw={600}>
        {t('usualMeals.title')}
      </Text>
      {usualMeals.map((usual) => {
        const { meal, mealEntryId } = usual;
        const entry = mealEntryId ? entries.get(mealEntryId) : undefined;
        return entry ? (
          <Button
            key={meal.id}
            size="compact-sm"
            variant="light"
            color="orange"
            leftSection={<IconCheck size={14} />}
            onClick={() => onEdit({ kind: 'meal', entry })}
            aria-label={t('usualMeals.entered', { name: meal.name, time: timeOf(entry.timestamp) })}
          >
            {meal.name} {timeOf(entry.timestamp)}
          </Button>
        ) : (
          <Button
            key={meal.id}
            size="compact-sm"
            variant="default"
            leftSection={<IconPlus size={14} />}
            loading={enter.isPending && enter.variables?.id === meal.id}
            onClick={() => add(usual)}
            aria-label={t('usualMeals.enter', { name: meal.name })}
          >
            {meal.name}
          </Button>
        );
      })}
    </Group>
  );
}
