import { Badge, Button, Group, NumberInput, Popover, SegmentedControl, Stack, Text, UnstyledButton } from '@mantine/core';
import { IconArrowsExchange, IconCheck, IconClock, IconPill, IconX } from '@tabler/icons-react';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useSaveIntakeException } from '../../api/hooks';
import type { CatalogDto, MedicationDefDto, StandingIntakeDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { notifyError } from '../../lib/notify';
import { byPlan, isDifferent } from '../../lib/standing';

/** The standing medication of a day in one block: it counts by itself, a click on a time says what was different. */
export function StandingDay({ intakes, catalog }: { intakes: StandingIntakeDto[]; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  if (intakes.length === 0) return null;
  const meds = new Map(catalog.medications.map((med) => [med.id, med]));
  return (
    <Stack gap={6} data-testid="standing-day">
      <Group gap={6}>
        <IconPill size={16} color="var(--mantine-color-grape-6)" />
        <Text size="sm" fw={600}>
          {t('standing.title')}
        </Text>
        <Text size="xs" c="dimmed">
          {t('standing.hint')}
        </Text>
      </Group>
      {/* One line for each planned dose: during the first day of a trial the evening is another one than the morning. */}
      {byPlan(intakes).map((line) => {
        const med = meds.get(line.medicationId);
        return (
          <Group key={`${line.medicationId} ${line.dose}`} gap={6} pl={22}>
            <Text size="sm">
              {med?.name ?? '?'}
              {line.dose !== null ? ` ${line.dose.toLocaleString(locale)} ${med?.unit ?? ''}` : ''}
            </Text>
            {line.intakes.map((intake) => (
              <IntakeButton key={intake.time} intake={intake} med={med} />
            ))}
          </Group>
        );
      })}
    </Stack>
  );
}

function IntakeButton({ intake, med }: { intake: StandingIntakeDto; med: MedicationDefDto | undefined }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const [opened, setOpened] = useState(false);
  const due = intake.timestamp <= Date.now();
  const other = intake.taken && isDifferent(intake);
  const state = !intake.taken ? 'skipped' : other ? 'other' : due ? 'taken' : 'later';
  const look = {
    taken: { color: 'grape', variant: 'light', icon: <IconCheck size={12} />, text: undefined },
    later: { color: 'gray', variant: 'outline', icon: <IconClock size={12} />, text: undefined },
    // Black on orange, in the dark too: it has to stand out and stay readable.
    skipped: { color: '#ff922b', variant: 'filled', icon: <IconX size={12} />, text: '#1b1b1b' },
    other: { color: 'orange', variant: 'light', icon: <IconArrowsExchange size={12} />, text: undefined },
  }[state];
  const what = state === 'skipped' ? t('standing.skipped') : state === 'other' && intake.dose !== null ? `${intake.dose.toLocaleString(locale)} ${med?.unit ?? ''}` : '';
  return (
    <Popover opened={opened} onChange={setOpened} position="bottom-start" withArrow shadow="md" trapFocus>
      <Popover.Target>
        <UnstyledButton onClick={() => setOpened(!opened)} aria-label={t('standing.change', { name: med?.name ?? '?', time: intake.time, state: t(`standing.states.${state}`) })}>
          <Badge color={look.color} variant={look.variant} c={look.text} leftSection={look.icon} tt="none" style={{ cursor: 'pointer', fontVariantNumeric: 'tabular-nums' }}>
            {[intake.time, what].filter(Boolean).join(' · ')}
          </Badge>
        </UnstyledButton>
      </Popover.Target>
      <Popover.Dropdown>{opened && <IntakeForm intake={intake} unit={med?.unit ?? ''} onDone={() => setOpened(false)} />}</Popover.Dropdown>
    </Popover>
  );
}

type Choice = 'planned' | 'skipped' | 'other';

function IntakeForm({ intake, unit, onDone }: { intake: StandingIntakeDto; unit: string; onDone: () => void }) {
  const { t } = useTranslation();
  const save = useSaveIntakeException();
  const [choice, setChoice] = useState<Choice>(!intake.taken ? 'skipped' : isDifferent(intake) ? 'other' : 'planned');
  const [dose, setDose] = useState<number | string>(intake.dose ?? intake.plannedDose ?? '');
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        save
          .mutateAsync({
            medicationDefId: intake.medicationDefId,
            date: intake.date,
            time: intake.notedTime,
            taken: choice !== 'skipped',
            dose: choice === 'other' && dose !== '' ? Number(dose) : null,
            baseRev: intake.rev,
          })
          .then(onDone, notifyError);
      }}
    >
      <Stack gap="sm">
        <SegmentedControl
          size="xs"
          value={choice}
          onChange={(value) => setChoice(value as Choice)}
          data={(['planned', 'skipped', 'other'] as const).map((value) => ({ value, label: t(`standing.choices.${value}`) }))}
        />
        {choice === 'other' && (
          <NumberInput label={t('entry.dose')} value={dose} onChange={setDose} min={0} decimalScale={3} rightSection={<Text size="xs">{unit}</Text>} rightSectionWidth={48} required />
        )}
        <Group justify="flex-end">
          <Button size="xs" type="submit" loading={save.isPending}>
            {t('common.save')}
          </Button>
        </Group>
      </Stack>
    </form>
  );
}
