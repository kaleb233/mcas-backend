import {
  Alert,
  Anchor,
  Button,
  Checkbox,
  Grid,
  Group,
  Image,
  Paper,
  SegmentedControl,
  SimpleGrid,
  Skeleton,
  Stack,
  Switch,
  Tabs,
  Text,
  Textarea,
  Title,
  UnstyledButton,
} from '@mantine/core';
import { DatePickerInput } from '@mantine/dates';
import { IconCalendar, IconCheck, IconFileText, IconId, IconPrinter } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import dayjs from 'dayjs';
import { useEffect, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useAttachments, useCatalog, useProfile, useSaveProfile, useSchedules, useTrials } from '../../api/hooks';
import type { ProfileDto, ProfileInput } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale } from '../../i18n';
import { displayName, thumbnailUrl } from '../../lib/attachments';
import { formatDateShort, ISO, today } from '../../lib/dates';
import { notifyError, notifySuccess } from '../../lib/notify';
import { cleanInput, inputOf, isDirty } from '../../lib/profile';
import { isRunning } from '../../lib/standing';
import { triedMedications } from '../../lib/trials';
import { defaultJob, loadJob, PERIOD_PRESETS, periodFrom, REPORT_SECTIONS, saveJob, type ReportJob, type ReportSection } from '../../lib/reports';
import type { ReportsSearch, ReportsTab } from '../../router';
import { CardFaces, SupplementSheet } from './EmergencyCard';
import { ProfileForm } from './ProfileForm';

const PRINTABLE = ['image/jpeg', 'image/png'];

export function ReportsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as ReportsSearch;
  const tab: ReportsTab = search.tab ?? 'doctor';
  return (
    <>
      <PageHeader title={t('reports.title')} subtitle={t('reports.subtitle')} />
      <Tabs value={tab} onChange={(value) => void navigate({ to: '/reports', search: { tab: (value as ReportsTab) ?? 'doctor' } })} keepMounted={false}>
        <Tabs.List mb="lg">
          <Tabs.Tab value="doctor" leftSection={<IconFileText size={16} />}>
            {t('reports.tabDoctor')}
          </Tabs.Tab>
          <Tabs.Tab value="card" leftSection={<IconId size={16} />}>
            {t('reports.tabCard')}
          </Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="doctor">
          <DoctorReportBuilder onEditProfile={() => void navigate({ to: '/reports', search: { tab: 'card' } })} />
        </Tabs.Panel>
        <Tabs.Panel value="card">
          <CardEditor />
        </Tabs.Panel>
      </Tabs>
    </>
  );
}

