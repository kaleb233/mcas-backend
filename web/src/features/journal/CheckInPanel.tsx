import { Badge, CloseButton, Group, NumberInput, Paper, SimpleGrid, Stack, Text, Textarea, Title } from '@mantine/core';
import { TimeInput } from '@mantine/dates';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { usePatchDailyLog } from '../../api/hooks';
import type { DailyLogDto, DayUsualMealDto } from '../../api/types.gen';
import { EnergyPicker, SgPicker } from '../../components/Pickers';
import { nightTimestamp, timeOf } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { EveningQuestion } from './EveningQuestion';

/**
 * Mirrors a server value into local input state, but never while the field is focused,
 * so background refreshes cannot move the cursor or eat typed characters.
 */
function useSyncedField<T>(serverValue: T) {
  const [value, setValue] = useState<T>(serverValue);
  const focused = useRef(false);
  useEffect(() => {
    if (!focused.current) setValue(serverValue);
  }, [serverValue]);
  return {
    value,
    setValue,
    onFocus: () => {
      focused.current = true;
    },
    onBlurCommit: (commit: (current: T) => void) => () => {
      focused.current = false;
      commit(value);
    },
  };
}

function toNumber(value: number | string): number | null {
  if (value === '' || value === null) return null;
  const parsed = typeof value === 'number' ? value : Number(String(value).replace(',', '.'));
  return Number.isFinite(parsed) ? parsed : null;
}

export function CheckInPanel({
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
  const patch = usePatchDailyLog(date);

  const save = (fields: Partial<Record<keyof DailyLogDto, unknown>>) =>
    patch.mutate(fields, { onError: (error) => notifyError(error) });

  const weightMorning = useSyncedField<number | string>(log?.weightMorningKg ?? '');
  const weightEvening = useSyncedField<number | string>(log?.weightEveningKg ?? '');
  const urine = useSyncedField<number | string>(log?.urinVolumeMl ?? '');
  const sleep = useSyncedField<string>(timeOf(log?.sleepStartTime));
  const comment = useSyncedField<string>(log?.comment ?? '');

  const commitNumber = (field: keyof DailyLogDto, current: number | string, previous: number | null | undefined) => {
    const next = toNumber(current);
    if (next !== (previous ?? null)) save({ [field]: next });
  };

  return (
    <Paper className="mcas-card" p="lg">
      <Stack gap="md">
        <Group justify="space-between">
          <Title order={4}>{t('journal.checkin')}</Title>
          {patch.isPending && (
            <Text size="xs" c="dimmed">
              …
            </Text>
          )}
        </Group>
        <Group justify="space-between" align="flex-end" wrap="wrap" gap="md">
          <Stack gap={6}>
            <Text size="sm" fw={500}>
              {t('journal.energy')}
            </Text>
            <EnergyPicker value={log?.energyLevel ?? null} onChange={(value) => save({ energyLevel: value })} />
          </Stack>
          {/* Said with a switch the evening question has replaced; it still counts. */}
          {log?.symptomFree === true && (
            <Group gap={4} wrap="nowrap">
              <Badge variant="light" color="green" tt="none">
                {t('journal.symptomFree')}
              </Badge>
              <CloseButton size="sm" aria-label={t('journal.symptomFreeRemove')} onClick={() => save({ symptomFree: null })} />
            </Group>
          )}
        </Group>
        <EveningQuestion date={date} log={log} usualMeals={usualMeals} onAddSymptom={onAddSymptom} />
        <SimpleGrid cols={{ base: 1, xs: 3 }} spacing="sm">
          <NumberInput
            label={t('journal.weightMorning')}
            value={weightMorning.value}
            onChange={weightMorning.setValue}
            onFocus={weightMorning.onFocus}
            onBlur={weightMorning.onBlurCommit((v) => commitNumber('weightMorningKg', v, log?.weightMorningKg))}
            decimalScale={1}
            decimalSeparator=","
            suffix=" kg"
            min={10}
            max={400}
            hideControls
          />
          <NumberInput
            label={t('journal.weightEvening')}
            value={weightEvening.value}
            onChange={weightEvening.setValue}
            onFocus={weightEvening.onFocus}
            onBlur={weightEvening.onBlurCommit((v) => commitNumber('weightEveningKg', v, log?.weightEveningKg))}
            decimalScale={1}
            decimalSeparator=","
            suffix=" kg"
            min={10}
            max={400}
            hideControls
          />
          <TimeInput
            label={t('journal.sleepStart')}
            value={sleep.value}
            onChange={(e) => sleep.setValue(e.currentTarget.value)}
            onFocus={sleep.onFocus}
            onBlur={sleep.onBlurCommit((v) => {
              const next = v ? nightTimestamp(date, v) : null;
              if (next !== (log?.sleepStartTime ?? null)) save({ sleepStartTime: next });
            })}
          />
        </SimpleGrid>
        <SimpleGrid cols={{ base: 1, xs: 3 }} spacing="sm">
          <NumberInput
            label={t('journal.urineVolume')}
            value={urine.value}
            onChange={urine.setValue}
            onFocus={urine.onFocus}
            onBlur={urine.onBlurCommit((v) => commitNumber('urinVolumeMl', v, log?.urinVolumeMl))}
            min={0}
            max={10000}
            step={50}
            hideControls
          />
          <Stack gap={6} style={{ gridColumn: 'span 2' }}>
            <Text size="sm" fw={500}>
              {t('journal.urineSg')}
            </Text>
            <SgPicker value={log?.urinSG ?? null} onChange={(value) => save({ urinSG: value })} />
          </Stack>
        </SimpleGrid>
        <Textarea
          label={t('journal.dayComment')}
          value={comment.value}
          onChange={(e) => comment.setValue(e.currentTarget.value)}
          onFocus={comment.onFocus}
          onBlur={comment.onBlurCommit((v) => {
            const next = v.trim() || null;
            if (next !== (log?.comment ?? null)) save({ comment: next });
          })}
          autosize
          minRows={2}
          maxRows={8}
        />
      </Stack>
    </Paper>
  );
}
