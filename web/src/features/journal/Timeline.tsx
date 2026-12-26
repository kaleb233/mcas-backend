import { Badge, Group, Paper, Stack, Text, ThemeIcon, Title } from '@mantine/core';
import {
  IconAlertTriangle,
  IconCup,
  IconFlask2,
  IconHeartbeat,
  IconPill,
  IconStethoscope,
  IconTag,
  IconToolsKitchen2,
  IconWalk,
  IconZzz,
} from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import type { KeyboardEvent, ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useChallenges } from '../../api/hooks';
import type { CatalogDto, DayDetailDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { TAG_CATEGORY_COLORS } from '../../lib/colors';
import { timeOf } from '../../lib/dates';
import { GRADE_COLORS, ORGAN_COLORS, symptomName } from '../../lib/symptoms';
import { trialName } from '../../lib/trials';
import { formatVitals, OVERALL_COLORS } from '../../lib/vitals';
import type { EditTarget } from './EntryModal';
import { useStandingDay } from './StandingDay';
import { UsualMealsDay } from './UsualMealsDay';

interface Item {
  key: string;
  time: number;
  icon: ReactNode;
  color: string;
  title: ReactNode;
  details?: ReactNode;
  target: EditTarget | null;
  /** Opens a page instead of the edit dialog. */
  open?: () => void;
  /** Still to come: in grey. */
  later?: boolean;
}

export function Timeline({ day, catalog, onEdit }: { day: DayDetailDto; catalog: CatalogDto; onEdit: (target: EditTarget) => void }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  const challenges = useChallenges();
  const standing = useStandingDay(day, catalog);
  const challengeSteps = new Map<string, number>();
  for (const challenge of challenges.data ?? []) {
    challenge.steps.forEach((step, index) => step.mealEntryId && challengeSteps.set(step.mealEntryId, index + 1));
  }
  const containers = new Map(catalog.containers.map((c) => [c.id, c]));
  const foods = new Map(catalog.foods.map((f) => [f.id, f]));
  const meds = new Map(catalog.medications.map((m) => [m.id, m]));
  const tags = new Map(catalog.tags.map((tag) => [tag.id, tag]));
  const symptomDefs = new Map(catalog.symptoms.map((s) => [s.id, s]));

  const items: Item[] = [
    ...standing.rows.map((row) => ({ ...row, target: null })),
    ...day.drinks.map((drink) => ({
      key: `d-${drink.id}`,
      time: drink.timestamp,
      icon: <IconCup size={18} />,
      color: 'blue',
      title: `${drink.volumeMl} ml`,
      details: [drink.containerId ? containers.get(drink.containerId)?.name : null, drink.isNight ? t('trends.night') : null, drink.comment]
        .filter(Boolean)
        .join(' · '),
      target: { kind: 'drink', entry: drink } as EditTarget,
    })),
    ...day.meals.map((meal) => ({
      key: `m-${meal.id}`,
      time: meal.timestamp,
      icon: <IconToolsKitchen2 size={18} />,
      color: 'orange',
      title: (
        <Group gap={6}>
          <span>{meal.foodIds.map((id) => foods.get(id)?.name ?? '?').join(', ') || t('journal.meal')}</span>
          {meal.preparation && (
            <Badge size="xs" variant="light" color={meal.preparation === 'LEFTOVER' ? 'red' : 'gray'}>
              {t(`entry.preparations.${meal.preparation}`)}
            </Badge>
          )}
          {challengeSteps.has(meal.id) && (
            <Badge size="xs" variant="light" color="blue" leftSection={<IconFlask2 size={10} />}>
              {t('challenges.journalBadge', { n: challengeSteps.get(meal.id) })}
            </Badge>
          )}
        </Group>
      ),
      details: [t(`entry.sizes.${meal.size}`, { defaultValue: meal.size }), meal.comment].filter(Boolean).join(' · '),
      target: { kind: 'meal', entry: meal } as EditTarget,
    })),
    // A food that is tried counts as eaten without an entry.
    ...(day.trials ?? [])
      .filter((item) => item.timestamp !== null)
      .map((item) => ({
        key: `f-${item.trial.id}`,
        time: item.timestamp ?? 0,
        icon: <IconToolsKitchen2 size={18} />,
        color: 'orange',
        title: (
          <Group gap={6}>
            <span>{trialName(item.trial, catalog, t, locale)}</span>
            <Badge size="xs" variant="light" color="teal" leftSection={<IconFlask2 size={10} />}>
              {t('trials.badge')}
            </Badge>
          </Group>
        ),
        details: [item.trial.amount, t('trials.day.done.FOOD')].filter(Boolean).join(' · '),
        target: null,
        open: () => void navigate({ to: '/trials/$trialId', params: { trialId: item.trial.id } }),
      })),
    ...day.medications.map((entry) => {
      const med = meds.get(entry.medicationDefId);
      return {
        key: `x-${entry.id}`,
        time: entry.timestamp,
        icon: <IconPill size={18} />,
        color: 'grape',
        title: `${med?.name ?? '?'}${entry.dose !== null ? ` ${entry.dose.toLocaleString()} ${med?.unit ?? ''}` : ''}`,
        details: entry.comment ?? undefined,
        target: { kind: 'medication', entry } as EditTarget,
      };
    }),
    ...day.dayTags
      .filter((tag) => tag.timestamp !== null)
      .map((dayTag) => {
        const tag = tags.get(dayTag.tagId);
        return {
          key: `t-${dayTag.id}`,
          time: dayTag.timestamp ?? 0,
          icon: <IconTag size={18} />,
          color: TAG_CATEGORY_COLORS[tag?.category ?? 'OTHER'] ?? 'gray',
          title: tag?.name ?? '?',
          details: [tag ? t(`tagCategory.${tag.category}`, { defaultValue: tag.category }) : null, dayTag.comment].filter(Boolean).join(' · '),
          target: { kind: 'tag', entry: dayTag } as EditTarget,
        };
      }),
    ...day.symptoms.map((entry) => {
      const def = symptomDefs.get(entry.symptomDefId);
      return {
        key: `s-${entry.id}`,
        time: entry.timestamp,
        icon: <IconStethoscope size={18} />,
        color: ORGAN_COLORS[def?.organSystem ?? 'OTHER'] ?? 'gray',
        title: `${symptomName(def, t)} · ${t(`symptom.severities.${entry.severity}`)}`,
        details: [entry.timeApprox ? t('symptom.timeApprox') : null, def ? t(`organ.${def.organSystem}`) : null, entry.comment]
          .filter(Boolean)
          .join(' · '),
        target: { kind: 'symptom', entry } as EditTarget,
      };
    }),
    ...day.episodes.map((episode) => ({
      key: `e-${episode.id}`,
      time: episode.startTime,
      icon: <IconAlertTriangle size={18} />,
      color: GRADE_COLORS[episode.grade] ?? 'red',
      title: t(`reaction.grades.${episode.grade}`),
      details: [
        `${timeOf(episode.startTime)}–${episode.endTime ? timeOf(episode.endTime) : t('reaction.ongoing')}`,
        episode.comment,
      ]
        .filter(Boolean)
        .join(' · '),
      target: { kind: 'episode', entry: episode } as EditTarget,
    })),
    ...day.nightEntries.map((night) => ({
      key: `n-${night.id}`,
      time: night.wakeTime,
      icon: <IconZzz size={18} />,
      color: 'indigo',
      title: `${t('journal.wokeUp')}${night.drinkVolumeMl ? ` · ${night.drinkVolumeMl} ml` : ''}`,
      details: night.comment ?? undefined,
      target: { kind: 'night', entry: night } as EditTarget,
    })),
    ...day.vitals.map((vital) => ({
      key: `v-${vital.id}`,
      time: vital.timestamp,
      icon: <IconHeartbeat size={18} />,
      color: 'pink',
      title: `${formatVitals(vital, t, locale)} (${t(`vitals.positionsInline.${vital.position}`)})`,
      details: vital.comment ?? undefined,
      target: { kind: 'vital', entry: vital } as EditTarget,
    })),
    ...day.standTests.map((item) => ({
      key: `st-${item.test.id}`,
      time: item.test.startTime,
      icon: <IconWalk size={18} />,
      color: 'pink',
      title: (
        <Group gap={6}>
          <span>{t(`standTest.protocols.${item.test.protocol}`)}</span>
          <Badge size="xs" variant="light" color={OVERALL_COLORS[item.overall] ?? 'gray'}>
            {t(`standTest.overallShort.${item.overall}`)}
          </Badge>
          {item.discussWithDoctor && (
            <Badge size="xs" variant="light" color="red">
              {t('standTest.doctor')}
            </Badge>
          )}
        </Group>
      ),
      details: [t(`standTest.statuses.${item.test.status}`), item.test.comment].filter(Boolean).join(' · '),
      target: null,
      open: () => void navigate({ to: '/vitals/stand-tests/$testId', params: { testId: item.test.id } }),
    })),
  ].sort((a, b) => a.time - b.time);
  const activate = (item: Item) => (item.open ? item.open() : item.target && onEdit(item.target));

  const untimed = day.dayTags.filter((tag) => tag.timestamp === null);

  return (
    <Paper className="mcas-card" p="lg">
      <Stack gap="sm">
        <Title order={4}>{t('journal.timeline')}</Title>
        {standing.notes}
        <UsualMealsDay date={day.date} usualMeals={day.usualMeals ?? []} meals={day.meals} onEdit={onEdit} />
        {untimed.length > 0 && (
          <Group gap="xs">
            <Text size="sm" c="dimmed">
              {t('journal.untimedTags')}:
            </Text>
            {untimed.map((dayTag) => {
              const tag = tags.get(dayTag.tagId);
              return (
                <Badge
                  key={dayTag.id}
                  variant="light"
                  color={TAG_CATEGORY_COLORS[tag?.category ?? 'OTHER']}
                  style={{ cursor: 'pointer' }}
                  onClick={() => onEdit({ kind: 'tag', entry: dayTag })}
                >
                  {tag?.name ?? '?'}
                </Badge>
              );
            })}
          </Group>
        )}
        {items.length === 0 && untimed.length === 0 && (
          <Text c="dimmed" py="md">
            {t('journal.emptyDay')}
          </Text>
        )}
        <Stack gap={2}>
          {items.map((item) => {
            // The medications of a row are its buttons, one each.
            const act = item.open || item.target ? { className: 'mcas-timeline-item', role: 'button', tabIndex: 0, onClick: () => activate(item), onKeyDown: (event: KeyboardEvent) => event.key === 'Enter' && activate(item) } : {};
            return (
              <Group key={item.key} gap="sm" p={8} wrap="nowrap" {...act}>
                <Text size="sm" fw={600} w={44} c={item.later ? 'dimmed' : undefined} style={{ fontVariantNumeric: 'tabular-nums' }}>
                  {timeOf(item.time)}
                </Text>
                <ThemeIcon variant="light" color={item.color} radius="xl" size={32}>
                  {item.icon}
                </ThemeIcon>
                <Stack gap={0} style={{ minWidth: 0 }}>
                  <Text size="sm" fw={600} component="div">
                    {item.title}
                  </Text>
                  {item.details && (
                    <Text size="xs" c="dimmed" truncate>
                      {item.details}
                    </Text>
                  )}
                </Stack>
              </Group>
            );
          })}
        </Stack>
      </Stack>
      {standing.dialogs}
    </Paper>
  );
}
