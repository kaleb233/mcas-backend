import { Alert, Box, Button, Chip, Group, SegmentedControl, Stack, Text } from '@mantine/core';
import { IconCheck, IconInfoCircle, IconPencil } from '@tabler/icons-react';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useAnswerEvening, usePatchDailyLog } from '../../api/hooks';
import type { DailyLogDto, DayUsualMealDto, SeenUsualMealInput } from '../../api/types.gen';
import { today } from '../../lib/dates';
import { asUsual, dueMeals, isAnswered, isAsking, openMeals, RATING_FIELDS, type Ratings } from '../../lib/evening';
import { notifyError } from '../../lib/notify';
import { useNow } from '../../lib/useNow';

/**
 * How the day was apart from the energy (ADR 0024): one click if it was like most, otherwise only what was different.
 * Nothing is assumed about a day without an answer.
 */
export function EveningQuestion({
  date,
  log,
  usualMeals,
  onAddSymptom,
}: {
  date: string;
  log: DailyLogDto | null;
  usualMeals: DayUsualMealDto[];
  onAddSymptom: () => void;
}) {
  const { t } = useTranslation();
  const now = useNow();
  const [open, setOpen] = useState(false);
  const view = open ? 'form' : isAnswered(log) ? 'answer' : isAsking(date, now) ? 'question' : 'later';

  // The button that was just used is gone with its view: the keyboard goes on here instead of at the top of the page.
  const box = useRef<HTMLDivElement>(null);
  const inside = useRef(false);
  useEffect(() => {
    if (inside.current && document.activeElement === document.body) box.current?.focus({ preventScroll: true });
  }, [view]);

  return (
    <Box
      ref={box}
      tabIndex={-1}
      style={{ outline: 'none' }}
      role="group"
      aria-label={t('evening.label')}
      onFocus={() => {
        inside.current = true;
      }}
      onBlur={(event) => {
        // Without a new target the focused element was removed, or the person clicked beside it.
        if (event.relatedTarget && !event.currentTarget.contains(event.relatedTarget)) inside.current = false;
      }}
    >
      {view === 'form' && <EveningForm date={date} log={log} usualMeals={usualMeals} now={now} onAddSymptom={onAddSymptom} onClose={() => setOpen(false)} />}
      {view === 'answer' && <EveningAnswer log={log} onChange={() => setOpen(true)} />}
      {view === 'question' && <Question date={date} log={log} due={dueMeals(usualMeals, date, now)} onDifferent={() => setOpen(true)} />}
      {view === 'later' && (
        <Button variant="subtle" size="compact-sm" leftSection={<IconPencil size={14} />} onClick={() => setOpen(true)}>
          {t('evening.later')}
        </Button>
      )}
    </Box>
  );
}

/** Each with the version the person sees here: an answer names what it is about, whatever happens meanwhile. */
const seen = (meals: DayUsualMealDto[]): SeenUsualMealInput[] => meals.map(({ meal }) => ({ id: meal.id, rev: meal.rev }));

function Question({ date, log, due, onDifferent }: { date: string; log: DailyLogDto | null; due: DayUsualMealDto[]; onDifferent: () => void }) {
  const { t } = useTranslation();
  const answer = useAnswerEvening(date);
  const yes = () => answer.mutate({ ...asUsual(log), usualMeals: seen(due), baseRev: log?.rev ?? 0 }, { onError: notifyError });
  return (
    <Panel>
      <Group justify="space-between" gap="md">
        <Stack gap={2} style={{ flex: '1 1 260px' }}>
          <Text fw={600}>{t('evening.question')}</Text>
          <Hint>{t('evening.hint')}</Hint>
          {due.length > 0 && <Hint>{t('evening.enters', { meals: due.map((item) => item.meal.name).join(', ') })}</Hint>}
        </Stack>
        <Group gap="sm" wrap="nowrap">
          <Button miw={84} loading={answer.isPending} onClick={yes}>
            {t('evening.yes')}
          </Button>
          <Button miw={84} variant="default" disabled={answer.isPending} onClick={onDifferent}>
            {t('evening.no')}
          </Button>
        </Group>
      </Group>
    </Panel>
  );
}

function Panel({ children }: { children: React.ReactNode }) {
  return (
    <Box p="md" style={{ borderRadius: 'var(--mantine-radius-md)', background: 'var(--mcas-surface-container)' }} data-testid="evening">
      {children}
    </Box>
  );
}

/** Smaller print that stays readable on the panel. */
function Hint({ children }: { children: React.ReactNode }) {
  return (
    <Text size="sm" c="var(--mcas-on-surface-variant)">
      {children}
    </Text>
  );
}

/** What was different, in words; nothing for a day like most. */
function differences(log: DailyLogDto | null, t: (key: string) => string): string[] {
  return RATING_FIELDS.filter((field) => log?.[field]).map((field) => t(`evening.different.${field}.${log?.[field]}`));
}

