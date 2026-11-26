import {
  Button,
  Chip,
  Group,
  Modal,
  MultiSelect,
  NumberInput,
  SegmentedControl,
  Select,
  Stack,
  Switch,
  Text,
  Textarea,
  TextInput,
} from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { useEffect, useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useCatalog, useDeleteEntry, useSaveCatalogItem, useSaveEntry, type EntryKind } from '../../api/hooks';
import type {
  CatalogDto,
  DayTagDto,
  DrinkDto,
  MealDto,
  MedicationEntryDto,
  NightEntryDto,
} from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, nightTimestamp, nowTime, shiftDate, timeOf, timestampAt, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';

export type EditTarget =
  | { kind: 'drink'; entry?: DrinkDto }
  | { kind: 'meal'; entry?: MealDto }
  | { kind: 'medication'; entry?: MedicationEntryDto }
  | { kind: 'tag'; entry?: DayTagDto }
  | { kind: 'night'; entry?: NightEntryDto };

interface FormProps<E> {
  date: string;
  entry?: E;
  catalog: CatalogDto;
  onDone: () => void;
}

const TITLE_KEYS: Record<EntryKind, string> = {
  drink: 'journal.drink',
  meal: 'journal.meal',
  medication: 'journal.medication',
  tag: 'journal.tag',
  night: 'journal.night',
};

export function EntryModal({ date, target: requested, onClose }: { date: string; target: EditTarget | null; onClose: () => void }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const [target, setTarget] = useState<EditTarget | null>(requested);
  useEffect(() => {
    if (requested) setTarget(requested);
  }, [requested]);
  const title = target
    ? `${t(TITLE_KEYS[target.kind])} · ${target.entry ? t('journal.editEntry') : formatDateShort(date, currentLocale())}`
    : '';
  return (
    <Modal
      opened={requested !== null}
      onClose={onClose}
      onExitTransitionEnd={() => setTarget(null)}
      title={<Text fw={700}>{title}</Text>}
      size="lg"
      radius="lg"
    >
      {target && catalog.data && (
        <div key={`${target.kind}-${target.entry?.id ?? 'new'}`}>
          {target.kind === 'drink' && <DrinkForm date={date} entry={target.entry} catalog={catalog.data} onDone={onClose} />}
          {target.kind === 'meal' && <MealForm date={date} entry={target.entry} catalog={catalog.data} onDone={onClose} />}
          {target.kind === 'medication' && (
            <MedicationForm date={date} entry={target.entry} catalog={catalog.data} onDone={onClose} />
          )}
          {target.kind === 'tag' && <TagForm date={date} entry={target.entry} catalog={catalog.data} onDone={onClose} />}
          {target.kind === 'night' && <NightForm date={date} entry={target.entry} catalog={catalog.data} onDone={onClose} />}
        </div>
      )}
    </Modal>
  );
}

function defaultTime(date: string): string {
  return date === today() ? nowTime() : '12:00';
}

function useSubmit(onDone: () => void) {
  return async (action: () => Promise<unknown>) => {
    try {
      await action();
      onDone();
    } catch (error) {
      notifyError(error);
      if (isApiError(error, 'stale')) onDone();
    }
  };
}

function FormActions({
  kind,
  entry,
  busy,
  onDone,
}: {
  kind: EntryKind;
  entry?: { id: string; rev: number };
  busy: boolean;
  onDone: () => void;
}) {
  const { t } = useTranslation();
  const remove = useDeleteEntry();
  const [confirming, setConfirming] = useState(false);
  const submit = useSubmit(onDone);
  return (
    <Group justify="space-between" mt="md">
      {entry ? (
        <Button
          variant={confirming ? 'filled' : 'subtle'}
          color="red"
          loading={remove.isPending}
          onClick={() => {
            if (!confirming) return setConfirming(true);
            void submit(() => remove.mutateAsync({ kind, id: entry.id, rev: entry.rev }));
          }}
        >
          {confirming ? t('common.reallyDelete') : t('common.delete')}
        </Button>
      ) : (
        <span />
      )}
      <Group gap="sm">
        <Button variant="default" onClick={onDone}>
          {t('common.cancel')}
        </Button>
        <Button type="submit" loading={busy}>
          {t('common.save')}
        </Button>
      </Group>
    </Group>
  );
}

