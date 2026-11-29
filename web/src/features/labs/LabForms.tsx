import { ActionIcon, Alert, Button, Group, Modal, SegmentedControl, Select, Stack, Text, TextInput, Textarea } from '@mantine/core';
import { DatePickerInput, TimeInput } from '@mantine/dates';
import { IconCalendar, IconInfoCircle, IconPlus, IconTrash } from '@tabler/icons-react';
import dayjs from 'dayjs';
import { useEffect, useMemo, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useAttachments, useCatalog, useDeleteLabResult, useEpisodes, useLabResults, useSaveLabReport, useSaveLabResult } from '../../api/hooks';
import type { LabResultDto, LabResultInput, LabTestDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { displayName } from '../../lib/attachments';
import { formatDateShort, ISO, shiftDate, timeOf, timestampAt, today } from '../../lib/dates';
import {
  LAB_CATEGORIES,
  LAB_CONTEXTS,
  labTestName,
  latestOf,
  parseReferenceInput,
  parseValueInput,
  referenceInput,
  valueInput,
  type LabContext,
} from '../../lib/labs';
import { notifyError, notifySuccess } from '../../lib/notify';

/** Pre-filled fields, e.g. "acute tryptase for this reaction". */
export interface LabPreset {
  date?: string;
  time?: string;
  context?: LabContext;
  episodeId?: string | null;
  attachmentId?: string | null;
  testId?: string;
}

export interface LabTarget {
  entry?: LabResultDto;
  preset?: LabPreset;
}

export const BLOOD_COUNT_KEYS = ['leukocytes', 'eosinophils', 'basophils', 'hemoglobin', 'platelets'];
export const MEDIATOR_KEYS = ['tryptase', 'histamine', 'n_methylhistamine', 'pgf2a', 'lte4'];

/** Lab tests grouped by category for a Select. */
export function useTestOptions(includeId?: string) {
  const { t } = useTranslation();
  const catalog = useCatalog();
  return useMemo(() => {
    const tests = (catalog.data?.labTests ?? []).filter((test) => test.isActive || test.id === includeId);
    return LAB_CATEGORIES.map((category) => ({
      group: t(`labCategory.${category}`),
      items: tests.filter((test) => test.category === category).map((test) => ({ value: test.id, label: labTestName(test, t) })),
    })).filter((group) => group.items.length > 0);
  }, [catalog.data, includeId, t]);
}

function DateField({ value, onChange, label }: { value: string; onChange: (value: string) => void; label: string }) {
  const locale = currentLocale();
  return (
    <DatePickerInput
      label={label}
      value={value}
      onChange={(next) => next && onChange(dayjs(next).format(ISO))}
      valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
      leftSection={<IconCalendar size={16} />}
      maxDate={today()}
    />
  );
}

/** Reactions around [date] (3 days before to 1 day after). */
function EpisodeSelect({ date, value, onChange }: { date: string; value: string | null; onChange: (value: string | null) => void }) {
  const { t } = useTranslation();
  const episodes = useEpisodes(shiftDate(date, -3), shiftDate(date, 1));
  const locale = currentLocale();
  const data = (episodes.data ?? []).map(({ episode }) => ({
    value: episode.id,
    label: `${formatDateShort(episode.date, locale)} ${timeOf(episode.startTime)} · ${t(`reaction.grades.${episode.grade}`)}`,
  }));
  if (value && !data.some((item) => item.value === value)) data.push({ value, label: t('labs.reaction') });
  return (
    <Select
      label={t('labs.reaction')}
      placeholder={t('labs.none')}
      data={data}
      value={value}
      onChange={onChange}
      clearable
      comboboxProps={{ withinPortal: true }}
    />
  );
}

/** Documents (and photos) around [date] that can be the report of a value. */
function ReportSelect({ date, value, onChange }: { date: string; value: string | null; onChange: (value: string | null) => void }) {
  const { t } = useTranslation();
  const attachments = useAttachments();
  const locale = currentLocale();
  const near = (attachments.data ?? [])
    .filter((attachment) => attachment.kind === 'DOCUMENT' || attachment.id === value)
    .sort((a, b) => Math.abs(dayjs(a.date).diff(date, 'day')) - Math.abs(dayjs(b.date).diff(date, 'day')))
    .slice(0, 30)
    .map((attachment) => ({ value: attachment.id, label: `${displayName(attachment)} · ${formatDateShort(attachment.date, locale)}` }));
  return (
    <Select
      label={t('labs.report')}
      placeholder={t('labs.none')}
      data={near}
      value={value}
      onChange={onChange}
      clearable
      searchable
      comboboxProps={{ withinPortal: true }}
    />
  );
}

function ContextControl({ value, onChange }: { value: LabContext; onChange: (value: LabContext) => void }) {
  const { t } = useTranslation();
  return (
    <Stack gap={4}>
      <Text size="sm" fw={500}>
        {t('labs.context')}
      </Text>
      <SegmentedControl
        value={value}
        onChange={(next) => onChange(next as LabContext)}
        data={LAB_CONTEXTS.map((context) => ({ value: context, label: t(`labs.contexts.${context}`) }))}
      />
      <Text size="xs" c="dimmed">
        {t(`labs.contextHints.${value}`)}
      </Text>
    </Stack>
  );
}

function buildInput(
  base: { labTestId: string; date: string; time: string; context: LabContext; episodeId: string | null; attachmentId: string | null },
  row: { value: string; unit: string; reference: string; comment?: string },
  baseRev: number | null,
): LabResultInput | null {
  const parsed = parseValueInput(row.value);
  if (!parsed || !base.labTestId) return null;
  const reference = parseReferenceInput(row.reference);
  return {
    labTestId: base.labTestId,
    date: base.date,
    timestamp: base.time ? timestampAt(base.date, base.time) : null,
    value: parsed.value,
    comparator: parsed.comparator,
    valueText: parsed.valueText,
    unit: row.unit.trim() || null,
    refLow: reference.refLow,
    refHigh: reference.refHigh,
    refText: reference.refText,
    context: base.context,
    episodeId: base.episodeId,
    attachmentId: base.attachmentId,
    comment: row.comment?.trim() || null,
    baseRev,
  };
}

/** Unit and reference of the newest value of the test, else the test's unit. */
function prefill(results: LabResultDto[], test: LabTestDto | undefined, locale: string) {
  if (!test) return { unit: '', reference: '' };
  const last = latestOf(results, test.id);
  return { unit: last?.unit ?? test.unit ?? '', reference: last ? referenceInput(last, locale) : '' };
}

export function LabValueModal({ target, opened, onClose, onExitTransitionEnd }: { target: LabTarget | null; opened: boolean; onClose: () => void; onExitTransitionEnd: () => void }) {
  const { t } = useTranslation();
  return (
    <Modal
      opened={opened}
      onClose={onClose}
      onExitTransitionEnd={onExitTransitionEnd}
      title={<Text fw={700}>{target?.entry ? t('labs.editValue') : t('labs.addValue')}</Text>}
      size="lg"
    >
      {target && <LabValueForm target={target} onClose={onClose} />}
    </Modal>
  );
}

function LabValueForm({ target, onClose }: { target: LabTarget; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const catalog = useCatalog();
  const all = useLabResults();
  const save = useSaveLabResult();
  const remove = useDeleteLabResult();
  const entry = target.entry;
  const preset = target.preset ?? {};
  const options = useTestOptions(entry?.labTestId);
  const tests = new Map((catalog.data?.labTests ?? []).map((test) => [test.id, test]));
  const [testId, setTestId] = useState<string | null>(entry?.labTestId ?? preset.testId ?? null);
  const [date, setDate] = useState(entry?.date ?? preset.date ?? today());
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : (preset.time ?? ''));
  const [value, setValue] = useState(entry ? valueInput(entry, locale) : '');
  const initial = entry ? { unit: entry.unit ?? '', reference: referenceInput(entry, locale) } : prefill(all.data ?? [], tests.get(testId ?? ''), locale);
  const [unit, setUnit] = useState(initial.unit);
  const [reference, setReference] = useState(initial.reference);
  const [context, setContext] = useState<LabContext>((entry?.context as LabContext) ?? preset.context ?? 'ROUTINE');
  const [episodeId, setEpisodeId] = useState<string | null>(entry?.episodeId ?? preset.episodeId ?? null);
  const [attachmentId, setAttachmentId] = useState<string | null>(entry?.attachmentId ?? preset.attachmentId ?? null);
  const [comment, setComment] = useState(entry?.comment ?? '');
  const [confirming, setConfirming] = useState(false);
  const [touched, setTouched] = useState(false);

  useEffect(() => {
    // The newest values may arrive after the dialog opened with a preset test.
    if (entry || !testId || !all.data || value) return;
    const next = prefill(all.data, tests.get(testId), locale);
    setUnit(next.unit);
    setReference(next.reference);
  }, [all.data]);

  const chooseTest = (id: string | null) => {
    setTestId(id);
    if (!entry && id) {
      const next = prefill(all.data ?? [], tests.get(id), locale);
      setUnit(next.unit);
      setReference(next.reference);
    }
  };

  const input = testId
    ? buildInput({ labTestId: testId, date, time, context, episodeId, attachmentId }, { value, unit, reference, comment }, entry?.rev ?? null)
    : null;

  return (
    <form
      onSubmit={async (event) => {
        event.preventDefault();
        setTouched(true);
        if (!input) return;
        try {
          await save.mutateAsync({ id: entry?.id, input });
          onClose();
        } catch (error) {
          notifyError(error);
          if (isApiError(error, 'stale')) onClose();
        }
      }}
    >
      <Stack>
        <Select
          label={t('labs.test')}
          data={options}
          value={testId}
          onChange={chooseTest}
          searchable
          required
          comboboxProps={{ withinPortal: true }}
          data-autofocus
        />
        <Group grow align="flex-start">
          <DateField label={t('common.date')} value={date} onChange={setDate} />
          <TimeInput label={t('labs.samplingTime')} description={t('labs.samplingTimeHint')} value={time} onChange={(e) => setTime(e.currentTarget.value)} />
        </Group>
        <Group grow align="flex-start">
          <TextInput
            label={t('labs.value')}
            placeholder={t('labs.valueHint')}
            value={value}
            onChange={(e) => setValue(e.currentTarget.value)}
            error={touched && !parseValueInput(value) ? t('labs.noRows') : undefined}
            required
          />
          <TextInput label={t('labs.unit')} value={unit} onChange={(e) => setUnit(e.currentTarget.value)} />
          <TextInput label={t('labs.reference')} placeholder={t('labs.referenceHint')} value={reference} onChange={(e) => setReference(e.currentTarget.value)} />
        </Group>
        <ContextControl value={context} onChange={setContext} />
        <Group grow align="flex-start">
          <EpisodeSelect date={date} value={episodeId} onChange={setEpisodeId} />
          <ReportSelect date={date} value={attachmentId} onChange={setAttachmentId} />
        </Group>
        <Textarea label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} autosize minRows={1} />
        <Group justify="space-between" mt="md">
          {entry ? (
            <Button
              variant={confirming ? 'filled' : 'subtle'}
              color="red"
              loading={remove.isPending}
              onClick={async () => {
                if (!confirming) return setConfirming(true);
                try {
                  await remove.mutateAsync({ id: entry.id, rev: entry.rev });
                  onClose();
                } catch (error) {
                  notifyError(error);
                  onClose();
                }
              }}
            >
              {confirming ? t('common.reallyDelete') : t('common.delete')}
            </Button>
          ) : (
            <span />
          )}
          <Group gap="sm">
            <Button variant="default" onClick={onClose}>
              {t('common.cancel')}
            </Button>
            <Button type="submit" loading={save.isPending}>
              {t('common.save')}
            </Button>
          </Group>
        </Group>
      </Stack>
    </form>
  );
}

