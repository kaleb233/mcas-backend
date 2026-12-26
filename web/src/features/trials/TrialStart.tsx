import { Alert, Anchor, Button, Group, Modal, NumberInput, SegmentedControl, Select, SimpleGrid, Stack, Text, Textarea, TextInput, UnstyledButton } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { IconAlertTriangle, IconChevronRight, IconInfoCircle } from '@tabler/icons-react';
import { useNavigate } from '@tanstack/react-router';
import { useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError, isApiError } from '../../api/client';
import { useCatalog, useSaveCatalogItem, useSchedules, useStartTrial, useTrialCheck } from '../../api/hooks';
import type { CatalogDto, ScheduleDto, TrialDto, TrialInput } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, nowTime, shiftDate, today } from '../../lib/dates';
import { randomId } from '../../lib/evening';
import { errorMessage, notifyError } from '../../lib/notify';
import { cleanTimes, isTaken, planText } from '../../lib/standing';
import { fitsPlan, lastDay, LENGTHS, lengthOf, MAX_DAYS, ofMedication, TRIAL_KINDS, trialName, type TrialKind } from '../../lib/trials';
import { useConfirmation } from '../../lib/useConfirmation';
import { DayInput, TimesInput } from '../catalog/PhaseForm';
import { KindIcon, TrialSafety } from './parts';

/** What the form starts with: a food from the catalogue, or a [trial] to be done once more. */
export interface TrialPreset {
  kind: TrialKind;
  foodItemId?: string;
  trial?: TrialDto;
}

export function TrialStart({ opened, preset, onClose }: { opened: boolean; preset?: TrialPreset | null; onClose: () => void }) {
  const { t } = useTranslation();
  return (
    <Modal opened={opened} onClose={onClose} title={<Text fw={700}>{t('trials.start.title')}</Text>} size="lg" radius="lg">
      {opened && <Content preset={preset ?? null} onClose={onClose} />}
    </Modal>
  );
}

function Content({ preset, onClose }: { preset: TrialPreset | null; onClose: () => void }) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const schedules = useSchedules();
  const [kind, setKind] = useState<TrialKind | null>(preset?.kind ?? null);
  if (kind === null) {
    return (
      <Stack gap={4}>
        {TRIAL_KINDS.map((item) => (
          <UnstyledButton key={item} onClick={() => setKind(item)} p="sm" className="mcas-row">
            <Group wrap="nowrap">
              <KindIcon kind={item} />
              <Stack gap={0} style={{ flex: 1 }}>
                <Text fw={600}>{t(`trials.kinds.${item}`)}</Text>
                <Text size="sm" c="var(--mcas-on-surface-variant)">
                  {t(`trials.kindHints.${item}`)}
                </Text>
              </Stack>
              <IconChevronRight size={18} />
            </Group>
          </UnstyledButton>
        ))}
      </Stack>
    );
  }
  if (!catalog.data || !schedules.data) return <Text c="dimmed">{t('common.loading')}</Text>;
  return <StartForm kind={kind} preset={preset} catalog={catalog.data} schedules={schedules.data} onBack={preset ? undefined : () => setKind(null)} onClose={onClose} />;
}

const numberOrNull = (value: number | string) => (value === '' ? null : Number(value));
const CREATE = '+';

/** Something to choose; [text] says more than its name where that is needed, and [hidden] shows only to whoever looks for it. */
interface Thing {
  id: string;
  name: string;
  text?: string;
  hidden?: boolean;
}

/**
 * Chooses from the catalogue; what is missing there is added together with the trial, under the id it has here. What is in it
 * in any way can always be found: added once more it would have no history, and nobody would ask for a doctor.
 */
