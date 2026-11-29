import { ActionIcon, Button, Grid, Group, Paper, Select, Stack, Switch, Text, Textarea, TextInput, Title } from '@mantine/core';
import { DatePickerInput } from '@mantine/dates';
import { IconCalendar, IconDownload, IconPlus, IconTrash } from '@tabler/icons-react';
import dayjs from 'dayjs';
import type { ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import type { CatalogDto, ProfileInput } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, ISO, today } from '../../lib/dates';
import {
  BLOOD_TYPES,
  DIAGNOSIS_STATUSES,
  emergencyMedsFromCatalog,
  INTOLERANCE_KINDS,
  intolerancesFromFoods,
} from '../../lib/profile';

function Rows<T>({
  items,
  onChange,
  make,
  addLabel,
  render,
}: {
  items: T[];
  onChange: (items: T[]) => void;
  make: () => T;
  addLabel: string;
  render: (item: T, update: (patch: Partial<T>) => void, index: number) => ReactNode;
}) {
  const { t } = useTranslation();
  return (
    <Stack gap="xs">
      {items.map((item, index) => (
        <Group key={index} align="flex-end" wrap="nowrap" gap="xs">
          <div style={{ flex: 1, minWidth: 0 }}>{render(item, (patch) => onChange(items.map((x, i) => (i === index ? { ...x, ...patch } : x))), index)}</div>
          <ActionIcon variant="subtle" color="red" mb={4} onClick={() => onChange(items.filter((_, i) => i !== index))} aria-label={t('profile.remove')}>
            <IconTrash size={16} />
          </ActionIcon>
        </Group>
      ))}
      <Group>
        <Button variant="light" size="xs" leftSection={<IconPlus size={14} />} onClick={() => onChange([...items, make()])}>
          {addLabel}
        </Button>
      </Group>
    </Stack>
  );
}

function Block({ title, hint, children }: { title: string; hint?: string; children: ReactNode }) {
  return (
    <Paper className="mcas-card" p="md">
      <Title order={5}>{title}</Title>
      {hint && (
        <Text size="xs" c="dimmed" mb="xs">
          {hint}
        </Text>
      )}
      <Stack gap="xs" mt={hint ? 0 : 'xs'}>
        {children}
      </Stack>
    </Paper>
  );
}

function DateField({ label, value, onChange }: { label: string; value: string | null; onChange: (value: string | null) => void }) {
  const locale = currentLocale();
  return (
    <DatePickerInput
      label={label}
      value={value}
      onChange={(next) => onChange(next ? dayjs(next).format(ISO) : null)}
      valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
      leftSection={<IconCalendar size={16} />}
      maxDate={today()}
      clearable
    />
  );
}

