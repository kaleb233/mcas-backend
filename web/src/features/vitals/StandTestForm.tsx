import { Alert, Button, Grid, Group, NumberInput, Paper, SegmentedControl, Stack, Switch, Text, TextInput, Title } from '@mantine/core';
import { DatePickerInput, TimeInput } from '@mantine/dates';
import { IconCalendar } from '@tabler/icons-react';
import dayjs from 'dayjs';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSaveStandTest } from '../../api/hooks';
import type { StandTestDto, StandTestReadingDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, ISO, timeOf, timestampAt, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { cleanReadings, hasAlarm, PROTOCOLS, readingIssues } from '../../lib/vitals';
import { AlarmBanner, allMinutes, ProtocolInfo, ReadingsEditor } from './StandTestParts';

export interface StandTestFormValues {
  date: string;
  time: string;
  protocol: string;
  mode: string;
  status: string;
  abortedAtMinute: number | null;
  abortReason: string | null;
  readings: StandTestReadingDto[];
  comment: string;
}

export function formValuesOf(test: StandTestDto): StandTestFormValues {
  return {
    date: test.date,
    time: timeOf(test.startTime),
    protocol: test.protocol,
    mode: test.mode,
    status: test.status,
    abortedAtMinute: test.abortedAtMinute,
    abortReason: test.abortReason,
    readings: test.readings,
    comment: test.comment ?? '',
  };
}

export function emptyFormValues(): StandTestFormValues {
  return {
    date: today(),
    time: '09:00',
    protocol: 'NASA_LEAN',
    mode: 'MANUAL',
    status: 'COMPLETED',
    abortedAtMinute: null,
    abortReason: null,
    readings: [],
    comment: '',
  };
}

const SUPINE_DEFAULT = [8, 9, 10];

/** A test entered afterwards (from a practice or paper) or edited later: the same table without a clock. */
export function StandTestForm({
  initial,
  existing,
  onSaved,
  onCancel,
}: {
  initial: StandTestFormValues;
  existing?: StandTestDto;
  onSaved: (test: StandTestDto) => void;
  onCancel: () => void;
}) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const save = useSaveStandTest();
  const [values, setValues] = useState(initial);
  const [allSupine, setAllSupine] = useState(initial.readings.some((r) => r.phase === 'SUPINE' && r.minute < 8));
  const [problem, setProblem] = useState<string | null>(null);
  const set = (patch: Partial<StandTestFormValues>) => setValues((old) => ({ ...old, ...patch }));
  const aborted = values.status === 'ABORTED';

  const submit = async () => {
    const readings = cleanReadings(values.readings);
    const issues = readingIssues(readings);
    if (readings.length === 0) return setProblem(t('standTest.readingsEmpty'));
    if (issues.length > 0) {
      return setProblem(
        t('standTest.bpPairIssue', { minutes: issues.map((r) => `${t(`standTest.phases.${r.phase}`)} ${r.minute}`).join(', ') }),
      );
    }
    if (aborted && !values.abortReason) return setProblem(t('standTest.abortReasonMissing'));
    if (!values.time) return;
    setProblem(null);
    try {
      const saved = await save.mutateAsync({
        id: existing?.id,
        input: {
          date: values.date,
          startTime: timestampAt(values.date, values.time),
          protocol: values.protocol,
          mode: values.mode,
          status: values.status,
          abortedAtMinute: aborted ? values.abortedAtMinute : null,
          abortReason: aborted ? values.abortReason : null,
          readings,
          comment: values.comment.trim() || null,
          baseRev: existing?.rev ?? null,
        },
      });
      onSaved(saved);
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void submit();
      }}
    >
      <Stack gap="lg">
        <Paper className="mcas-card" p="md">
          <Grid gap="md">
            <Grid.Col span={{ base: 12, sm: 6, md: 3 }}>
              <DatePickerInput
                label={t('common.date')}
                value={values.date}
                onChange={(value) => value && set({ date: dayjs(value).format(ISO) })}
                valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
                leftSection={<IconCalendar size={16} />}
                maxDate={today()}
              />
            </Grid.Col>
            <Grid.Col span={{ base: 12, sm: 6, md: 3 }}>
              <TimeInput label={t('standTest.startTime')} value={values.time} onChange={(e) => set({ time: e.currentTarget.value })} required />
            </Grid.Col>
            <Grid.Col span={{ base: 12, md: 6 }}>
              <Stack gap={4}>
                <Text size="sm" fw={500}>
                  {t('standTest.protocol')}
                </Text>
                <SegmentedControl
                  value={values.protocol}
                  onChange={(protocol) => set({ protocol })}
                  data={PROTOCOLS.map((value) => ({ value, label: t(`standTest.protocols.${value}`) }))}
                />
              </Stack>
            </Grid.Col>
            <Grid.Col span={12}>
              <ProtocolInfo protocol={values.protocol} />
            </Grid.Col>
            <Grid.Col span={{ base: 12, md: 4 }}>
              <Stack gap={4}>
                <Text size="sm" fw={500}>
                  {t('standTest.status')}
                </Text>
                <SegmentedControl
                  value={values.status}
                  onChange={(status) => set({ status })}
                  data={(['COMPLETED', 'ABORTED'] as const).map((value) => ({ value, label: t(`standTest.statuses.${value}`) }))}
                />
              </Stack>
            </Grid.Col>
            {aborted && (
              <>
                <Grid.Col span={{ base: 12, sm: 6, md: 3 }}>
                  <NumberInput
                    label={t('standTest.abortedAtMinute')}
                    description={t('standTest.abortedAtMinuteHint')}
                    value={values.abortedAtMinute ?? ''}
                    onChange={(value) => set({ abortedAtMinute: value === '' ? null : Number(value) })}
                    min={0}
                    max={30}
                    allowDecimal={false}
                  />
                </Grid.Col>
                <Grid.Col span={{ base: 12, sm: 6, md: 5 }}>
                  <Stack gap={4}>
                    <Text size="sm" fw={500}>
                      {t('standTest.abortReason')}
                    </Text>
                    <SegmentedControl
                      value={values.abortReason ?? ''}
                      onChange={(abortReason) => set({ abortReason })}
                      data={(['SYMPTOMS', 'OTHER'] as const).map((value) => ({ value, label: t(`standTest.abortReasons.${value}`) }))}
                    />
                  </Stack>
                </Grid.Col>
              </>
            )}
          </Grid>
        </Paper>

        {hasAlarm(values.readings) && <AlarmBanner />}

        <Grid gap="lg">
          <Grid.Col span={{ base: 12, lg: 6 }}>
            <Paper className="mcas-card" p="md">
              <Group justify="space-between" mb="xs">
                <Title order={5}>{t('standTest.phaseSupine')}</Title>
                <Switch size="xs" label={t('standTest.allMinutes')} checked={allSupine} onChange={(e) => setAllSupine(e.currentTarget.checked)} />
              </Group>
              <ReadingsEditor
                phase="SUPINE"
                minutes={allSupine ? allMinutes('SUPINE') : SUPINE_DEFAULT}
                readings={values.readings}
                onChange={(readings) => set({ readings })}
              />
            </Paper>
          </Grid.Col>
          <Grid.Col span={{ base: 12, lg: 6 }}>
            <Paper className="mcas-card" p="md">
              <Title order={5} mb="xs">
                {t('standTest.phaseStanding')}
              </Title>
              <ReadingsEditor phase="STANDING" minutes={allMinutes('STANDING')} readings={values.readings} onChange={(readings) => set({ readings })} />
            </Paper>
          </Grid.Col>
        </Grid>
        <Text size="xs" c="dimmed">
          {t('standTest.plannedHint')}
        </Text>

        <TextInput label={t('common.comment')} value={values.comment} onChange={(e) => set({ comment: e.currentTarget.value })} />
        {problem && (
          <Alert color="red" variant="light">
            {problem}
          </Alert>
        )}
        <Group justify="flex-end">
          <Button variant="default" onClick={onCancel}>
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