function EveningAnswer({ log, onChange }: { log: DailyLogDto | null; onChange: () => void }) {
  const { t } = useTranslation();
  const different = differences(log, t);
  return (
    <Group gap="xs" data-testid="evening">
      <IconCheck size={16} color="var(--mantine-primary-color-filled)" />
      <Text size="sm">
        <Text span fw={600} inherit>
          {different.length > 0 ? different.join(' · ') : t('evening.asUsual')}
        </Text>
        {different.length > 0 && ` · ${t('evening.restAsUsual')}`}
      </Text>
      <Button variant="subtle" size="compact-sm" onClick={onChange}>
        {t('evening.change')}
      </Button>
    </Group>
  );
}

function EveningForm({
  date,
  log,
  usualMeals,
  now,
  onAddSymptom,
  onClose,
}: {
  date: string;
  log: DailyLogDto | null;
  usualMeals: DayUsualMealDto[];
  now: number;
  onAddSymptom: () => void;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const answer = useAnswerEvening(date);
  const patch = usePatchDailyLog(date);
  const answered = isAnswered(log);
  const [ratings, setRatings] = useState<Ratings>(() => asUsual(log));
  // Answered elsewhere while the form is open: it says so, and saving replaces what it says then.
  const [opened] = useState(log);
  const elsewhere = !answer.isPending && !patch.isPending && RATING_FIELDS.some((field) => (log?.[field] ?? null) !== (opened?.[field] ?? null));
  // What was taken out of the day was not eaten; what is not chosen in an answer given before is not offered twice.
  const meals = openMeals(usualMeals).filter((item) => !item.removed);
  const [eaten, setEaten] = useState<string[]>(() => (answered ? [] : dueMeals(usualMeals, date, now).map((item) => item.meal.id)));

  const save = () =>
    answer.mutate(
      { ...ratings, usualMeals: seen(meals.filter((item) => eaten.includes(item.meal.id))), baseRev: log?.rev ?? 0 },
      { onSuccess: onClose, onError: notifyError },
    );

  return (
    <Panel>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          save();
        }}
      >
        <Stack gap="md">
          <Stack gap={2}>
            <Text fw={600}>{t('evening.title')}</Text>
            <Hint>{t('evening.against')}</Hint>
          </Stack>
          {elsewhere && (
            <Alert color="blue" icon={<IconInfoCircle size={18} />}>
              {answered ? t('evening.elsewhere', { answer: differences(log, t).join(' · ') || t('evening.asUsual') }) : t('evening.elsewhereCleared')}
            </Alert>
          )}
          <Stack gap="xs">
            {RATING_FIELDS.map((field) => (
              <Group key={field} gap="sm" role="group" aria-label={fieldName(field, date, t)}>
                <Text size="sm" fw={500} w={110}>
                  {fieldName(field, date, t)}
                </Text>
                <SegmentedControl
                  value={String(ratings[field])}
                  onChange={(value) => setRatings({ ...ratings, [field]: Number(value) })}
                  data={['-1', '0', '1'].map((value) => ({ value, label: t(`evening.values.${field}.${value}`) }))}
                  style={{ flex: '1 1 260px', maxWidth: 420, background: 'var(--mcas-surface-container-high)' }}
                />
              </Group>
            ))}
          </Stack>
          {ratings.complaints === 1 && (
            <Group gap="xs">
              <Hint>{t('evening.complaintsHint')}</Hint>
              <Button variant="light" size="compact-sm" onClick={onAddSymptom}>
                {t('evening.addSymptom')}
              </Button>
            </Group>
          )}
          {meals.length > 0 && (
            <Stack gap={6}>
              <Text size="sm" fw={500}>
                {t('evening.eaten')}
              </Text>
              <Chip.Group multiple value={eaten} onChange={setEaten}>
                <Group gap="xs">
                  {meals.map(({ meal }) => (
                    <Chip key={meal.id} value={meal.id} color="orange" variant="light">
                      {meal.name} · {meal.time}
                    </Chip>
                  ))}
                </Group>
              </Chip.Group>
              <Hint>{t('evening.eatenHint')}</Hint>
            </Stack>
          )}
          <Group justify="space-between">
            {answered ? (
              <Button
                variant="subtle"
                color="red"
                loading={patch.isPending}
                onClick={() => patch.mutate({ thirst: null, nightRating: null, complaints: null }, { onSuccess: onClose, onError: notifyError })}
              >
                {t('evening.clear')}
              </Button>
            ) : (
              <span />
            )}
            <Group gap="sm">
              <Button variant="default" onClick={onClose}>
                {t('common.cancel')}
              </Button>
              <Button type="submit" loading={answer.isPending}>
                {t('common.save')}
              </Button>
            </Group>
          </Group>
        </Stack>
      </form>
    </Panel>
  );
}

/** Seen on another day, "last night" would be the wrong one. */
function fieldName(field: (typeof RATING_FIELDS)[number], date: string, t: (key: string) => string): string {
  return field === 'nightRating' && date !== today() ? t('evening.nightBefore') : t(`evening.fields.${field}`);
}
