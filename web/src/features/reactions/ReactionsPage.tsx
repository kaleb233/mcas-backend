import {
  Badge,
  Button,
  Grid,
  Group,
  Paper,
  SegmentedControl,
  Stack,
  Text,
  ThemeIcon,
  Title,
  Tooltip,
  UnstyledButton,
} from '@mantine/core';
import { IconAlertTriangle, IconCup, IconEdit, IconHeartbeat, IconPill, IconPlus, IconTag, IconToolsKitchen2, IconZzz } from '@tabler/icons-react';
import { useState, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useEpisodes, useSaveEntry, useTimeline } from '../../api/hooks';
import type { CatalogDto, EpisodeDto, EpisodeSummaryDto, TimelineDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { TAG_CATEGORY_COLORS } from '../../lib/colors';
import { formatDateShort, shiftDate, timeOf, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { byPlan, isDifferent } from '../../lib/standing';
import { ORGAN_COLORS, symptomName } from '../../lib/symptoms';
import { trialName } from '../../lib/trials';
import { formatVitals } from '../../lib/vitals';
import { EntryModal, type EditTarget } from '../journal/EntryModal';
import { GradeBadge, LabChecklist } from '../journal/SymptomForms';
import { ReactionLabsCard } from '../labs/LinkedCards';
import type { ReactionsSearch } from '../../router';
import { useSearch } from '@tanstack/react-router';

const HOUR = 60 * 60 * 1000;
type Range = '90' | '365' | 'all';

export function ReactionsPage() {
  const { t } = useTranslation();
  const [range, setRange] = useState<Range>('365');
  const to = today();
  const from = range === 'all' ? '2000-01-01' : shiftDate(to, -Number(range));
  const episodes = useEpisodes(from, to);
  const catalog = useCatalog();
  const search = useSearch({ strict: false }) as ReactionsSearch;
  const [selectedId, setSelectedId] = useState<string | null>(search.episode ?? null);
  const [editing, setEditing] = useState<{ date: string; target: EditTarget } | null>(null);

  const list = episodes.data ?? [];
  const selected = list.find((item) => item.episode.id === selectedId) ?? list[0];

  return (
    <>
      <PageHeader
        title={t('reaction.title')}
        subtitle={t('reaction.subtitle')}
        right={
          <Group gap="sm">
            <SegmentedControl
              value={range}
              onChange={(value) => setRange(value as Range)}
              data={[
                { value: '90', label: t('reaction.range90') },
                { value: '365', label: t('reaction.range365') },
                { value: 'all', label: t('reaction.rangeAll') },
              ]}
            />
            <Button leftSection={<IconPlus size={18} />} onClick={() => setEditing({ date: today(), target: { kind: 'episode' } })}>
              {t('reaction.new')}
            </Button>
          </Group>
        }
      />
      {list.length === 0 && !episodes.isLoading ? (
        <Paper className="mcas-card" p="xl">
          <Text c="dimmed">{t('reaction.empty')}</Text>
        </Paper>
      ) : (
        <Grid gap="lg">
          <Grid.Col span={{ base: 12, md: 5 }}>
            <Stack gap="sm">
              {list.map((item) => (
                <EpisodeCard
                  key={item.episode.id}
                  item={item}
                  catalog={catalog.data}
                  active={item.episode.id === selected?.episode.id}
                  onClick={() => setSelectedId(item.episode.id)}
                />
              ))}
            </Stack>
          </Grid.Col>
          <Grid.Col span={{ base: 12, md: 7 }}>
            {selected && catalog.data && (
              <EpisodeDetail
                key={selected.episode.id}
                item={selected}
                catalog={catalog.data}
                onEdit={() => setEditing({ date: selected.episode.date, target: { kind: 'episode', entry: selected.episode } })}
              />
            )}
          </Grid.Col>
        </Grid>
      )}
      <EntryModal date={editing?.date ?? today()} target={editing?.target ?? null} onClose={() => setEditing(null)} />
    </>
  );
}

function EpisodeCard({
  item,
  catalog,
  active,
  onClick,
}: {
  item: EpisodeSummaryDto;
  catalog?: CatalogDto;
  active: boolean;
  onClick: () => void;
}) {
  const { t } = useTranslation();
  const episode = item.episode;
  const symptoms = new Map(catalog?.symptoms.map((s) => [s.id, s]) ?? []);
  const foods = new Map(catalog?.foods.map((f) => [f.id, f.name]) ?? []);
  return (
    <UnstyledButton onClick={onClick}>
      <Paper
        className="mcas-card"
        p="md"
        style={{ borderColor: active ? 'var(--mantine-primary-color-filled)' : undefined, borderWidth: active ? 2 : 1 }}
      >
        <Group justify="space-between" mb={6} wrap="nowrap">
          <Text fw={700}>
            {formatDateShort(episode.date, currentLocale())} · {timeOf(episode.startTime)}
            {episode.endTime ? `–${timeOf(episode.endTime)}` : ''}
          </Text>
          <GradeBadge grade={episode.grade} />
        </Group>
        <Group gap={4}>
          {item.symptomDefIds.map((id) => (
            <Badge key={id} size="sm" variant="light" color={ORGAN_COLORS[symptoms.get(id)?.organSystem ?? 'OTHER']}>
              {symptomName(symptoms.get(id), t)}
            </Badge>
          ))}
          {episode.suspectedFoodIds.map((id) => (
            <Badge key={id} size="sm" variant="outline" color="red">
              {foods.get(id) ?? '?'}
            </Badge>
          ))}
        </Group>
      </Paper>
    </UnstyledButton>
  );
}

function EpisodeDetail({ item, catalog, onEdit }: { item: EpisodeSummaryDto; catalog: CatalogDto; onEdit: () => void }) {
  const { t } = useTranslation();
  const [hours, setHours] = useState('72');
  const episode = item.episode;
  const end = episode.endTime ?? episode.startTime + 6 * HOUR;
  const timeline = useTimeline(episode.startTime - Number(hours) * HOUR, end);
  const save = useSaveEntry('episode');

  const toggleSuspect = async (field: 'suspectedFoodIds' | 'suspectedTagIds', id: string) => {
    const current = episode[field];
    const next = current.includes(id) ? current.filter((x) => x !== id) : [...current, id];
    try {
      await save.mutateAsync({
        id: episode.id,
        input: {
          date: episode.date,
          startTime: episode.startTime,
          endTime: episode.endTime,
          grade: episode.grade,
          suspectedFoodIds: field === 'suspectedFoodIds' ? next : episode.suspectedFoodIds,
          suspectedTagIds: field === 'suspectedTagIds' ? next : episode.suspectedTagIds,
          comment: episode.comment,
          baseRev: episode.rev,
        },
      });
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <Stack gap="lg">
      <Paper className="mcas-card" p="lg">
        <Group justify="space-between" mb="sm">
          <Group gap="sm">
            <ThemeIcon color="red" variant="light" radius="xl" size={36}>
              <IconAlertTriangle size={20} />
            </ThemeIcon>
            <div>
              <Title order={4}>
                {formatDateShort(episode.date, currentLocale())} · {timeOf(episode.startTime)}
                {episode.endTime ? `–${timeOf(episode.endTime)}` : ` (${t('reaction.ongoing')})`}
              </Title>
              {episode.comment && (
                <Text size="sm" c="dimmed">
                  {episode.comment}
                </Text>
              )}
            </div>
          </Group>
          <Group gap="xs">
            <GradeBadge grade={episode.grade} />
            <Button size="xs" variant="light" leftSection={<IconEdit size={14} />} onClick={onEdit}>
              {t('common.edit')}
            </Button>
          </Group>
        </Group>
        {episode.grade >= 3 && <LabChecklist />}
      </Paper>

      <ReactionLabsCard episode={episode} />

      <Paper className="mcas-card" p="lg">
        <Group justify="space-between" mb="xs">
          <Title order={5}>{t('reaction.history')}</Title>
          <SegmentedControl size="xs" value={hours} onChange={setHours} data={['24', '48', '72']} />
        </Group>
        <Text size="xs" c="dimmed" mb="sm">
          {t('reaction.historyRange', { hours })} · {t('reaction.suspectsHint')}
        </Text>
        {timeline.data && (
          <History
            timeline={timeline.data}
            episode={episode}
            catalog={catalog}
            onToggle={(field, id) => void toggleSuspect(field, id)}
          />
        )}
      </Paper>
    </Stack>
  );
}

interface HistoryRow {
  key: string;
  time: number;
  icon: ReactNode;
  color: string;
  content: ReactNode;
}

function History({
  timeline,
  episode,
  catalog,
  onToggle,
}: {
  timeline: TimelineDto;
  episode: EpisodeDto;
  catalog: CatalogDto;
  onToggle: (field: 'suspectedFoodIds' | 'suspectedTagIds', id: string) => void;
}) {
  const { t } = useTranslation();
  const foods = new Map(catalog.foods.map((f) => [f.id, f]));
  const tags = new Map(catalog.tags.map((tag) => [tag.id, tag]));
  const meds = new Map(catalog.medications.map((m) => [m.id, m]));
  const symptoms = new Map(catalog.symptoms.map((s) => [s.id, s]));
  const shifted = new Set(timeline.shiftedNightIds);
  const standing = timeline.standing ?? [];
  const trials = timeline.trials ?? [];
  // Of the days in this time the last one tells how long it had been going on.
  const tried = [...new Map(trials.filter((item) => item.done).map((item) => [item.trial.id, item])).values()];
  const doseOf = (dose: number | null, medicationId: string) => (dose === null ? '' : `${dose.toLocaleString(currentLocale())} ${meds.get(medicationId)?.unit ?? ''}`.trim());

  const relative = (time: number) => {
    const diff = (episode.startTime - time) / HOUR;
    if (diff <= 0) return t('reaction.during');
    return t('reaction.hoursBefore', { value: diff < 10 ? diff.toFixed(1).replace('.0', '') : Math.round(diff) });
  };

  const rows: HistoryRow[] = [
    ...timeline.meals.map((meal) => ({
      key: `m-${meal.id}`,
      time: meal.timestamp,
      icon: <IconToolsKitchen2 size={16} />,
      color: 'orange',
      content: (
        <Group gap={4}>
          {meal.preparation === 'LEFTOVER' && (
            <Badge size="xs" color="red" variant="light">
              {t('reaction.flagLeftover')}
            </Badge>
          )}
          {meal.foodIds.map((id) => {
            const food = foods.get(id);
            const suspected = episode.suspectedFoodIds.includes(id);
            const flags = [
              food?.isHistamineRich ? t('reaction.flagHistamine') : null,
              food?.isLiberator ? t('reaction.flagLiberator') : null,
              food?.tolerance === 'AVOID' ? t('reaction.flagAvoid') : null,
            ].filter(Boolean);
            return (
              <Tooltip key={id} label={flags.join(' · ')} disabled={flags.length === 0}>
                <Badge
                  size="md"
                  variant={suspected ? 'filled' : flags.length ? 'light' : 'default'}
                  color={suspected ? 'red' : flags.length ? 'orange' : 'gray'}
                  style={{ cursor: 'pointer' }}
                  onClick={() => onToggle('suspectedFoodIds', id)}
                >
                  {food?.name ?? '?'}
                </Badge>
              </Tooltip>
            );
          })}
        </Group>
      ),
    })),
    // A food that is tried counts as eaten without an entry.
    ...trials
      .filter((item) => item.timestamp !== null)
      .map((item) => {
        const id = item.trial.foodItemId ?? '';
        const suspected = episode.suspectedFoodIds.includes(id);
        return {
          key: `f-${item.trial.id}-${item.date}`,
          time: item.timestamp ?? 0,
          icon: <IconToolsKitchen2 size={16} />,
          color: 'orange',
          content: (
            <Badge size="md" variant={suspected ? 'filled' : 'light'} color={suspected ? 'red' : 'teal'} style={{ cursor: 'pointer' }} onClick={() => onToggle('suspectedFoodIds', id)}>
              {foods.get(id)?.name ?? '?'} · {t('trials.badge')}
            </Badge>
          ),
        };
      }),
    ...timeline.dayTags
      .filter((dayTag) => dayTag.timestamp !== null)
      .map((dayTag) => {
        const tag = tags.get(dayTag.tagId);
        const isSymptom = tag?.category === 'SYMPTOM';
        const suspected = episode.suspectedTagIds.includes(dayTag.tagId);
        return {
          key: `t-${dayTag.id}`,
          time: dayTag.timestamp ?? 0,
          icon: <IconTag size={16} />,
          color: TAG_CATEGORY_COLORS[tag?.category ?? 'OTHER'] ?? 'gray',
          content: (
            <Badge
              variant={suspected ? 'filled' : 'light'}
              color={suspected ? 'red' : TAG_CATEGORY_COLORS[tag?.category ?? 'OTHER']}
              style={{ cursor: isSymptom ? 'default' : 'pointer' }}
              onClick={() => !isSymptom && onToggle('suspectedTagIds', dayTag.tagId)}
            >
              {tag?.name ?? '?'}
            </Badge>
          ),
        };
      }),
    ...timeline.medications.map((entry) => ({
      key: `x-${entry.id}`,
      time: entry.timestamp,
      icon: <IconPill size={16} />,
      color: 'grape',
      content: (
        <Text size="sm">
          {meds.get(entry.medicationDefId)?.name ?? '?'}
          {entry.dose !== null ? ` ${entry.dose} ${meds.get(entry.medicationDefId)?.unit ?? ''}` : ''}
        </Text>
      ),
    })),
    // What counts by itself is one line below; here is only what was different, for that may matter.
    ...standing.filter(isDifferent).map((intake) => ({
      key: `p-${intake.scheduleId}-${intake.timestamp}`,
      time: intake.timestamp,
      icon: <IconPill size={16} />,
      color: 'orange',
      content: (
        <Text size="sm" fw={600} c="var(--mcas-notice)">
          {meds.get(intake.medicationDefId)?.name ?? '?'}{' '}
          {intake.taken
            ? t('standing.instead', { dose: doseOf(intake.dose, intake.medicationDefId), planned: doseOf(intake.plannedDose, intake.medicationDefId) })
            : t('standing.skipped')}
        </Text>
      ),
    })),
    ...timeline.symptoms.map((entry) => {
      const def = symptoms.get(entry.symptomDefId);
      return {
        key: `s-${entry.id}`,
        time: entry.timestamp,
        icon: <IconAlertTriangle size={16} />,
        color: ORGAN_COLORS[def?.organSystem ?? 'OTHER'] ?? 'red',
        content: (
          <Text size="sm" fw={600}>
            {symptomName(def, t)} · {t(`symptom.severities.${entry.severity}`)}
            {entry.timeApprox ? ` (${t('reaction.approxTime')})` : ''}
          </Text>
        ),
      };
    }),
    ...timeline.nightEntries.map((night) => ({
      key: `n-${night.id}`,
      time: night.wakeTime,
      icon: <IconZzz size={16} />,
      color: 'indigo',
      content: (
        <Text size="sm">
          {t('journal.wokeUp')}
          {night.drinkVolumeMl ? ` · ${night.drinkVolumeMl} ml` : ''}
          {shifted.has(night.id) && (
            <Text span size="xs" c="dimmed">
              {' '}
              ({t('reaction.shiftedNight')})
            </Text>
          )}
        </Text>
      ),
    })),
    ...timeline.vitals.map((vital) => ({
      key: `v-${vital.id}`,
      time: vital.timestamp,
      icon: <IconHeartbeat size={16} />,
      color: 'pink',
      content: <Text size="sm">{`${formatVitals(vital, t, currentLocale())} (${t(`vitals.positionsInline.${vital.position}`)})`}</Text>,
    })),
    ...timeline.drinks
      .filter((drink) => drink.comment)
      .map((drink) => ({
        key: `d-${drink.id}`,
        time: drink.timestamp,
        icon: <IconCup size={16} />,
        color: 'blue',
        content: <Text size="sm">{`${drink.volumeMl} ml · ${drink.comment}`}</Text>,
      })),
  ].sort((a, b) => b.time - a.time);

  let lastDate = '';
  return (
    <Stack gap={4}>
      {tried.length > 0 && (
        <Text size="xs" c="dimmed">
          {t('trials.trial')}:{' '}
          {tried.map((item) => `${trialName(item.trial, catalog, t, currentLocale())} (${t('trials.dayOf', { day: item.day, days: item.days })})`).join(', ')}
        </Text>
      )}
      {standing.length > 0 && (
        <Text size="xs" c="dimmed">
          {t('standing.title')}:{' '}
          {byPlan(standing)
            .map((line) => {
              const planned = line.intakes.length;
              const taken = line.intakes.filter((intake) => intake.taken).length;
              const times = taken < planned ? t('standing.takenOf', { taken, planned }) : t('standing.times', { count: planned });
              return [meds.get(line.medicationId)?.name ?? '?', doseOf(line.dose, line.medicationId), `(${times})`].filter(Boolean).join(' ');
            })
            .join(', ')}
          {standing.some(isDifferent) ? '' : ` · ${t('standing.asPlanned')}`}
        </Text>
      )}
      {rows.map((row) => {
        const date = new Date(row.time).toDateString();
        const header = date !== lastDate;
        lastDate = date;
        return (
          <div key={row.key}>
            {header && (
              <Text size="xs" fw={700} c="dimmed" mt="sm" mb={4}>
                {new Intl.DateTimeFormat(currentLocale(), { weekday: 'long', day: 'numeric', month: 'long' }).format(row.time)}
              </Text>
            )}
            <Group gap="sm" wrap="nowrap" py={4} align="flex-start">
              <Text size="xs" c="dimmed" w={78} style={{ fontVariantNumeric: 'tabular-nums' }}>
                {timeOf(row.time)}
                <br />
                {relative(row.time)}
              </Text>
              <ThemeIcon variant="light" color={row.color} radius="xl" size={26}>
                {row.icon}
              </ThemeIcon>
              <div style={{ minWidth: 0 }}>{row.content}</div>
            </Group>
          </div>
        );
      })}
    </Stack>
  );
}