function DrinkForm({ date, entry, catalog, onDone }: FormProps<DrinkDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('drink');
  const submit = useSubmit(onDone);
  const containers = catalog.containers.filter((c) => c.isActive || c.id === entry?.containerId);
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : defaultTime(date));
  const [containerId, setContainerId] = useState<string | null>(entry?.containerId ?? null);
  const [volume, setVolume] = useState<number | string>(entry?.volumeMl ?? '');
  const [isNight, setIsNight] = useState(entry?.isNight ?? false);
  const [comment, setComment] = useState(entry?.comment ?? '');

  const pick = (id: string) => {
    const container = containers.find((c) => c.id === id);
    setContainerId(id);
    if (container) setVolume(container.volumeMl);
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        const volumeMl = Number(volume);
        if (!volumeMl || !time) return;
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: {
              date,
              timestamp: timestampAt(date, time),
              containerId,
              volumeMl,
              isNight,
              comment: comment.trim() || null,
              baseRev: entry?.rev ?? null,
            },
          }),
        );
      }}
    >
      <Stack>
        {containers.length > 0 ? (
          <Chip.Group multiple={false} value={containerId ?? ''} onChange={(value) => pick(value as string)}>
            <Group gap="xs">
              {containers.map((container) => (
                <Chip key={container.id} value={container.id} size="md">
                  {container.name} · {container.volumeMl} ml
                </Chip>
              ))}
            </Group>
          </Chip.Group>
        ) : (
          <Text size="sm" c="dimmed">
            {t('entry.noContainers')}
          </Text>
        )}
        <Group grow align="flex-start">
          <NumberInput
            label={t('entry.volumeMl')}
            value={volume}
            onChange={(value) => {
              setVolume(value);
              const container = containers.find((c) => c.id === containerId);
              if (container && Number(value) !== container.volumeMl) setContainerId(null);
            }}
            min={1}
            max={5000}
            step={50}
            required
            data-autofocus
          />
          <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
        </Group>
        <Switch label={t('entry.isNight')} checked={isNight} onChange={(e) => setIsNight(e.currentTarget.checked)} />
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="drink" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

function MealForm({ date, entry, catalog, onDone }: FormProps<MealDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('meal');
  const saveFood = useSaveCatalogItem('foods');
  const submit = useSubmit(onDone);
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : defaultTime(date));
  const [size, setSize] = useState(entry?.size ?? 'LARGE');
  const [preparation, setPreparation] = useState<string>(entry?.preparation ?? 'NONE');
  const [foodIds, setFoodIds] = useState<string[]>(entry?.foodIds ?? []);
  const [comment, setComment] = useState(entry?.comment ?? '');
  const [newFood, setNewFood] = useState('');

  const foodData = useMemo(() => {
    const groups = new Map<string, { value: string; label: string }[]>();
    for (const food of catalog.foods) {
      if (!food.isActive && !foodIds.includes(food.id)) continue;
      const group = t(`foodCategory.${food.category}`, { defaultValue: food.category });
      groups.set(group, [...(groups.get(group) ?? []), { value: food.id, label: food.name }]);
    }
    return [...groups.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([group, items]) => ({ group, items }));
  }, [catalog.foods, foodIds, t]);

  const createFood = async () => {
    const name = newFood.trim();
    if (!name) return;
    try {
      const food = await saveFood.mutateAsync({ input: { name } });
      setFoodIds((ids) => [...ids, food.id]);
      setNewFood('');
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (!time) return;
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: {
              date,
              timestamp: timestampAt(date, time),
              size,
              preparation: preparation === 'NONE' ? null : preparation,
              comment: comment.trim() || null,
              foodIds,
              baseRev: entry?.rev ?? null,
            },
          }),
        );
      }}
    >
      <Stack>
        <MultiSelect
          label={t('entry.foods')}
          placeholder={t('entry.foodsPlaceholder')}
          data={foodData}
          value={foodIds}
          onChange={setFoodIds}
          searchable
          clearable
          nothingFoundMessage="–"
          data-autofocus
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
        <Group grow align="flex-start">
          <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
          <Stack gap={4}>
            <Text size="sm" fw={500}>
              {t('entry.size')}
            </Text>
            <SegmentedControl
              value={size}
              onChange={setSize}
              data={(['SNACK', 'SMALL', 'LARGE'] as const).map((value) => ({ value, label: t(`entry.sizes.${value}`) }))}
            />
          </Stack>
        </Group>
        <Select
          label={t('entry.preparation')}
          description={t('entry.preparationHint')}
          value={preparation}
          onChange={(value) => setPreparation(value ?? 'NONE')}
          data={(['NONE', 'FRESH', 'LEFTOVER', 'PROCESSED', 'EATING_OUT'] as const).map((value) => ({
            value,
            label: t(`entry.preparations.${value}`),
          }))}
          allowDeselect={false}
        />
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="meal" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

