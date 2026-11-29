import {
  Alert,
  Anchor,
  Badge,
  Button,
  FileButton,
  Group,
  List,
  Modal,
  NumberInput,
  Paper,
  PasswordInput,
  Radio,
  SegmentedControl,
  Select,
  SimpleGrid,
  Stack,
  Switch,
  Table,
  Tabs,
  Text,
  TextInput,
  Title,
  useMantineColorScheme,
} from '@mantine/core';
import { IconDatabaseImport, IconDownload, IconPlus, IconRestore, IconTrash, IconUpload } from '@tabler/icons-react';
import { useQueryClient } from '@tanstack/react-query';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api, isApiError } from '../../api/client';
import { keys, useBackups, useCatalog, useCleanupFiles, useFileStats, useImport, useInfo, useMe, useSaveCatalogItem, type ImportMode } from '../../api/hooks';
import type { BackupDto, CatalogDto, ContainerDto, ImportReportDto, LabTestDto, SymptomDefDto, TagDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { currentLocale, setLanguage, type Language } from '../../i18n';
import { TAG_CATEGORY_COLORS } from '../../lib/colors';
import { formatBytes } from '../../lib/attachments';
import { formatDateTime } from '../../lib/dates';
import { CATEGORY_COLORS, LAB_CATEGORIES, labTestName, SPECIMENS } from '../../lib/labs';
import { notifyError, notifySuccess } from '../../lib/notify';
import type { SettingsSearch } from '../../router';
import { useModalItem } from '../../lib/useModalItem';
import { ORGAN_COLORS, ORGAN_SYSTEMS, symptomName } from '../../lib/symptoms';
import { CatalogActions, runSave } from '../catalog/CatalogShared';
import { DevicesTab } from './DevicesTab';

export type SettingsTab = 'data' | 'backups' | 'catalogs' | 'devices' | 'account' | 'appearance' | 'about';

export function SettingsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as SettingsSearch;
  const tab = search.tab ?? 'data';
  return (
    <>
      <PageHeader title={t('settings.title')} />
      <Tabs value={tab} onChange={(value) => void navigate({ to: '/settings', search: { tab: (value ?? 'data') as SettingsTab } })} keepMounted={false}>
        <Tabs.List mb="lg">
          <Tabs.Tab value="data">{t('settings.data')}</Tabs.Tab>
          <Tabs.Tab value="backups">{t('settings.backups')}</Tabs.Tab>
          <Tabs.Tab value="catalogs">{t('settings.catalogs')}</Tabs.Tab>
          <Tabs.Tab value="devices">{t('settings.devices')}</Tabs.Tab>
          <Tabs.Tab value="account">{t('settings.account')}</Tabs.Tab>
          <Tabs.Tab value="appearance">{t('settings.appearance')}</Tabs.Tab>
          <Tabs.Tab value="about">{t('settings.about')}</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="data">
          <DataTab />
        </Tabs.Panel>
        <Tabs.Panel value="backups">
          <BackupsTab />
        </Tabs.Panel>
        <Tabs.Panel value="catalogs">
          <CatalogsTab />
        </Tabs.Panel>
        <Tabs.Panel value="devices">
          <DevicesTab />
        </Tabs.Panel>
        <Tabs.Panel value="account">
          <AccountTab />
        </Tabs.Panel>
        <Tabs.Panel value="appearance">
          <AppearanceTab />
        </Tabs.Panel>
        <Tabs.Panel value="about">
          <AboutTab />
        </Tabs.Panel>
      </Tabs>
    </>
  );
}

// ---- Data: import / export -----------------------------------------------------------------

