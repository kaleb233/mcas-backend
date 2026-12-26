import {
  Alert,
  Badge,
  Button,
  Chip,
  Group,
  List,
  MultiSelect,
  NumberInput,
  SegmentedControl,
  Select,
  Stack,
  Switch,
  Text,
  TextInput,
} from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { IconFirstAidKit } from '@tabler/icons-react';
import { useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useDay, useSaveEntry, useTimeline } from '../../api/hooks';
import type { EpisodeDto, SymptomEntryDto } from '../../api/types.gen';
import { shiftDate, timeOf, timestampAt } from '../../lib/dates';
import { GRADE_COLORS, nextSeverity, ORGAN_COLORS, ORGAN_SYSTEMS, symptomName } from '../../lib/symptoms';
import { triedFoods } from '../../lib/trials';
import type { FormProps } from './EntryModal';
import { defaultTime, FormActions, useSubmit } from './formParts';

const HOUR = 60 * 60 * 1000;

export function SymptomForm({ date, entry, catalog, onDone }: FormProps<SymptomEntryDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('symptom');
  const submit = useSubmit(onDone);
  const day = useDay(date);
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : defaultTime(date));
  const [approx, setApprox] = useState(entry?.timeApprox ?? false);
  const [picked, setPicked] = useState<Record<string, number>>(entry ? { [entry.symptomDefId]: entry.severity } : {});
  const [duration, setDuration] = useState<number | string>(entry?.durationMin ?? '');
  const [episodeId, setEpisodeId] = useState<string | null>(entry?.episodeId ?? null);
  const [comment, setComment] = useState(entry?.comment ?? '');

  const groups = useMemo(
    () =>
      ORGAN_SYSTEMS.map((organ) => ({
        organ,
        items: catalog.symptoms.filter((s) => s.organSystem === organ && (s.isActive || picked[s.id])),
      })).filter((group) => group.items.length > 0),
    [catalog.symptoms, picked],
  );

  const episodeOptions = (day.data?.episodes ?? []).map((episode) => ({
    value: episode.id,
    label: `${timeOf(episode.startTime)} · ${t(`reaction.grades.${episode.grade}`)}`,
  }));

  const selected = Object.entries(picked).filter(([, severity]) => severity > 0);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (!time || selected.length === 0) return;
        const base = {
          date,
          timestamp: timestampAt(date, time),
          timeApprox: approx,
          durationMin: duration === '' ? null : Number(duration),
          episodeId,
          comment: comment.trim() || null,
        };
        void submit(async () => {
          if (entry) {
            const [symptomDefId, severity] = selected[0];
            await save.mutateAsync({ id: entry.id, input: { ...base, symptomDefId, severity, baseRev: entry.rev } });
          } else {
            for (const [symptomDefId, severity] of selected) {
              await save.mutateAsync({ input: { ...base, symptomDefId, severity } });
            }
          }
        });
      }}
    >
      <Stack>
        {entry ? (
          <Group grow align="flex-end">
            <Select
              label={t('symptom.title')}
              data={groups.map((group) => ({
                group: t(`organ.${group.organ}`),
                items: group.items.map((s) => ({ value: s.id, label: symptomName(s, t) })),
              }))}
              value={selected[0]?.[0] ?? null}
              onChange={(id) => id && setPicked({ [id]: selected[0]?.[1] ?? 2 })}
              searchable
              allowDeselect={false}
            />
            <SegmentedControl
              value={String(selected[0]?.[1] ?? 2)}
              onChange={(value) => selected[0] && setPicked({ [selected[0][0]]: Number(value) })}
              data={['1', '2', '3'].map((value) => ({ value, label: t(`symptom.severities.${value}`) }))}
            />
          </Group>
        ) : (
          <Stack gap="xs">
            <Text size="xs" c="dimmed">
              {t('symptom.pickHint')}
            </Text>
            {groups.map((group) => (
              <Stack key={group.organ} gap={4}>
                <Text size="xs" fw={700} c="dimmed" tt="uppercase">
                  {t(`organ.${group.organ}`)}
                </Text>
                <Group gap={6}>
                  {group.items.map((symptom) => {
                    const severity = picked[symptom.id] ?? 0;
                    const color = ORGAN_COLORS[group.organ] ?? 'gray';
                    return (
                      <Button
                        key={symptom.id}
                        size="compact-sm"
                        radius="xl"
                        variant={severity === 0 ? 'default' : severity === 1 ? 'light' : 'filled'}
                        color={severity === 3 ? `${color}.8` : color}
                        aria-pressed={severity > 0}
                        onClick={() => setPicked((old) => ({ ...old, [symptom.id]: nextSeverity(old[symptom.id] ?? 0) }))}
                      >
                        {symptomName(symptom, t)}
                        {severity > 0 && ` · ${t(`symptom.severities.${severity}`)}`}
                      </Button>
                    );
                  })}
                </Group>
              </Stack>
            ))}
          </Stack>
        )}
        <Group grow align="flex-end">
          <TimeInput label={t('symptom.onset')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
          <NumberInput label={t('symptom.duration')} value={duration} onChange={setDuration} min={1} max={20160} step={15} />
        </Group>
        <Switch label={t('symptom.timeApprox')} checked={approx} onChange={(e) => setApprox(e.currentTarget.checked)} />
        {episodeOptions.length > 0 && (
          <Select
            label={t('symptom.episode')}
            data={episodeOptions}
            value={episodeId}
            onChange={setEpisodeId}
            clearable
            placeholder={t('symptom.noEpisode')}
          />
        )}
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        {!entry && selected.length === 0 && (
          <Text size="sm" c="dimmed">
            {t('symptom.nonePicked')}
          </Text>
        )}
        <FormActions kind="symptom" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

export function EpisodeForm({ date, entry, catalog, onDone }: FormProps<EpisodeDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('episode');
  const submit = useSubmit(onDone);
  const [start, setStart] = useState(entry ? timeOf(entry.startTime) : defaultTime(date));
  const [end, setEnd] = useState(entry?.endTime ? timeOf(entry.endTime) : '');
  const [grade, setGrade] = useState(String(entry?.grade ?? 2));
  const [foods, setFoods] = useState<string[]>(entry?.suspectedFoodIds ?? []);
  const [tags, setTags] = useState<string[]>(entry?.suspectedTagIds ?? []);
  const [comment, setComment] = useState(entry?.comment ?? '');

  const startTs = start ? timestampAt(date, start) : 0;
  const history = useTimeline(startTs - 24 * HOUR, startTs, startTs > 0);
  const tagById = useMemo(() => new Map(catalog.tags.map((tag) => [tag.id, tag])), [catalog.tags]);
  const foodById = useMemo(() => new Map(catalog.foods.map((food) => [food.id, food])), [catalog.foods]);

  const recentFoods = [...new Set([...(history.data?.meals.flatMap((meal) => meal.foodIds) ?? []), ...triedFoods(history.data?.trials ?? [], startTs - 24 * HOUR, startTs)])];
  const recentTags = [
    ...new Set(
      history.data?.dayTags.map((dayTag) => dayTag.tagId).filter((id) => tagById.get(id)?.category !== 'SYMPTOM') ?? [],
    ),
  ];
  const toggle = (list: string[], id: string) => (list.includes(id) ? list.filter((x) => x !== id) : [...list, id]);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (!start) return;
        let endTs: number | null = null;
        if (end) {
          endTs = timestampAt(date, end);
          if (endTs < startTs) endTs = timestampAt(shiftDate(date, 1), end);
        }
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: {
              date,
              startTime: startTs,
              endTime: endTs,
              grade: Number(grade),
              suspectedFoodIds: foods,
              suspectedTagIds: tags,
              comment: comment.trim() || null,
              baseRev: entry?.rev ?? null,
            },
          }),
        );
      }}
    >
      <Stack>
        <Group grow>
          <TimeInput label={t('reaction.start')} value={start} onChange={(e) => setStart(e.currentTarget.value)} required data-autofocus />
          <TimeInput label={t('reaction.end')} value={end} onChange={(e) => setEnd(e.currentTarget.value)} />
        </Group>
        <Stack gap={4}>
          <Text size="sm" fw={500}>
            {t('reaction.grade')}
          </Text>
          <SegmentedControl
            value={grade}
            onChange={setGrade}
            color={GRADE_COLORS[Number(grade)]}
            data={['1', '2', '3', '4'].map((value) => ({ value, label: value }))}
          />
          <Text size="xs" c="dimmed">
            {t(`reaction.grades.${grade}`)}: {t(`reaction.gradeHints.${grade}`)}
          </Text>
        </Stack>
        {Number(grade) >= 3 && <LabChecklist />}
        {(recentFoods.length > 0 || recentTags.length > 0) && (
          <Stack gap={6}>
            <Text size="sm" fw={500}>
              {t('reaction.suspects')}
            </Text>
            <Text size="xs" c="dimmed">
              {t('reaction.suspectsHint')}
            </Text>
            <Group gap={6}>
              {recentFoods.map((id) => (
                <Chip key={id} size="xs" checked={foods.includes(id)} onChange={() => setFoods((old) => toggle(old, id))}>
                  {foodById.get(id)?.name ?? '?'}
                </Chip>
              ))}
              {recentTags.map((id) => (
                <Chip key={id} size="xs" color="orange" checked={tags.includes(id)} onChange={() => setTags((old) => toggle(old, id))}>
                  {tagById.get(id)?.name ?? '?'}
                </Chip>
              ))}
            </Group>
          </Stack>
        )}
        <Group grow align="flex-start">
          <MultiSelect
            label={t('nav.foods')}
            data={catalog.foods.map((food) => ({ value: food.id, label: food.name }))}
            value={foods}
            onChange={setFoods}
            searchable
          />
          <MultiSelect
            label={t('entry.tags')}
            data={catalog.tags.filter((tag) => tag.category !== 'SYMPTOM').map((tag) => ({ value: tag.id, label: tag.name }))}
            value={tags}
            onChange={setTags}
            searchable
          />
        </Group>
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="episode" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

export function LabChecklist() {
  const { t } = useTranslation();
  const items = t('reaction.labItems', { returnObjects: true }) as string[];
  return (
    <Alert color="red" variant="light" icon={<IconFirstAidKit size={18} />} title={t('reaction.labTitle')}>
      <List size="sm" spacing={2}>
        {items.map((item) => (
          <List.Item key={item}>{item}</List.Item>
        ))}
      </List>
    </Alert>
  );
}

export function GradeBadge({ grade }: { grade: number }) {
  const { t } = useTranslation();
  return (
    <Badge color={GRADE_COLORS[grade] ?? 'gray'} variant={grade >= 3 ? 'filled' : 'light'}>
      {t(`reaction.grades.${grade}`)}
    </Badge>
  );
}