interface Row {
  key: number;
  testId: string | null;
  value: string;
  unit: string;
  reference: string;
}

export function LabReportModal({ preset, opened, onClose, onExitTransitionEnd }: { preset: LabPreset | null; opened: boolean; onClose: () => void; onExitTransitionEnd: () => void }) {
  const { t } = useTranslation();
  return (
    <Modal opened={opened} onClose={onClose} onExitTransitionEnd={onExitTransitionEnd} title={<Text fw={700}>{t('labs.addReport')}</Text>} size="xl">
      {preset && <LabReportForm preset={preset} onClose={onClose} />}
    </Modal>
  );
}

/** One report: date, context, reaction and file once, then one row per value. */
function LabReportForm({ preset, onClose }: { preset: LabPreset; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const catalog = useCatalog();
  const all = useLabResults();
  const save = useSaveLabReport();
  const options = useTestOptions();
  const tests = catalog.data?.labTests ?? [];
  const byId = new Map(tests.map((test) => [test.id, test]));
  const [date, setDate] = useState(preset.date ?? today());
  const [time, setTime] = useState(preset.time ?? '');
  const [context, setContext] = useState<LabContext>(preset.context ?? 'ROUTINE');
  const [episodeId, setEpisodeId] = useState<string | null>(preset.episodeId ?? null);
  const [attachmentId, setAttachmentId] = useState<string | null>(preset.attachmentId ?? null);
  const [nextKey, setNextKey] = useState(1);
  const [rows, setRows] = useState<Row[]>(() => [
    { key: 0, testId: preset.testId ?? null, value: '', ...prefill([], byId.get(preset.testId ?? ''), locale) },
  ]);
  const [touched, setTouched] = useState(false);

  const addRows = (testIds: (string | null)[]) => {
    const existing = new Set(rows.filter((row) => row.value.trim() || row.testId).map((row) => row.testId));
    const fresh = testIds.filter((id) => id === null || !existing.has(id));
    const kept = rows.filter((row) => row.testId || row.value.trim());
    const added = fresh.map((testId, index) => ({
      key: nextKey + index,
      testId,
      value: '',
      ...prefill(all.data ?? [], byId.get(testId ?? ''), locale),
    }));
    setNextKey(nextKey + fresh.length);
    setRows([...kept, ...added]);
  };

  const addSeeds = (keys: string[]) =>
    addRows(keys.map((key) => tests.find((test) => test.seedKey === key && test.isActive)?.id).filter((id): id is string => !!id));

  const update = (key: number, changes: Partial<Row>) =>
    setRows((current) =>
      current.map((row) => {
        if (row.key !== key) return row;
        const next = { ...row, ...changes };
        if (changes.testId !== undefined && changes.testId !== row.testId) Object.assign(next, prefill(all.data ?? [], byId.get(changes.testId ?? ''), locale));
        return next;
      }),
    );

  const base = { date, time, context, episodeId, attachmentId };
  const filled = rows.filter((row) => row.testId || row.value.trim());
  const inputs = filled.map((row) => (row.testId ? buildInput({ ...base, labTestId: row.testId }, row, null) : null));
  const valid = filled.length > 0 && inputs.every((input) => input !== null);

  return (
    <form
      onSubmit={async (event) => {
        event.preventDefault();
        setTouched(true);
        if (!valid) return;
        try {
          const saved = await save.mutateAsync({ results: inputs as LabResultInput[] });
          notifySuccess(t('labs.reportSaved', { n: saved.length }));
          onClose();
        } catch (error) {
          notifyError(error);
        }
      }}
    >
      <Stack>
        <Group grow align="flex-start">
          <DateField label={t('common.date')} value={date} onChange={setDate} />
          <TimeInput label={t('labs.samplingTime')} description={t('labs.samplingTimeHint')} value={time} onChange={(e) => setTime(e.currentTarget.value)} />
        </Group>
        <ContextControl value={context} onChange={setContext} />
        <Group grow align="flex-start">
          <EpisodeSelect date={date} value={episodeId} onChange={setEpisodeId} />
          <ReportSelect date={date} value={attachmentId} onChange={setAttachmentId} />
        </Group>
        <Stack gap="xs">
          <Group justify="space-between">
            <Text size="sm" fw={500}>
              {t('labs.rows')}
            </Text>
            <Group gap="xs">
              <Button size="compact-xs" variant="light" onClick={() => addSeeds(BLOOD_COUNT_KEYS)}>
                {t('labs.bloodCount')}
              </Button>
              <Button size="compact-xs" variant="light" onClick={() => addSeeds(MEDIATOR_KEYS)}>
                {t('labs.mediators')}
              </Button>
            </Group>
          </Group>
          {rows.map((row) => (
            <Group key={row.key} gap="xs" align="flex-end" wrap="nowrap">
              <Select
                aria-label={t('labs.test')}
                placeholder={t('labs.test')}
                data={options}
                value={row.testId}
                onChange={(testId) => update(row.key, { testId })}
                searchable
                style={{ flex: 3 }}
                comboboxProps={{ withinPortal: true }}
              />
              <TextInput
                aria-label={t('labs.value')}
                placeholder={t('labs.valueHint')}
                value={row.value}
                onChange={(e) => update(row.key, { value: e.currentTarget.value })}
                error={touched && row.testId !== null && !parseValueInput(row.value)}
                style={{ flex: 2 }}
              />
              <TextInput aria-label={t('labs.unit')} placeholder={t('labs.unit')} value={row.unit} onChange={(e) => update(row.key, { unit: e.currentTarget.value })} style={{ flex: 1.5 }} />
              <TextInput
                aria-label={t('labs.reference')}
                placeholder={t('labs.reference')}
                value={row.reference}
                onChange={(e) => update(row.key, { reference: e.currentTarget.value })}
                style={{ flex: 2 }}
              />
              <ActionIcon variant="subtle" color="red" aria-label={t('labs.removeRow')} onClick={() => setRows(rows.filter((r) => r.key !== row.key))} disabled={rows.length === 1}>
                <IconTrash size={16} />
              </ActionIcon>
            </Group>
          ))}
          <Group>
            <Button size="xs" variant="subtle" leftSection={<IconPlus size={14} />} onClick={() => addRows([null])}>
              {t('labs.addRow')}
            </Button>
          </Group>
          {touched && !valid && (
            <Alert color="red" variant="light" icon={<IconInfoCircle size={16} />}>
              {t('labs.noRows')}
            </Alert>
          )}
        </Stack>
        <Group justify="flex-end" mt="md">
          <Button variant="default" onClick={onClose}>
            {t('common.cancel')}
          </Button>
          <Button type="submit" loading={save.isPending}>
            {t('common.save')}
          </Button>
        </Group>
      </Stack>
    </form>
  );
}