function DataTab() {
  const { t } = useTranslation();
  const importer = useImport();
  const [file, setFile] = useState<File | null>(null);
  const [mode, setMode] = useState<ImportMode>('merge');
  const [report, setReport] = useState<ImportReportDto | null>(null);
  const [askForce, setAskForce] = useState(false);

  const run = async (force: boolean) => {
    if (!file) return;
    setAskForce(false);
    try {
      setReport(await importer.mutateAsync({ file, mode, force }));
    } catch (error) {
      if (isApiError(error, 'backup_older')) setAskForce(true);
      else notifyError(error);
    }
  };

  return (
    <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="lg">
      <Paper className="mcas-card" p="lg">
        <Stack>
          <Title order={4}>{t('importer.title')}</Title>
          <Text size="sm" c="dimmed">
            {t('importer.text')}
          </Text>
          <Radio.Group value={mode} onChange={(value) => setMode(value as ImportMode)} label={t('importer.mode')}>
            <Stack gap="xs" mt={6}>
              <Radio value="merge" label={t('importer.merge')} description={t('importer.mergeHint')} />
              <Radio value="add" label={t('importer.add')} description={t('importer.addHint')} />
              <Radio value="replace" label={t('importer.replace')} description={t('importer.replaceHint')} color="red" />
            </Stack>
          </Radio.Group>
          <Group>
            <FileButton onChange={setFile} accept=".db,.zip,application/zip,application/octet-stream">
              {(props) => (
                <Button variant="default" leftSection={<IconUpload size={16} />} {...props}>
                  {t('importer.chooseFile')}
                </Button>
              )}
            </FileButton>
            {file && (
              <Text size="sm" truncate maw={260}>
                {file.name}
              </Text>
            )}
          </Group>
          <Button
            leftSection={<IconDatabaseImport size={18} />}
            disabled={!file}
            loading={importer.isPending}
            color={mode === 'replace' ? 'red' : undefined}
            onClick={() => void run(false)}
          >
            {importer.isPending ? t('importer.running') : t('importer.start')}
          </Button>
        </Stack>
      </Paper>

      <Paper className="mcas-card" p="lg">
        <Stack>
          <Title order={4}>{t('exporter.title')}</Title>
          <Stack gap={4}>
            <Button component="a" href="/api/export/app-csv" variant="light" leftSection={<IconDownload size={16} />} w="fit-content">
              {t('exporter.appCsv')}
            </Button>
            <Text size="sm" c="dimmed">
              {t('exporter.appCsvHint')}
            </Text>
          </Stack>
          <Stack gap={4}>
            <Button component="a" href="/api/export/full" variant="light" leftSection={<IconDownload size={16} />} w="fit-content">
              {t('exporter.full')}
            </Button>
            <Text size="sm" c="dimmed">
              {t('exporter.fullHint')}
            </Text>
          </Stack>
        </Stack>
      </Paper>

      {report && (
        <Paper className="mcas-card" p="lg" style={{ gridColumn: '1 / -1' }}>
          <ImportReport report={report} />
        </Paper>
      )}

      <Modal opened={askForce} onClose={() => setAskForce(false)} title={<Text fw={700}>{t('importer.olderTitle')}</Text>}>
        <Stack>
          <Text>{t('importer.olderText')}</Text>
          <Group justify="flex-end">
            <Button variant="default" onClick={() => setAskForce(false)}>
              {t('common.cancel')}
            </Button>
            <Button color="orange" onClick={() => void run(true)}>
              {t('importer.forceImport')}
            </Button>
          </Group>
        </Stack>
      </Modal>
    </SimpleGrid>
  );
}