function ThingSelect({
  label,
  items,
  value,
  onChange,
  created,
  onCreate,
  description,
  error,
}: {
  label: string;
  items: Thing[];
  value: string | null;
  onChange: (id: string | null) => void;
  created: { id: string; name: string } | null;
  /** Left out: only what there is can be chosen. */
  onCreate?: (name: string) => void;
  description?: string;
  error?: string;
}) {
  const { t } = useTranslation();
  const [search, setSearch] = useState('');
  // Once it is saved it is among the others.
  const all: Thing[] = created && !items.some((item) => item.id === created.id) ? [created, ...items] : items;
  const typed = search.trim();
  const said = (item: Thing) => item.text ?? item.name;
  const missing = onCreate && typed !== '' && !all.some((item) => [item.name, said(item)].some((name) => name.trim().toLowerCase() === typed.toLowerCase()));
  const offered = all.filter((item) => !item.hidden || typed !== '' || item.id === value);
  return (
    <Select
      label={label}
      description={error ? undefined : description}
      error={error}
      inputWrapperOrder={['label', 'input', 'description', 'error']}
      data={[...offered.map((item) => ({ value: item.id, label: said(item) })), ...(missing ? [{ value: CREATE, label: t('trials.start.create', { name: typed }) }] : [])]}
      value={value}
      searchValue={search}
      onSearchChange={setSearch}
      onChange={(next) => (next === CREATE ? onCreate?.(typed) : onChange(next))}
      searchable
      required
      nothingFoundMessage="–"
      data-autofocus
    />
  );
}