/** Everything is entered by the person; the catalogue only helps with names, never with doses. */
export function ProfileForm({ value, onChange, catalog }: { value: ProfileInput; onChange: (next: ProfileInput) => void; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const set = (patch: Partial<ProfileInput>) => onChange({ ...value, ...patch });
  const catalogMeds = emergencyMedsFromCatalog(catalog, value.emergencyMeds);
  const avoidFoods = intolerancesFromFoods(catalog, value.intolerances);
  return (
    <Stack gap="md">
      <Block title={t('profile.person')}>
        <Grid gap="sm">
          <Grid.Col span={{ base: 12, sm: 6 }}>
            <TextInput label={t('profile.name')} value={value.name ?? ''} onChange={(e) => set({ name: e.currentTarget.value })} />
          </Grid.Col>
          <Grid.Col span={{ base: 6, sm: 3 }}>
            <DateField label={t('profile.birthDate')} value={value.birthDate} onChange={(birthDate) => set({ birthDate })} />
          </Grid.Col>
          <Grid.Col span={{ base: 6, sm: 3 }}>
            <Select
              label={t('profile.bloodType')}
              data={BLOOD_TYPES.map((type) => ({ value: type, label: type.replace('-', '−') }))}
              value={value.bloodType}
              onChange={(bloodType) => set({ bloodType })}
              clearable
            />
          </Grid.Col>
        </Grid>
        <Text size="xs" c="dimmed">
          {t('profile.bloodTypeHint')}
        </Text>
      </Block>

      <Block title={t('profile.diagnoses')} hint={t('profile.diagnosesHint')}>
        <Rows
          items={value.diagnoses}
          onChange={(diagnoses) => set({ diagnoses })}
          make={() => ({ text: '', status: 'CONFIRMED', since: null })}
          addLabel={t('profile.addDiagnosis')}
          render={(item, update) => (
            <Group grow align="flex-end" gap="xs">
              <TextInput label={t('profile.diagnosis')} value={item.text} onChange={(e) => update({ text: e.currentTarget.value })} style={{ flexGrow: 3 }} />
              <Select
                label={t('profile.status')}
                data={DIAGNOSIS_STATUSES.map((status) => ({ value: status, label: t(`profile.statuses.${status}`) }))}
                value={item.status}
                onChange={(status) => status && update({ status })}
                allowDeselect={false}
              />
              <TextInput label={t('profile.since')} value={item.since ?? ''} onChange={(e) => update({ since: e.currentTarget.value })} />
            </Group>
          )}
        />
      </Block>

      <Block title={t('profile.emergencyMeds')} hint={t('profile.emergencyMedsHint')}>
        <Rows
          items={value.emergencyMeds}
          onChange={(emergencyMeds) => set({ emergencyMeds })}
          make={() => ({ medicationDefId: null, name: '', dose: null, instructions: null })}
          addLabel={t('profile.addMedication')}
          render={(item, update) => (
            <Stack gap={4}>
              <Group grow align="flex-end" gap="xs">
                <TextInput label={t('profile.medName')} value={item.name} onChange={(e) => update({ name: e.currentTarget.value })} />
                <TextInput label={t('profile.dose')} value={item.dose ?? ''} onChange={(e) => update({ dose: e.currentTarget.value })} />
              </Group>
              <TextInput label={t('profile.instructions')} value={item.instructions ?? ''} onChange={(e) => update({ instructions: e.currentTarget.value })} />
            </Stack>
          )}
        />
        {catalogMeds.length > 0 && (
          <Group gap="xs">
            <Button
              size="xs"
              variant="subtle"
              leftSection={<IconDownload size={14} />}
              onClick={() => set({ emergencyMeds: [...value.emergencyMeds, ...catalogMeds] })}
            >
              {t('profile.fromCatalog', { n: catalogMeds.length })}
            </Button>
            <Text size="xs" c="dimmed">
              {t('profile.fromCatalogHint')}
            </Text>
          </Group>
        )}
      </Block>

      <Block title={t('profile.plan')} hint={t('profile.planHint')}>
        <Textarea
          label={t('profile.plan')}
          value={value.emergencyPlan ?? ''}
          onChange={(e) => set({ emergencyPlan: e.currentTarget.value })}
          autosize
          minRows={3}
        />
        <Group grow align="flex-end" gap="xs">
          <TextInput label={t('profile.planAuthor')} value={value.emergencyPlanAuthor ?? ''} onChange={(e) => set({ emergencyPlanAuthor: e.currentTarget.value })} />
          <DateField label={t('profile.planDate')} value={value.emergencyPlanDate} onChange={(emergencyPlanDate) => set({ emergencyPlanDate })} />
        </Group>
      </Block>

      <Block title={t('profile.intolerances')} hint={t('profile.intolerancesHint')}>
        <Rows
          items={value.intolerances}
          onChange={(intolerances) => set({ intolerances })}
          make={() => ({ substance: '', kind: 'DRUG', reaction: null, severe: false })}
          addLabel={t('profile.addIntolerance')}
          render={(item, update) => (
            <Group grow align="flex-end" gap="xs">
              <TextInput label={t('profile.substance')} value={item.substance} onChange={(e) => update({ substance: e.currentTarget.value })} />
              <Select
                label={t('profile.kind')}
                data={INTOLERANCE_KINDS.map((kind) => ({ value: kind, label: t(`profile.kinds.${kind}`) }))}
                value={item.kind}
                onChange={(kind) => kind && update({ kind })}
                allowDeselect={false}
              />
              <TextInput label={t('profile.reaction')} value={item.reaction ?? ''} onChange={(e) => update({ reaction: e.currentTarget.value })} />
              <Switch label={t('profile.severe')} checked={item.severe} onChange={(e) => update({ severe: e.currentTarget.checked })} mb={8} />
            </Group>
          )}
        />
        {avoidFoods.length > 0 && (
          <Group>
            <Button
              size="xs"
              variant="subtle"
              leftSection={<IconDownload size={14} />}
              onClick={() => set({ intolerances: [...value.intolerances, ...avoidFoods] })}
            >
              {t('profile.fromFoods', { n: avoidFoods.length })}
            </Button>
          </Group>
        )}
      </Block>

      <Block title={t('profile.anesthesia')}>
        <Textarea
          label={t('profile.anesthesia')}
          description={t('profile.anesthesiaHint')}
          value={value.anesthesiaNotes ?? ''}
          onChange={(e) => set({ anesthesiaNotes: e.currentTarget.value })}
          autosize
          minRows={2}
        />
      </Block>

      <Block title={t('profile.contacts')}>
        <Rows
          items={value.contacts}
          onChange={(contacts) => set({ contacts })}
          make={() => ({ name: '', relation: null, phone: '' })}
          addLabel={t('profile.addContact')}
          render={(item, update) => (
            <Group grow align="flex-end" gap="xs">
              <TextInput label={t('profile.contactName')} value={item.name} onChange={(e) => update({ name: e.currentTarget.value })} />
              <TextInput label={t('profile.relation')} value={item.relation ?? ''} onChange={(e) => update({ relation: e.currentTarget.value })} />
              <TextInput label={t('profile.phone')} value={item.phone} onChange={(e) => update({ phone: e.currentTarget.value })} />
            </Group>
          )}
        />
      </Block>

      <Block title={t('profile.doctors')}>
        <Rows
          items={value.doctors}
          onChange={(doctors) => set({ doctors })}
          make={() => ({ name: '', specialty: null, phone: null, address: null })}
          addLabel={t('profile.addDoctor')}
          render={(item, update) => (
            <Stack gap={4}>
              <Group grow align="flex-end" gap="xs">
                <TextInput label={t('profile.doctorName')} value={item.name} onChange={(e) => update({ name: e.currentTarget.value })} />
                <TextInput label={t('profile.specialty')} value={item.specialty ?? ''} onChange={(e) => update({ specialty: e.currentTarget.value })} />
                <TextInput label={t('profile.phone')} value={item.phone ?? ''} onChange={(e) => update({ phone: e.currentTarget.value })} />
              </Group>
              <TextInput label={t('profile.address')} value={item.address ?? ''} onChange={(e) => update({ address: e.currentTarget.value })} />
            </Stack>
          )}
        />
      </Block>

      <Block title={t('profile.notes')}>
        <Textarea label={t('profile.notes')} value={value.notes ?? ''} onChange={(e) => set({ notes: e.currentTarget.value })} autosize minRows={2} />
      </Block>
    </Stack>
  );
}
