import { ActionIcon, Button, Grid, Group, Kbd, Paper, SimpleGrid, Skeleton, Stack, Text, Tooltip } from '@mantine/core';
import { DatePickerInput } from '@mantine/dates';
import { useHotkeys } from '@mantine/hooks';
import {
  IconAlertTriangle,
  IconCalendar,
  IconChevronLeft,
  IconChevronRight,
  IconCup,
  IconHeartbeat,
  IconPill,
  IconStethoscope,
  IconTag,
  IconToolsKitchen2,
  IconZzz,
} from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useDay, type EntryKind } from '../../api/hooks';
import type { DayDetailDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { formatDateLong, ISO, shiftDate, today } from '../../lib/dates';
import type { JournalSearch } from '../../router';
import { CheckInPanel } from './CheckInPanel';
import { DayLabsCard } from '../labs/LinkedCards';
import { EntryModal, type EditTarget } from './EntryModal';
import { TrialDay, TrialResults } from '../trials/TrialDay';
import { MonthHeatmap } from './MonthHeatmap';
import { Timeline } from './Timeline';

const QUICK_ADD: { kind: EntryKind; icon: typeof IconCup; key: string }[] = [
  { kind: 'drink', icon: IconCup, key: '1' },
  { kind: 'meal', icon: IconToolsKitchen2, key: '2' },
  { kind: 'medication', icon: IconPill, key: '3' },
  { kind: 'tag', icon: IconTag, key: '4' },
  { kind: 'night', icon: IconZzz, key: '5' },
  { kind: 'symptom', icon: IconStethoscope, key: '6' },
  { kind: 'episode', icon: IconAlertTriangle, key: '7' },
  { kind: 'vital', icon: IconHeartbeat, key: '8' },
];

export function JournalPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as JournalSearch;
  const todayIso = today();
  const date = search.date && search.date <= todayIso ? search.date : todayIso;
  const [month, setMonth] = useState(date.slice(0, 7));
  const [target, setTarget] = useState<EditTarget | null>(null);
  const day = useDay(date);
  const catalog = useCatalog();

  useEffect(() => setMonth(date.slice(0, 7)), [date]);

  useEffect(() => {
    if (search.add) {
      setTarget({ kind: search.add });
      void navigate({ to: '/journal', search: { date: search.date }, replace: true });
    }
  }, [search.add, search.date, navigate]);

  const setDate = (next: string) => {
    if (next > todayIso) return;
    void navigate({ to: '/journal', search: { date: next === todayIso ? undefined : next } });
  };

  useHotkeys([
    ...QUICK_ADD.map(({ key, kind }) => [key, () => setTarget({ kind })] as [string, () => void]),
    ['ArrowLeft', () => setDate(shiftDate(date, -1))],
    ['ArrowRight', () => setDate(shiftDate(date, 1))],
    ['h', () => setDate(todayIso)],
  ]);

  const locale = currentLocale();

  return (
    <>
      <PageHeader
        title={t('journal.title')}
        subtitle={t('journal.shortcuts')}
        right={
          <Group gap="xs">
            {QUICK_ADD.map(({ kind, icon: Icon, key }) => (
              <Tooltip key={kind} label={<Group gap={4}>{t(`journal.${kind}`)} <Kbd size="xs">{key}</Kbd></Group>}>
                <Button variant="light" leftSection={<Icon size={18} />} onClick={() => setTarget({ kind })}>
                  {t(`journal.${kind}`)}
                </Button>
              </Tooltip>
            ))}
          </Group>
        }
      />

      <Grid gap="lg">
        <Grid.Col span={{ base: 12, md: 5, lg: 4 }}>
          <Stack gap="lg">
            <Paper className="mcas-card" p="sm">
              <Group justify="space-between" wrap="nowrap">
                <ActionIcon variant="subtle" size="lg" onClick={() => setDate(shiftDate(date, -1))} aria-label={t('common.previousDay')}>
                  <IconChevronLeft size={20} />
                </ActionIcon>
                <DatePickerInput
                  value={date}
                  onChange={(value) => value && setDate(dayjs(value).format(ISO))}
                  maxDate={todayIso}
                  valueFormatter={({ date: value }) => (value ? formatDateLong(dayjs(value as string).format(ISO), locale) : '')}
                  leftSection={<IconCalendar size={16} />}
                  variant="unstyled"
                  styles={{ input: { fontWeight: 700, textAlign: 'center' } }}
                  aria-label={t('common.date')}
                />
                <ActionIcon
                  variant="subtle"
                  size="lg"
                  disabled={date >= todayIso}
                  onClick={() => setDate(shiftDate(date, 1))}
                  aria-label={t('common.nextDay')}
                >
                  <IconChevronRight size={20} />
                </ActionIcon>
              </Group>
              {date !== todayIso && (
                <Group justify="center" mt={4}>
                  <Button size="compact-xs" variant="subtle" onClick={() => setDate(todayIso)}>
                    {t('common.today')}
                  </Button>
                </Group>
              )}
            </Paper>
            <MonthHeatmap month={month} selected={date} onSelect={setDate} onMonthChange={setMonth} />
            {day.data && <DayStats day={day.data} />}
          </Stack>
        </Grid.Col>
        <Grid.Col span={{ base: 12, md: 7, lg: 8 }}>
          {day.isLoading || !catalog.data ? (
            <Stack>
              <Skeleton h={260} radius="lg" />
              <Skeleton h={200} radius="lg" />
            </Stack>
          ) : (
            <Stack gap="lg">
              {(day.data?.trials ?? []).map((item) => (
                <TrialDay key={item.trial.id} item={item} catalog={catalog.data} />
              ))}
              {date === todayIso && <TrialResults catalog={catalog.data} />}
              <CheckInPanel
                key={date}
                date={date}
                log={day.data?.dailyLog ?? null}
                usualMeals={day.data?.usualMeals ?? []}
                onAddSymptom={() => setTarget({ kind: 'symptom' })}
              />
              {day.data && <Timeline day={day.data} catalog={catalog.data} onEdit={setTarget} />}
              {day.data && <DayLabsCard day={day.data} />}
            </Stack>
          )}
        </Grid.Col>
      </Grid>

      <EntryModal date={date} target={target} onClose={() => setTarget(null)} />
    </>
  );
}

function DayStats({ day }: { day: DayDetailDto }) {
  const { t } = useTranslation();
  const fluidDay = day.drinks.filter((d) => !d.isNight).reduce((sum, d) => sum + d.volumeMl, 0);
  const fluidNight =
    day.drinks.filter((d) => d.isNight).reduce((sum, d) => sum + d.volumeMl, 0) +
    day.nightEntries.reduce((sum, n) => sum + (n.drinkVolumeMl ?? 0), 0);
  const stats = [
    { label: t('journal.fluidTotal'), value: `${fluidDay + fluidNight} ml`, hint: `${t('journal.fluidDay')} ${fluidDay} · ${t('journal.fluidNight')} ${fluidNight}` },
    { label: t('journal.meals'), value: String(day.meals.length) },
    { label: t('journal.wakes'), value: String(day.nightEntries.length) },
  ];
  return (
    <SimpleGrid cols={3} spacing="sm">
      {stats.map((stat) => (
        <Paper key={stat.label} className="mcas-card" p="sm">
          <Text size="xs" c="dimmed">
            {stat.label}
          </Text>
          <Text fw={700} size="lg">
            {stat.value}
          </Text>
          {stat.hint && (
            <Text size="10px" c="dimmed">
              {stat.hint}
            </Text>
          )}
        </Paper>
      ))}
    </SimpleGrid>
  );
}