function ImportReport({ report }: { report: ImportReportDto }) {
  const { t } = useTranslation();
  return (
    <Stack>
      <Group justify="space-between">
        <Title order={4}>{t('importer.report')}</Title>
        <Badge variant="light">{report.format}</Badge>
      </Group>
      {report.preImportBackup && (
        <Text size="sm" c="dimmed">
          {t('importer.preImportBackup', { name: report.preImportBackup })}
        </Text>
      )}
      <Table.ScrollContainer minWidth={560}>
        <Table striped>
          <Table.Thead>
            <Table.Tr>
              <Table.Th>{t('importer.table')}</Table.Th>
              <Table.Th>{t('importer.inserted')}</Table.Th>
              <Table.Th>{t('importer.updated')}</Table.Th>
              <Table.Th>{t('importer.unchanged')}</Table.Th>
              <Table.Th>{t('importer.deletedCol')}</Table.Th>
              <Table.Th>{t('importer.skipped')}</Table.Th>
            </Table.Tr>
          </Table.Thead>
          <Table.Tbody>
            {report.tables.map((row) => (
              <Table.Tr key={row.table}>
                <Table.Td>{t(`importer.tables.${row.table}`, { defaultValue: row.table })}</Table.Td>
                <Table.Td>{row.inserted}</Table.Td>
                <Table.Td>{row.updated}</Table.Td>
                <Table.Td>{row.unchanged}</Table.Td>
                <Table.Td>{row.deleted}</Table.Td>
                <Table.Td>{row.skipped}</Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      </Table.ScrollContainer>
      {report.conflicts.length > 0 && (
        <Alert color="yellow" title={`${t('importer.conflicts')} (${report.conflicts.length})`}>
          <List size="sm">
            {report.conflicts.slice(0, 20).map((conflict) => (
              <List.Item key={`${conflict.table}-${conflict.id}`}>
                {t(`importer.tables.${conflict.table}`, { defaultValue: conflict.table })}:{' '}
                {t(`importer.conflictKinds.${conflict.kind}`, { defaultValue: conflict.kind })}
                {conflict.fields.length > 0 && ` (${conflict.fields.join(', ')})`}
              </List.Item>
            ))}
          </List>
        </Alert>
      )}
      {report.warnings.length > 0 && (
        <Alert color="gray" title={t('importer.warnings')}>
          <List size="sm">
            {report.warnings.slice(0, 20).map((warning) => (
              <List.Item key={warning}>{warning}</List.Item>
            ))}
          </List>
        </Alert>
      )}
    </Stack>
  );
}

// ---- Backups -------------------------------------------------------------------------------

function BackupsTab() {
  const { t } = useTranslation();
  const client = useQueryClient();
  const backups = useBackups();
  const [busy, setBusy] = useState(false);
  const [restoring, setRestoring] = useState<BackupDto | null>(null);
  const locale = currentLocale();

  const afterRestore = async (safety: BackupDto) => {
    notifySuccess(t('backups.restored', { name: safety.name }));
    await client.invalidateQueries();
  };

  const create = async () => {
    setBusy(true);
    try {
      await api.post<BackupDto>('/backups');
      notifySuccess(t('backups.created'));
      await client.invalidateQueries({ queryKey: keys.backups });
    } catch (error) {
      notifyError(error);
    } finally {
      setBusy(false);
    }
  };

  return (
    <Stack gap="lg">
      <Paper className="mcas-card" p="lg">
        <Stack>
          <Group justify="space-between">
            <Stack gap={2}>
              <Title order={4}>{t('backups.title')}</Title>
              <Text size="sm" c="dimmed">
                {t('backups.text')}
              </Text>
            </Stack>
            <Group>
              <FileButton
                accept=".db"
                onChange={async (file) => {
                  if (!file) return;
                  try {
                    await afterRestore(await api.upload<BackupDto>('/backups/restore-upload', file));
                  } catch (error) {
                    notifyError(error);
                  }
                }}
              >
                {(props) => (
                  <Button variant="default" leftSection={<IconUpload size={16} />} {...props}>
                    {t('backups.upload')}
                  </Button>
                )}
              </FileButton>
              <Button leftSection={<IconPlus size={16} />} loading={busy} onClick={create}>
                {t('backups.create')}
              </Button>
            </Group>
          </Group>
          {(backups.data?.length ?? 0) === 0 ? (
            <Text c="dimmed">{t('backups.empty')}</Text>
          ) : (
            <Table.ScrollContainer minWidth={560}>
              <Table highlightOnHover>
                <Table.Tbody>
                  {backups.data?.map((backup) => (
                    <Table.Tr key={backup.name}>
                      <Table.Td>{formatDateTime(backup.createdAt, locale)}</Table.Td>
                      <Table.Td>
                        <Badge variant="light" color={backup.kind === 'auto' ? 'gray' : 'teal'}>
                          {t(`backups.kinds.${backup.kind}`, { defaultValue: backup.kind })}
                        </Badge>
                      </Table.Td>
                      <Table.Td>{(backup.sizeBytes / 1024 / 1024).toFixed(1)} MB</Table.Td>
                      <Table.Td>
                        <Group gap="xs" justify="flex-end" wrap="nowrap">
                          <Button component="a" href={`/api/backups/${backup.name}`} size="compact-sm" variant="subtle" leftSection={<IconDownload size={14} />}>
                            {t('backups.download')}
                          </Button>
                          <Button size="compact-sm" variant="subtle" color="orange" leftSection={<IconRestore size={14} />} onClick={() => setRestoring(backup)}>
                            {t('backups.restore')}
                          </Button>
                          <Button
                            size="compact-sm"
                            variant="subtle"
                            color="red"
                            leftSection={<IconTrash size={14} />}
                            onClick={async () => {
                              try {
                                await api.delete(`/backups/${backup.name}`);
                                await client.invalidateQueries({ queryKey: keys.backups });
                              } catch (error) {
                                notifyError(error);
                              }
                            }}
                          >
                            {t('common.delete')}
                          </Button>
                        </Group>
                      </Table.Td>
                    </Table.Tr>
                  ))}
                </Table.Tbody>
              </Table>
            </Table.ScrollContainer>
          )}
        </Stack>
        <Modal opened={restoring !== null} onClose={() => setRestoring(null)} title={<Text fw={700}>{t('backups.restoreTitle')}</Text>}>
          <Stack>
            <Text>{t('backups.restoreText', { name: restoring?.name })}</Text>
            <Group justify="flex-end">
              <Button variant="default" onClick={() => setRestoring(null)}>
                {t('common.cancel')}
              </Button>
              <Button
                color="orange"
                onClick={async () => {
                  const target = restoring;
                  setRestoring(null);
                  if (!target) return;
                  try {
                    await afterRestore(await api.post<BackupDto>(`/backups/${target.name}/restore`));
                  } catch (error) {
                    notifyError(error);
                  }
                }}
              >
                {t('backups.restore')}
              </Button>
            </Group>
          </Stack>
        </Modal>
      </Paper>
      <StorageCard />
    </Stack>
  );
}

/** Files are not part of the backups; this shows what is stored and removes what nothing refers to. */
function StorageCard() {
  const { t } = useTranslation();
  const stats = useFileStats();
  const cleanup = useCleanupFiles();
  const locale = currentLocale();
  const data = stats.data;
  return (
    <Paper className="mcas-card" p="lg">
      <Stack gap="xs">
        <Title order={4}>{t('storage.title')}</Title>
        <Text size="sm" c="dimmed">
          {t('storage.text')}
        </Text>
        {data && (
          <>
            <Text size="sm">{t('storage.summary', { n: data.files, size: formatBytes(data.bytes, locale) })}</Text>
            {data.missingFiles > 0 && (
              <Text size="sm" c="orange">
                {t('storage.missing', { n: data.missingFiles })}
              </Text>
            )}
            {data.unusedFiles > 0 && (
              <Group justify="space-between" wrap="wrap">
                <Text size="sm">{t('storage.unused', { n: data.unusedFiles, size: formatBytes(data.unusedBytes, locale) })}</Text>
                <Button
                  size="xs"
                  variant="light"
                  color="orange"
                  loading={cleanup.isPending}
                  onClick={async () => {
                    try {
                      const result = await cleanup.mutateAsync();
                      notifySuccess(t('storage.cleaned', { n: result.removedFiles }));
                    } catch (error) {
                      notifyError(error);
                    }
                  }}
                >
                  {t('storage.cleanup')}
                </Button>
              </Group>
            )}
          </>
        )}
      </Stack>
    </Paper>
  );
}

// ---- Catalogs: containers and tags ---------------------------------------------------------

function CatalogsTab() {
  const { t } = useTranslation();
  const catalog = useCatalog();
  const container = useModalItem<ContainerDto | 'new'>();
  const tag = useModalItem<TagDto | 'new'>();
  const symptom = useModalItem<SymptomDefDto | 'new'>();
  const labTest = useModalItem<LabTestDto | 'new'>();

  return (
    <SimpleGrid cols={{ base: 1, lg: 2 }} spacing="lg">
      <Paper className="mcas-card" p="lg">
        <Group justify="space-between" mb="sm">
          <Title order={4}>{t('catalogs.containers')}</Title>
          <Button size="xs" leftSection={<IconPlus size={14} />} onClick={() => container.open('new')}>
            {t('common.newItem')}
          </Button>
        </Group>
        <Table highlightOnHover>
          <Table.Tbody>
            {catalog.data?.containers.map((item) => (
              <Table.Tr key={item.id} style={{ cursor: 'pointer', opacity: item.isActive ? 1 : 0.55 }} onClick={() => container.open(item)}>
                <Table.Td fw={600}>{item.name}</Table.Td>
                <Table.Td>{item.volumeMl} ml</Table.Td>
                <Table.Td>{!item.isActive && <Badge size="xs" variant="outline" color="gray">{t('common.archived')}</Badge>}</Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      </Paper>
      <Paper className="mcas-card" p="lg">
        <Group justify="space-between" mb="sm">
          <Title order={4}>{t('catalogs.tags')}</Title>
          <Button size="xs" leftSection={<IconPlus size={14} />} onClick={() => tag.open('new')}>
            {t('common.newItem')}
          </Button>
        </Group>
        <Table highlightOnHover>
          <Table.Tbody>
            {catalog.data?.tags.map((item) => (
              <Table.Tr key={item.id} style={{ cursor: 'pointer', opacity: item.isActive ? 1 : 0.55 }} onClick={() => tag.open(item)}>
                <Table.Td fw={600}>{item.name}</Table.Td>
                <Table.Td>
                  <Badge variant="light" color={TAG_CATEGORY_COLORS[item.category] ?? 'gray'}>
                    {t(`tagCategory.${item.category}`, { defaultValue: item.category })}
                  </Badge>
                </Table.Td>
                <Table.Td>{!item.isActive && <Badge size="xs" variant="outline" color="gray">{t('common.archived')}</Badge>}</Table.Td>
              </Table.Tr>
            ))}
          </Table.Tbody>
        </Table>
      </Paper>
      <Paper className="mcas-card" p="lg" style={{ gridColumn: '1 / -1' }}>
        <Group justify="space-between" mb="sm">
          <Title order={4}>{t('catalogs.symptoms')}</Title>
          <Button size="xs" leftSection={<IconPlus size={14} />} onClick={() => symptom.open('new')}>
            {t('common.newItem')}
          </Button>
        </Group>
        <SimpleGrid cols={{ base: 1, sm: 2, lg: 4 }} spacing="md">
          {ORGAN_SYSTEMS.map((organ) => {
            const items = catalog.data?.symptoms.filter((s) => s.organSystem === organ) ?? [];
            if (items.length === 0) return null;
            return (
              <Stack key={organ} gap={4}>
                <Text size="xs" fw={700} tt="uppercase" c="dimmed">
                  {t(`organ.${organ}`)}
                </Text>
                {items.map((item) => (
                  <Badge
                    key={item.id}
                    variant={item.isActive ? 'light' : 'outline'}
                    color={item.isActive ? ORGAN_COLORS[organ] : 'gray'}
                    style={{ cursor: 'pointer', textTransform: 'none' }}
                    onClick={() => symptom.open(item)}
                    size="lg"
                  >
                    {symptomName(item, t)}
                  </Badge>
                ))}
              </Stack>
            );
          })}
        </SimpleGrid>
      </Paper>
      <Paper className="mcas-card" p="lg" style={{ gridColumn: '1 / -1' }}>
        <Group justify="space-between" mb="sm">
          <Title order={4}>{t('catalogs.labTests')}</Title>
          <Button size="xs" leftSection={<IconPlus size={14} />} onClick={() => labTest.open('new')}>
            {t('common.newItem')}
          </Button>
        </Group>
        <SimpleGrid cols={{ base: 1, sm: 2, lg: 5 }} spacing="md">
          {LAB_CATEGORIES.map((category) => {
            const items = catalog.data?.labTests.filter((test) => test.category === category) ?? [];
            if (items.length === 0) return null;
            return (
              <Stack key={category} gap={4}>
                <Text size="xs" fw={700} tt="uppercase" c="dimmed">
                  {t(`labCategory.${category}`)}
                </Text>
                {items.map((item) => (
                  <Badge
                    key={item.id}
                    variant={item.isActive ? 'light' : 'outline'}
                    color={item.isActive ? (CATEGORY_COLORS[category] ?? 'gray') : 'gray'}
                    style={{ cursor: 'pointer', textTransform: 'none' }}
                    onClick={() => labTest.open(item)}
                    size="lg"
                  >
                    {labTestName(item, t)}
                  </Badge>
                ))}
              </Stack>
            );
          })}
        </SimpleGrid>
      </Paper>
      <Modal opened={labTest.opened} onClose={labTest.close} onExitTransitionEnd={labTest.onExitTransitionEnd} title={<Text fw={700}>{t('catalogs.labTests')}</Text>}>
        {labTest.item !== null && <LabTestForm item={labTest.item === 'new' ? undefined : labTest.item} onClose={labTest.close} />}
      </Modal>
      <Modal opened={symptom.opened} onClose={symptom.close} onExitTransitionEnd={symptom.onExitTransitionEnd} title={<Text fw={700}>{t('catalogs.symptoms')}</Text>}>
        {symptom.item !== null && <SymptomDefForm item={symptom.item === 'new' ? undefined : symptom.item} onClose={symptom.close} />}
      </Modal>
      <Modal opened={container.opened} onClose={container.close} onExitTransitionEnd={container.onExitTransitionEnd} title={<Text fw={700}>{t('catalogs.containers')}</Text>}>
        {container.item !== null && <ContainerForm item={container.item === 'new' ? undefined : container.item} onClose={container.close} />}
      </Modal>
      <Modal opened={tag.opened} onClose={tag.close} onExitTransitionEnd={tag.onExitTransitionEnd} title={<Text fw={700}>{t('catalogs.tags')}</Text>}>
        {tag.item !== null && catalog.data && <TagForm item={tag.item === 'new' ? undefined : tag.item} catalog={catalog.data} onClose={tag.close} />}
      </Modal>
    </SimpleGrid>
  );
}

function ContainerForm({ item, onClose }: { item?: ContainerDto; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('containers');
  const [name, setName] = useState(item?.name ?? '');
  const [volume, setVolume] = useState<number | string>(item?.volumeMl ?? 250);
  const [active, setActive] = useState(item?.isActive ?? true);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: item?.id,
              input: { name, volumeMl: Number(volume), isActive: active, sortOrder: item?.sortOrder ?? 0, baseRev: item?.rev ?? null },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <TextInput label={t('common.name')} value={name} onChange={(e) => setName(e.currentTarget.value)} required data-autofocus />
        <NumberInput label={t('catalogs.volume')} value={volume} onChange={setVolume} min={1} max={5000} step={50} required />
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="containers" item={item} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}

function TagForm({ item, catalog, onClose }: { item?: TagDto; catalog: CatalogDto; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('tags');
  const [name, setName] = useState(item?.name ?? '');
  const [category, setCategory] = useState<string>(item?.category ?? 'TRIGGER');
  const [active, setActive] = useState(item?.isActive ?? true);
  const [symptomDefId, setSymptomDefId] = useState<string | null>(item?.symptomDefId ?? null);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: item?.id,
              input: {
                name,
                category,
                color: item?.color ?? null,
                sortOrder: item?.sortOrder ?? 0,
                isActive: active,
                symptomDefId: category === 'SYMPTOM' ? symptomDefId : null,
                baseRev: item?.rev ?? null,
              },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <TextInput label={t('common.name')} value={name} onChange={(e) => setName(e.currentTarget.value)} required data-autofocus />
        <Select
          label={t('common.category')}
          data={(['TRIGGER', 'ACTIVITY', 'SYMPTOM', 'ENVIRONMENT', 'OTHER'] as const).map((value) => ({ value, label: t(`tagCategory.${value}`) }))}
          value={category}
          onChange={(value) => setCategory(value ?? 'OTHER')}
          allowDeselect={false}
        />
        {category === 'SYMPTOM' && (
          <Select
            label={t('catalogs.mapsToSymptom')}
            description={t('catalogs.mapsToSymptomHint')}
            data={ORGAN_SYSTEMS.map((organ) => ({
              group: t(`organ.${organ}`),
              items: catalog.symptoms.filter((s) => s.organSystem === organ).map((s) => ({ value: s.id, label: symptomName(s, t) })),
            })).filter((group) => group.items.length > 0)}
            value={symptomDefId}
            onChange={setSymptomDefId}
            searchable
            clearable
          />
        )}
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="tags" item={item} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}

function SymptomDefForm({ item, onClose }: { item?: SymptomDefDto; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('symptoms');
  const builtIn = item?.seedKey != null;
  const [name, setName] = useState(item?.name ?? '');
  const [organ, setOrgan] = useState<string>(item?.organSystem ?? 'OTHER');
  const [active, setActive] = useState(item?.isActive ?? true);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: item?.id,
              input: { name: name.trim() || null, organSystem: organ, sortOrder: item?.sortOrder ?? 0, isActive: active, baseRev: item?.rev ?? null },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <TextInput
          label={t('common.name')}
          value={name}
          onChange={(e) => setName(e.currentTarget.value)}
          placeholder={builtIn ? symptomName({ name: null, seedKey: item?.seedKey ?? null }, t) : undefined}
          description={builtIn ? t('catalogs.builtInHint') : undefined}
          required={!builtIn}
          data-autofocus
        />
        <Select
          label={t('catalogs.organSystem')}
          data={ORGAN_SYSTEMS.map((value) => ({ value, label: t(`organ.${value}`) }))}
          value={organ}
          onChange={(value) => setOrgan(value ?? 'OTHER')}
          allowDeselect={false}
        />
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="symptoms" item={item} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}

function LabTestForm({ item, onClose }: { item?: LabTestDto; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('lab-tests');
  const builtIn = item?.seedKey != null;
  const [name, setName] = useState(item?.name ?? '');
  const [category, setCategory] = useState<string>(item?.category ?? 'OTHER');
  const [specimen, setSpecimen] = useState<string>(item?.specimen ?? 'SERUM');
  const [unit, setUnit] = useState(item?.unit ?? '');
  const [active, setActive] = useState(item?.isActive ?? true);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: item?.id,
              input: {
                name: name.trim() || null,
                category,
                specimen,
                unit: unit.trim() || null,
                sortOrder: item?.sortOrder ?? 0,
                isActive: active,
                baseRev: item?.rev ?? null,
              },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <TextInput
          label={t('common.name')}
          value={name}
          onChange={(e) => setName(e.currentTarget.value)}
          placeholder={builtIn ? labTestName({ name: null, seedKey: item?.seedKey ?? null }, t) : undefined}
          description={builtIn ? t('catalogs.builtInHint') : undefined}
          required={!builtIn}
          data-autofocus
        />
        <Select
          label={t('common.category')}
          data={LAB_CATEGORIES.map((value) => ({ value, label: t(`labCategory.${value}`) }))}
          value={category}
          onChange={(value) => setCategory(value ?? 'OTHER')}
          allowDeselect={false}
        />
        <Select
          label={t('labs.specimen')}
          data={SPECIMENS.map((value) => ({ value, label: t(`specimen.${value}`) }))}
          value={specimen}
          onChange={(value) => setSpecimen(value ?? 'OTHER')}
          allowDeselect={false}
        />
        <TextInput label={t('labs.unit')} description={t('catalogs.labUnitHint')} value={unit} onChange={(e) => setUnit(e.currentTarget.value)} />
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="lab-tests" item={item} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}

// ---- Account, appearance, about ------------------------------------------------------------

function AccountTab() {
  const { t } = useTranslation();
  const me = useMe();
  const [current, setCurrent] = useState('');
  const [next, setNext] = useState('');
  const [busy, setBusy] = useState(false);
  return (
    <Paper className="mcas-card" p="lg" maw={520}>
      <form
        onSubmit={async (event) => {
          event.preventDefault();
          setBusy(true);
          try {
            await api.post('/auth/password', { currentPassword: current, newPassword: next });
            notifySuccess(t('account.changed'));
            setCurrent('');
            setNext('');
          } catch (error) {
            notifyError(error);
          } finally {
            setBusy(false);
          }
        }}
      >
        <Stack>
          <Title order={4}>{t('account.changePassword')}</Title>
          <Text size="sm" c="dimmed">
            {t('account.signedInAs', { name: me.data?.username ?? '' })}
          </Text>
          <PasswordInput label={t('account.currentPassword')} value={current} onChange={(e) => setCurrent(e.currentTarget.value)} required autoComplete="current-password" />
          <PasswordInput label={t('account.newPassword')} description={t('auth.passwordTooShort')} value={next} onChange={(e) => setNext(e.currentTarget.value)} required autoComplete="new-password" />
          <Button type="submit" loading={busy} w="fit-content">
            {t('common.save')}
          </Button>
        </Stack>
      </form>
    </Paper>
  );
}

function AppearanceTab() {
  const { t, i18n } = useTranslation();
  const { colorScheme, setColorScheme } = useMantineColorScheme();
  return (
    <Paper className="mcas-card" p="lg" maw={520}>
      <Stack>
        <Stack gap={4}>
          <Text fw={500}>{t('appearance.colorScheme')}</Text>
          <SegmentedControl
            value={colorScheme}
            onChange={(value) => setColorScheme(value as 'auto' | 'light' | 'dark')}
            data={[
              { value: 'auto', label: t('appearance.auto') },
              { value: 'light', label: t('appearance.light') },
              { value: 'dark', label: t('appearance.dark') },
            ]}
          />
        </Stack>
        <Stack gap={4}>
          <Text fw={500}>{t('appearance.language')}</Text>
          <SegmentedControl
            value={i18n.language}
            onChange={(value) => setLanguage(value as Language)}
            data={[
              { value: 'de', label: 'Deutsch' },
              { value: 'en', label: 'English' },
            ]}
          />
        </Stack>
      </Stack>
    </Paper>
  );
}

function AboutTab() {
  const { t } = useTranslation();
  const info = useInfo();
  return (
    <Paper className="mcas-card" p="lg" maw={520}>
      <Table>
        <Table.Tbody>
          <Table.Tr>
            <Table.Td>{t('about.version')}</Table.Td>
            <Table.Td>{info.data?.version}</Table.Td>
          </Table.Tr>
          <Table.Tr>
            <Table.Td>{t('about.schema')}</Table.Td>
            <Table.Td>{info.data?.schemaVersion}</Table.Td>
          </Table.Tr>
          <Table.Tr>
            <Table.Td>{t('about.timezone')}</Table.Td>
            <Table.Td>{info.data?.timeZone}</Table.Td>
          </Table.Tr>
        </Table.Tbody>
      </Table>
      <Anchor href="https://github.com/kaleb233/mcas-backend" target="_blank" size="sm" mt="md" display="block">
        github.com/kaleb233/mcas-backend
      </Anchor>
    </Paper>
  );
}