function MedicationForm({ date, entry, catalog, onDone }: FormProps<MedicationEntryDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('medication');
  const submit = useSubmit(onDone);
  const medications = catalog.medications.filter((m) => m.isActive || m.id === entry?.medicationDefId);
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : defaultTime(date));
  const [medicationId, setMedicationId] = useState<string | null>(entry?.medicationDefId ?? null);
  const [dose, setDose] = useState<number | string>(entry?.dose ?? '');
  const [comment, setComment] = useState(entry?.comment ?? '');
  const selected = medications.find((m) => m.id === medicationId);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (!medicationId || !time) return;
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: {
              date,
              timestamp: timestampAt(date, time),
              medicationDefId: medicationId,
              dose: dose === '' ? null : Number(dose),
              comment: comment.trim() || null,
              baseRev: entry?.rev ?? null,
            },
          }),
        );
      }}
    >
      <Stack>
        <Select
          label={t('entry.medication')}
          data={medications.map((m) => ({ value: m.id, label: m.name }))}
          value={medicationId}
          onChange={(id) => {
            setMedicationId(id);
            const med = medications.find((m) => m.id === id);
            if (med?.defaultDose !== null && med?.defaultDose !== undefined) setDose(med.defaultDose);
          }}
          searchable
          required
          data-autofocus
        />
        <Group grow align="flex-start">
          <NumberInput
            label={t('entry.dose')}
            value={dose}
            onChange={setDose}
            min={0}
            decimalScale={3}
            rightSection={<Text size="xs">{selected?.unit ?? ''}</Text>}
            rightSectionWidth={48}
          />
          <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
        </Group>
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="medication" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

function TagForm({ date, entry, catalog, onDone }: FormProps<DayTagDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('tag');
  const submit = useSubmit(onDone);
  const [tagIds, setTagIds] = useState<string[]>(entry ? [entry.tagId] : []);
  const [withTime, setWithTime] = useState(entry ? entry.timestamp !== null : true);
  const [time, setTime] = useState(entry?.timestamp ? timeOf(entry.timestamp) : defaultTime(date));
  const [comment, setComment] = useState(entry?.comment ?? '');

  const tagData = useMemo(() => {
    const groups = new Map<string, { value: string; label: string }[]>();
    for (const tag of catalog.tags) {
      if (!tag.isActive && !tagIds.includes(tag.id)) continue;
      const group = t(`tagCategory.${tag.category}`, { defaultValue: tag.category });
      groups.set(group, [...(groups.get(group) ?? []), { value: tag.id, label: tag.name }]);
    }
    return [...groups.entries()].map(([group, items]) => ({ group, items }));
  }, [catalog.tags, tagIds, t]);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (tagIds.length === 0) return;
        const timestamp = withTime && time ? timestampAt(date, time) : null;
        void submit(async () => {
          if (entry) {
            await save.mutateAsync({
              id: entry.id,
              input: { date, tagId: tagIds[0], timestamp, comment: comment.trim() || null, baseRev: entry.rev },
            });
          } else {
            for (const tagId of tagIds) {
              await save.mutateAsync({ input: { date, tagId, timestamp, comment: comment.trim() || null } });
            }
          }
        });
      }}
    >
      <Stack>
        {entry ? (
          <Select
            label={t('entry.tags')}
            data={tagData}
            value={tagIds[0] ?? null}
            onChange={(id) => setTagIds(id ? [id] : [])}
            searchable
            allowDeselect={false}
          />
        ) : (
          <MultiSelect label={t('entry.tags')} data={tagData} value={tagIds} onChange={setTagIds} searchable data-autofocus />
        )}
        <Group align="flex-end">
          <Switch label={t('entry.withTime')} checked={withTime} onChange={(e) => setWithTime(e.currentTarget.checked)} mb={8} />
          {withTime && <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} />}
        </Group>
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="tag" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}

function NightForm({ date, entry, onDone }: FormProps<NightEntryDto>) {
  const { t } = useTranslation();
  const save = useSaveEntry('night');
  const submit = useSubmit(onDone);
  const [time, setTime] = useState(entry ? timeOf(entry.wakeTime) : '03:00');
  const [volume, setVolume] = useState<number | string>(entry?.drinkVolumeMl ?? '');
  const [comment, setComment] = useState(entry?.comment ?? '');
  const locale = currentLocale();

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (!time) return;
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: {
              date,
              wakeTime: nightTimestamp(date, time),
              drinkVolumeMl: volume === '' || Number(volume) === 0 ? null : Number(volume),
              comment: comment.trim() || null,
              baseRev: entry?.rev ?? null,
            },
          }),
        );
      }}
    >
      <Stack>
        <Text size="sm" c="dimmed">
          {t('entry.nightHint', { from: formatDateShort(date, locale), to: formatDateShort(shiftDate(date, 1), locale) })}
        </Text>
        <TimeInput label={t('entry.wakeTime')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required data-autofocus />
        <Stack gap={6}>
          <Text size="sm" fw={500}>
            {t('entry.drinkVolume')}
          </Text>
          <Group gap="xs">
            {[0, 100, 150, 200, 300].map((ml) => (
              <Chip key={ml} checked={Number(volume || 0) === ml} onChange={() => setVolume(ml === 0 ? '' : ml)}>
                {ml === 0 ? '–' : `${ml} ml`}
              </Chip>
            ))}
            <NumberInput w={110} value={volume} onChange={setVolume} min={0} max={3000} step={50} suffix=" ml" />
          </Group>
        </Stack>
        <Textarea label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={1} />
        <FormActions kind="night" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}