function StartForm({
  kind,
  preset,
  catalog,
  schedules,
  onBack,
  onClose,
}: {
  kind: TrialKind;
  preset: TrialPreset | null;
  catalog: CatalogDto;
  schedules: ScheduleDto[];
  onBack?: () => void;
  onClose: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const navigate = useNavigate();
  const startTrial = useStartTrial();
  const saveFood = useSaveCatalogItem('foods');
  const saveMedication = useSaveCatalogItem('medications');
  const medication = ofMedication(kind);
  const before = preset?.trial;
  const days = before ? lengthOf(before.startDate, before.endDate) : 5;
  const [thingId, setThingId] = useState<string | null>(before?.foodItemId ?? before?.medicationDefId ?? preset?.foodItemId ?? null);
  const [created, setCreated] = useState<{ id: string; name: string } | null>(null);
  const [newUnit, setNewUnit] = useState('mg');
  const [title, setTitle] = useState(before?.title ?? '');
  const [dose, setDose] = useState<number | string>(before?.dose ?? '');
  const [amount, setAmount] = useState(before ? (before.amount ?? '') : t('trials.start.portion'));
  const [time, setTime] = useState(before ? (before.time ?? '') : '08:00');
  const [times, setTimes] = useState<string[]>(before?.times ?? (kind === 'MEDICATION' ? ['08:00'] : []));
  const [everyDays, setEveryDays] = useState<number | string>(before?.everyDays ?? 1);
  const [picked, setStart] = useState<string | null>(null);
  const [length, setLength] = useState<string>(String(days));
  const [until, setUntil] = useState<string | null>(null);
  const [comment, setComment] = useState('');
  // The same id until the server has answered: a second click, or one after a lost answer, starts nothing twice.
  const id = useRef(randomId());

  const passed = kind === 'FOOD' && time !== '' && time <= nowTime();
  // Until the person says otherwise it begins with the first day that is one from morning to night: what was taken this
  // morning was the usual, and nobody has eaten at eight what they set up at noon.
  const start = picked ?? (medication || passed ? shiftDate(today(), 1) : today());
  const end = length === 'until' ? until : lastDay(start, Number(length));
  const usual = schedules.find((phase) => phase.medicationDefId === thingId && isTaken([phase], thingId, start));
  const isNew = created !== null && thingId === created.id && !(medication ? catalog.medications : catalog.foods).some((item) => item.id === created.id);
  const unit = isNew ? newUnit : (catalog.medications.find((item) => item.id === thingId)?.unit ?? '');
  const archived = (item: { id: string; name: string; isActive: boolean }): Thing => (item.isActive ? item : { ...item, text: t('trials.start.archived', { name: item.name }), hidden: true });
  // Nothing is left out without a word: what does not go with the plan says so, here or once the days are chosen.
  const medications: Thing[] = catalog.medications
    .filter((item) => kind === 'MEDICATION' || schedules.some((phase) => phase.medicationDefId === item.id))
    .map((item): Thing => {
      if (isTaken(schedules, item.id, start) !== (kind === 'MEDICATION')) return kind === 'MEDICATION' ? archived(item) : item;
      return { ...item, text: t(kind === 'MEDICATION' ? 'trials.start.regularly' : 'trials.start.notNow', { name: item.name }), hidden: kind === 'MEDICATION' };
    })
    .sort((a, b) => Number(a.text !== undefined) - Number(b.text !== undefined));
  const cleaned = cleanTimes(times);
  const amountOfDose = numberOrNull(dose);
  const same = kind === 'DOSE' && usual !== undefined && amountOfDose === usual.dose && (cleaned.length === 0 || cleaned.join() === (usual.times ?? []).join());

  const said =
    kind === 'HABIT'
      ? title.trim() !== ''
      : thingId !== null && (kind === 'FOOD' || kind === 'OMIT' || (amountOfDose !== null && amountOfDose > 0)) && (kind !== 'MEDICATION' || cleaned.length > 0);
  const tooLong = end !== null && end >= start && lengthOf(start, end) > MAX_DAYS;
  const what = {
    kind,
    foodItemId: kind === 'FOOD' ? thingId : null,
    medicationDefId: medication ? thingId : null,
    title: kind === 'HABIT' ? title.trim() : null,
    dose: kind === 'MEDICATION' || kind === 'DOSE' ? amountOfDose : null,
    startDate: start,
    endDate: end ?? '',
  };
  const dated = end !== null && end >= start && !tooLong;
  const fits = !medication || thingId === null || isNew || !dated || fitsPlan(kind, thingId, schedules, start, end);
  const complete = said && dated && fits;
  const check = useTrialCheck(complete ? what : null);
  // While something else is looked up, nothing is known about it.
  const known = complete && !check.isPlaceholderData ? check.data : undefined;
  const confirmation = useConfirmation(known?.safety);
  const over = end !== null && end < today();
  // What was only written down later needs nobody's leave.
  const ready = known !== undefined && known.overlaps === null && (over || confirmation.confirmed || !known.safety.required) && !same;
  const busy = startTrial.isPending || saveFood.isPending || saveMedication.isPending;

  const submit = async () => {
    const input: TrialInput = {
      ...what,
      id: id.current,
      times: kind === 'MEDICATION' || kind === 'DOSE' ? cleaned : null,
      everyDays: kind === 'MEDICATION' ? Number(everyDays) || 1 : null,
      amount: kind === 'FOOD' ? amount.trim() || null : null,
      time: kind === 'FOOD' ? time || null : null,
      comment: comment.trim() || null,
      start: confirmation.input,
    };
    try {
      if (isNew && medication) await saveMedication.mutateAsync({ input: { ...created, unit: newUnit.trim() } });
      if (isNew && !medication) await saveFood.mutateAsync({ input: { ...created } });
      const trial = await startTrial.mutateAsync(input);
      onClose();
      void navigate({ to: '/trials/$trialId', params: { trialId: trial.id } });
    } catch (error) {
      // Refused, so nothing has this id: what is corrected now is something else.
      if (error instanceof ApiError) id.current = randomId();
      if (isApiError(error, 'safety_confirmation_required')) void check.refetch();
      notifyError(error);
    }
  };

  const choose = (id: string | null) => {
    setThingId(id);
    confirmation.onChange(false);
  };
  const create = (name: string) => {
    const item = { id: randomId(), name };
    setCreated(item);
    choose(item.id);
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        if (ready) void submit();
      }}
    >
      <Stack>
        <Group>
          <KindIcon kind={kind} size={34} />
          <Text fw={600} size="lg">
            {t(`trials.kinds.${kind}`)}
          </Text>
          {onBack && (
            <Anchor component="button" type="button" size="sm" onClick={onBack}>
              {t('trials.start.other')}
            </Anchor>
          )}
        </Group>
        {kind === 'FOOD' && (
          <ThingSelect
            label={t('trials.start.what')}
            items={catalog.foods.map(archived)}
            value={thingId}
            onChange={choose}
            created={created}
            onCreate={create}
          />
        )}
        {medication && (kind === 'MEDICATION' || medications.length > 0) && (
          <ThingSelect
            label={t('trials.start.which')}
            description={kind === 'MEDICATION' ? t('trials.start.newMedication') : usual ? t('trials.start.usual', { plan: planText(usual, unit, t, locale) }) : undefined}
            items={medications}
            error={fits ? undefined : t(kind === 'MEDICATION' ? 'trials.start.taken' : 'trials.start.notTaken')}
            value={thingId}
            onChange={choose}
            created={created}
            onCreate={kind === 'MEDICATION' ? create : undefined}
          />
        )}
        {medication && kind !== 'MEDICATION' && medications.length === 0 && (
          <Alert color="gray" icon={<IconInfoCircle size={18} />}>
            {t('trials.start.noRegular')}
          </Alert>
        )}
        {kind === 'HABIT' && (
          <TextInput
            label={t('trials.start.what')}
            placeholder={t('trials.start.habitPlaceholder')}
            value={title}
            onChange={(event) => {
              setTitle(event.currentTarget.value);
              confirmation.onChange(false);
            }}
            maxLength={100}
            required
            data-autofocus
          />
        )}
        {(kind === 'MEDICATION' || kind === 'DOSE') && (
          <SimpleGrid cols={{ base: 1, sm: isNew ? 3 : 2 }}>
            <NumberInput
              label={t(kind === 'DOSE' ? 'trials.start.triedDose' : 'therapy.dose')}
              value={dose}
              onChange={setDose}
              min={0}
              decimalScale={3}
              rightSection={<Text size="xs">{unit}</Text>}
              rightSectionWidth={48}
              error={same ? t('trials.start.sameDose') : undefined}
              required
            />
            {isNew && <TextInput label={t('trials.start.unit')} value={newUnit} onChange={(event) => setNewUnit(event.currentTarget.value)} maxLength={20} required />}
            {kind === 'MEDICATION' && <NumberInput label={t('therapy.rhythm')} value={everyDays} onChange={setEveryDays} min={1} max={365} allowDecimal={false} />}
          </SimpleGrid>
        )}
        {kind === 'MEDICATION' && <TimesInput value={times} onChange={setTimes} missing={cleaned.length === 0} attempted={false} />}
        {kind === 'DOSE' && usual && <TimesInput value={times} onChange={setTimes} missing={false} attempted={false} label={t('trials.start.otherTimes')} />}
        <SimpleGrid cols={{ base: 1, sm: 2 }}>
          <DayInput label={t('trials.start.from')} value={start} onChange={(value) => value && setStart(value)} />
          {length === 'until' && <DayInput label={t('trials.start.lastDay')} value={until} onChange={setUntil} min={start} />}
        </SimpleGrid>
        <Stack gap={4} align="flex-start">
          <Text size="sm" fw={500} id="trial-length">
            {t('trials.start.howLong')}
          </Text>
          <SegmentedControl
            aria-labelledby="trial-length"
            value={length}
            onChange={setLength}
            data={[
              ...[...new Set([...LENGTHS, days])].sort((a, b) => a - b).map((value) => ({ value: String(value), label: t('trials.days', { count: value }) })),
              { value: 'until', label: t('trials.start.until') },
            ]}
          />
          {tooLong && (
            <Text size="sm" c="red">
              {t('trials.start.tooLong', { days: MAX_DAYS })}
            </Text>
          )}
          {start === today() && (medication || passed) && (
            <Text size="sm" c="var(--mcas-on-surface-variant)">
              {medication ? t('trials.start.fromNow') : t('trials.start.alreadyEaten', { time })}
            </Text>
          )}
        </Stack>
        {kind === 'FOOD' && (
          <SimpleGrid cols={{ base: 1, sm: 2 }}>
            <TextInput label={t('trials.start.howMuch')} value={amount} onChange={(event) => setAmount(event.currentTarget.value)} maxLength={100} />
            <TimeInput
              label={t('trials.start.when')}
              description={t('trials.start.whenHint')}
              inputWrapperOrder={['label', 'input', 'description']}
              value={time}
              onChange={(event) => setTime(event.currentTarget.value)}
            />
          </SimpleGrid>
        )}
        <Textarea label={t('common.comment')} value={comment} onChange={(event) => setComment(event.currentTarget.value)} autosize minRows={1} />

        {complete && check.isError && (
          <Alert color="red" icon={<IconAlertTriangle size={18} />}>
            {errorMessage(check.error)}
          </Alert>
        )}
        {known?.overlaps && (
          <Alert color="orange" icon={<IconAlertTriangle size={18} />}>
            {t('trials.start.overlaps', {
              name: trialName(known.overlaps, catalog, t, locale),
              from: formatDateShort(known.overlaps.startDate, locale),
              to: formatDateShort(known.overlaps.endDate, locale),
            })}{' '}
            <Anchor component="button" type="button" size="sm" onClick={() => setStart(shiftDate(known.overlaps?.endDate ?? start, 1))}>
              {t('trials.start.afterIt', { date: formatDateShort(shiftDate(known.overlaps.endDate, 1), locale) })}
            </Anchor>
          </Alert>
        )}
        {known && !known.overlaps && known.freeDays !== null && !over && (
          <Alert color="yellow" icon={<IconInfoCircle size={18} />}>
            {t('trials.start.soon', { count: known.freeDays })}
          </Alert>
        )}
        {known && !known.overlaps && typeof known.freeDaysAfter === 'number' && !over && (
          <Alert color="yellow" icon={<IconInfoCircle size={18} />}>
            {t('trials.start.next', { count: known.freeDaysAfter })}
          </Alert>
        )}
        {known?.challenge && !over && (
          <Alert color="yellow" icon={<IconInfoCircle size={18} />}>
            {t('trials.start.challenge')}
          </Alert>
        )}
        {known && <TrialSafety safety={known.safety} catalog={catalog} confirmation={over ? undefined : confirmation} />}
        <Text size="sm" c="var(--mcas-on-surface-variant)">
          {[
            medication && `${t(`trials.start.planned.${kind}`)} ${t('therapy.discuss')}`,
            !over && t('trials.start.hint'),
            // After a severe reaction nothing here invites to do it more often.
            !over && !known?.safety.required && t('trials.start.short'),
          ]
            .filter(Boolean)
            .join(' ')}
        </Text>
        <Group justify="flex-end">
          <Button variant="default" onClick={onClose}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={busy} disabled={!ready}>
            {over ? t('trials.start.note') : start === today() ? t('trials.start.today') : start > today() ? t('trials.start.on', { date: formatDateShort(start, locale) }) : t('trials.start.title')}
          </Button>
        </Group>
        {kind === 'FOOD' && !before && (
          <Text size="sm" c="var(--mcas-on-surface-variant)">
            {t('trials.start.steps')}{' '}
            <Anchor
              component="button"
              type="button"
              size="sm"
              onClick={() => {
                onClose();
                void navigate({ to: '/challenges', search: thingId && !isNew ? { new: thingId } : {} });
              }}
            >
              {t('trials.start.toSteps')}
            </Anchor>
          </Text>
        )}
      </Stack>
    </form>
  );
}