function DoctorReportBuilder({ onEditProfile }: { onEditProfile: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const profile = useProfile();
  const [job, setJob] = useState<ReportJob>(() => loadJob() ?? defaultJob(today()));
  const photos = useAttachments({ from: job.from, to: job.to, kind: 'PHOTO' });
  const printable = (photos.data ?? []).filter((photo) => photo.available !== false && PRINTABLE.includes(photo.mime));
  const preset = PERIOD_PRESETS.find((months) => job.to === today() && job.from === periodFrom(job.to, months));

  const update = (patch: Partial<ReportJob>) =>
    setJob((old) => {
      const next = { ...old, ...patch };
      saveJob(next);
      return next;
    });
  const dateInput = (label: string, value: string, onChange: (value: string) => void, min?: string) => (
    <DatePickerInput
      label={label}
      value={value}
      onChange={(next) => next && onChange(dayjs(next).format(ISO))}
      valueFormatter={({ date }) => (date ? formatDateShort(dayjs(date as string).format(ISO), locale) : '')}
      leftSection={<IconCalendar size={16} />}
      minDate={min}
      maxDate={today()}
    />
  );

  return (
    <Grid gap="lg">
      <Grid.Col span={{ base: 12, lg: 7 }}>
        <Stack gap="lg">
          {profile.data && profile.data.rev === 0 && (
            <Alert color="blue" variant="light">
              {t('reports.profileMissing')}{' '}
              <Anchor component="button" onClick={onEditProfile}>
                {t('reports.tabCard')}
              </Anchor>
            </Alert>
          )}
          <Paper className="mcas-card" p="md">
            <Title order={5} mb="xs">
              {t('reports.period')}
            </Title>
            <SegmentedControl
              value={preset ? String(preset) : ''}
              onChange={(value) => update({ to: today(), from: periodFrom(today(), Number(value)) })}
              data={PERIOD_PRESETS.map((months) => ({ value: String(months), label: t(`reports.preset${months}`) }))}
              mb="sm"
            />
            <Group grow>
              {dateInput(t('common.from'), job.from, (from) => update({ from, to: job.to < from ? from : job.to }))}
              {dateInput(t('common.to'), job.to, (to) => update({ to }), job.from)}
            </Group>
          </Paper>
          <Paper className="mcas-card" p="md">
            <Title order={5} mb="xs">
              {t('reports.sectionsTitle')}
            </Title>
            <Checkbox.Group value={job.sections} onChange={(sections) => update({ sections: REPORT_SECTIONS.filter((s) => sections.includes(s)) as ReportSection[] })}>
              <SimpleGrid cols={{ base: 1, sm: 2 }} spacing={6}>
                {REPORT_SECTIONS.map((section) => (
                  <Checkbox key={section} value={section} label={t(`reports.sections.${section}`)} />
                ))}
              </SimpleGrid>
            </Checkbox.Group>
            <Switch
              mt="md"
              label={t('reports.includeNotes')}
              description={t('reports.includeNotesHint')}
              checked={job.includeNotes}
              onChange={(e) => update({ includeNotes: e.currentTarget.checked })}
            />
          </Paper>
          <Paper className="mcas-card" p="md">
            <Textarea
              label={t('reports.concerns')}
              description={t('reports.concernsHint')}
              value={job.concerns}
              onChange={(e) => update({ concerns: e.currentTarget.value })}
              autosize
              minRows={3}
            />
          </Paper>
          <Group>
            <Button
              leftSection={<IconPrinter size={16} />}
              onClick={() => {
                saveJob(job);
                window.open('/print/report', '_blank');
              }}
            >
              {t('reports.preview')}
            </Button>
          </Group>
        </Stack>
      </Grid.Col>
      <Grid.Col span={{ base: 12, lg: 5 }}>
        <Paper className="mcas-card" p="md">
          <Title order={5}>{t('reports.photos')}</Title>
          <Text size="xs" c="dimmed" mb="sm">
            {t('reports.photosHint')}
          </Text>
          {!photos.data ? (
            <Skeleton h={120} />
          ) : printable.length === 0 ? (
            <Text size="sm" c="dimmed">
              {t('reports.noPhotos')}
            </Text>
          ) : (
            <SimpleGrid cols={3} spacing="xs">
              {printable.map((photo) => {
                const selected = job.photoIds.includes(photo.id);
                return (
                  <UnstyledButton
                    key={photo.id}
                    onClick={() => update({ photoIds: selected ? job.photoIds.filter((id) => id !== photo.id) : [...job.photoIds, photo.id] })}
                    aria-pressed={selected}
                    aria-label={displayName(photo)}
                    style={{
                      position: 'relative',
                      borderRadius: 8,
                      outline: selected ? '3px solid var(--mantine-primary-color-filled)' : '1px solid var(--mcas-outline-variant)',
                      overflow: 'hidden',
                    }}
                  >
                    <Image src={thumbnailUrl(photo.id)} alt={displayName(photo)} h={84} fit="cover" />
                    {selected && (
                      <IconCheck size={18} style={{ position: 'absolute', top: 4, right: 4, color: 'white', background: 'var(--mantine-primary-color-filled)', borderRadius: 9 }} />
                    )}
                    <Text size="10px" px={4} py={2} truncate>
                      {formatDateShort(photo.date, locale)} · {displayName(photo)}
                    </Text>
                  </UnstyledButton>
                );
              })}
            </SimpleGrid>
          )}
        </Paper>
      </Grid.Col>
    </Grid>
  );
}

function CardEditor() {
  const { t } = useTranslation();
  const profile = useProfile();
  const catalog = useCatalog();
  const schedules = useSchedules();
  const trials = useTrials();
  const save = useSaveProfile();
  const [draft, setDraft] = useState<ProfileInput | null>(null);
  const [overflow, setOverflow] = useState(false);

  // A new saved state (also from another tab) replaces the draft.
  useEffect(() => {
    if (profile.data) setDraft(inputOf(profile.data));
  }, [profile.data]);

  if (!profile.data || !catalog.data || !draft) return <Skeleton h={400} radius="lg" />;
  const saved = profile.data;
  const dirty = isDirty(saved, draft);
  const clean = cleanInput(draft);
  const preview: ProfileDto = { ...clean, rev: saved.rev, updatedAt: saved.updatedAt };
  const todayIso = today();
  const phases = (schedules.data ?? []).filter((phase) => isRunning(phase, todayIso));
  const tried = triedMedications(trials.data ?? [], phases);

  const submit = async () => {
    try {
      await save.mutateAsync({ ...clean, baseRev: saved.rev });
      notifySuccess(t('profile.saved'));
    } catch (error) {
      notifyError(error);
      if (isApiError(error, 'stale')) void profile.refetch();
    }
  };

  return (
    <Grid gap="lg">
      <Grid.Col span={{ base: 12, lg: 7 }}>
        <Stack gap="md">
          <Text size="sm" c="dimmed">
            {t('profile.hint')}
          </Text>
          <ProfileForm value={draft} onChange={setDraft} catalog={catalog.data} />
        </Stack>
      </Grid.Col>
      <Grid.Col span={{ base: 12, lg: 5 }}>
        <Stack gap="md" style={{ position: 'sticky', top: 76 }}>
          <Group gap="xs">
            <Button onClick={() => void submit()} loading={save.isPending} disabled={!dirty}>
              {t('profile.save')}
            </Button>
            <Button
              variant="light"
              leftSection={<IconPrinter size={16} />}
              disabled={dirty || saved.rev === 0}
              onClick={() => window.open('/print/card', '_blank')}
            >
              {t('profile.print')}
            </Button>
          </Group>
          {dirty && (
            <Text size="xs" c="orange">
              {t('profile.unsaved')}
            </Text>
          )}
          {overflow && (
            <Alert color="yellow" variant="light">
              {t('profile.overflow')}
            </Alert>
          )}
          <Paper className="mcas-card" p="md" style={{ background: '#ffffff', color: '#111111', overflowX: 'auto' }}>
            <Text size="xs" c="#555" mb="xs">
              {t('profile.preview')}
            </Text>
            <CardFaces profile={preview} layout="column" onOverflow={setOverflow} />
            <SupplementSheet profile={preview} catalog={catalog.data} phases={phases} tried={tried} />
          </Paper>
        </Stack>
      </Grid.Col>
    </Grid>
  );
}
