import { Group, NumberInput, SegmentedControl, Stack, Text, TextInput } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSaveEntry } from '../../api/hooks';
import type { VitalDto } from '../../api/types.gen';
import { timeOf, timestampAt } from '../../lib/dates';
import { POSITIONS, vitalIssue } from '../../lib/vitals';
import type { FormProps } from './EntryModal';
import { defaultTime, FormActions, useSubmit } from './formParts';

const POSITION_KEY = 'mcas.vitals.position';

function lastPosition(): string {
  try {
    const stored = localStorage.getItem(POSITION_KEY);
    return stored && (POSITIONS as readonly string[]).includes(stored) ? stored : 'SITTING';
  } catch {
    return 'SITTING';
  }
}

const toNumber = (value: number | string): number | null => (value === '' ? null : Number(value));

/** Pulse, blood pressure and SpO2 in one body position. */
export function VitalForm({ date, entry, onDone }: Omit<FormProps<VitalDto>, 'catalog'>) {
  const { t } = useTranslation();
  const save = useSaveEntry('vital');
  const submit = useSubmit(onDone);
  const [time, setTime] = useState(entry ? timeOf(entry.timestamp) : defaultTime(date));
  const [position, setPosition] = useState(entry?.position ?? lastPosition());
  const [heartRate, setHeartRate] = useState<number | string>(entry?.heartRate ?? '');
  const [systolic, setSystolic] = useState<number | string>(entry?.systolic ?? '');
  const [diastolic, setDiastolic] = useState<number | string>(entry?.diastolic ?? '');
  const [spo2, setSpo2] = useState<number | string>(entry?.spo2 ?? '');
  const [comment, setComment] = useState(entry?.comment ?? '');
  const [issue, setIssue] = useState<string | null>(null);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        const values = { heartRate: toNumber(heartRate), systolic: toNumber(systolic), diastolic: toNumber(diastolic), spo2: toNumber(spo2) };
        const problem = vitalIssue(values);
        setIssue(problem);
        if (problem || !time) return;
        try {
          localStorage.setItem(POSITION_KEY, position);
        } catch {
          // only a convenience
        }
        void submit(() =>
          save.mutateAsync({
            id: entry?.id,
            input: { date, timestamp: timestampAt(date, time), position, ...values, comment: comment.trim() || null, baseRev: entry?.rev ?? null },
          }),
        );
      }}
    >
      <Stack>
        <Stack gap={4}>
          <Text size="sm" fw={500}>
            {t('vitals.position')}
          </Text>
          <SegmentedControl
            value={position}
            onChange={setPosition}
            data={POSITIONS.map((value) => ({ value, label: t(`vitals.positions.${value}`) }))}
          />
        </Stack>
        <Group grow align="flex-start">
          <NumberInput
            label={t('vitals.heartRate')}
            value={heartRate}
            onChange={setHeartRate}
            min={20}
            max={250}
            allowDecimal={false}
            suffix=" /min"
            data-autofocus
          />
          <TimeInput label={t('common.time')} value={time} onChange={(e) => setTime(e.currentTarget.value)} required />
        </Group>
        <Group grow align="flex-start">
          <NumberInput label={t('vitals.systolic')} value={systolic} onChange={setSystolic} min={50} max={260} allowDecimal={false} />
          <NumberInput label={t('vitals.diastolic')} value={diastolic} onChange={setDiastolic} min={20} max={180} allowDecimal={false} />
          <NumberInput label={t('vitals.spo2')} value={spo2} onChange={setSpo2} min={50} max={100} allowDecimal={false} suffix=" %" />
        </Group>
        {issue && (
          <Text size="sm" c="red">
            {t(issue)}
          </Text>
        )}
        <TextInput label={t('common.comment')} value={comment} onChange={(e) => setComment(e.currentTarget.value)} />
        <FormActions kind="vital" entry={entry} busy={save.isPending} onDone={onDone} />
      </Stack>
    </form>
  );
}
