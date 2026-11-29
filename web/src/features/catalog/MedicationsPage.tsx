import { Badge, Button, Modal, NumberInput, Paper, Select, SimpleGrid, Stack, Switch, Table, Tabs, Text, Textarea, TextInput } from '@mantine/core';
import { IconPill, IconPlus, IconTimeline } from '@tabler/icons-react';
import { useNavigate, useSearch } from '@tanstack/react-router';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCatalog, useSaveCatalogItem } from '../../api/hooks';
import type { MedicationDefDto } from '../../api/types.gen';
import { PageHeader } from '../../components/PageHeader';
import { useModalItem } from '../../lib/useModalItem';
import type { MedicationsSearch, MedicationsTab } from '../../router';
import { CatalogActions, runSave } from './CatalogShared';
import { TherapyPanel } from './TherapyPanel';

const KINDS = ['NONE', 'H1', 'H2', 'STABILIZER', 'LEUKOTRIENE', 'EMERGENCY', 'SUPPLEMENT', 'OTHER'] as const;

export function MedicationsPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const search = useSearch({ strict: false }) as MedicationsSearch;
  const tab: MedicationsTab = search.tab ?? 'phases';
  const catalog = useCatalog();
  const editing = useModalItem<MedicationDefDto | 'new'>();
  const meds = catalog.data?.medications ?? [];

  return (
    <>
      <PageHeader
        title={t('medications.title')}
        subtitle={t('medications.subtitle')}
        right={
          tab === 'catalog' && (
            <Button leftSection={<IconPlus size={18} />} onClick={() => editing.open('new')}>
              {t('common.newItem')}
            </Button>
          )
        }
      />
      <Tabs value={tab} onChange={(value) => void navigate({ to: '/medications', search: { tab: (value as MedicationsTab) ?? 'phases' } })} mb="md">
        <Tabs.List>
          <Tabs.Tab value="phases" leftSection={<IconTimeline size={16} />}>
            {t('therapy.tabs.phases')}
          </Tabs.Tab>
          <Tabs.Tab value="catalog" leftSection={<IconPill size={16} />}>
            {t('therapy.tabs.catalog')}
          </Tabs.Tab>
        </Tabs.List>
      </Tabs>
      {tab === 'phases' && <TherapyPanel />}
      {tab === 'catalog' && (
      <Paper className="mcas-card" p="md">
        <Table.ScrollContainer minWidth={720}>
          <Table highlightOnHover verticalSpacing="xs">
            <Table.Thead>
              <Table.Tr>
                <Table.Th>{t('common.name')}</Table.Th>
                <Table.Th>{t('medications.kind')}</Table.Th>
                <Table.Th>{t('medications.defaultDose')}</Table.Th>
                <Table.Th>{t('medications.brand')}</Table.Th>
                <Table.Th>{t('medications.excipients')}</Table.Th>
              </Table.Tr>
            </Table.Thead>
            <Table.Tbody>
              {meds.map((med) => (
                <Table.Tr key={med.id} style={{ cursor: 'pointer', opacity: med.isActive ? 1 : 0.55 }} onClick={() => editing.open(med)}>
                  <Table.Td fw={600}>
                    {med.name}
                    {med.asNeeded && (
                      <Badge ml={6} size="xs" variant="light">
                        {t('medications.asNeeded')}
                      </Badge>
                    )}
                    {!med.isActive && (
                      <Badge ml={6} size="xs" variant="outline" color="gray">
                        {t('common.archived')}
                      </Badge>
                    )}
                  </Table.Td>
                  <Table.Td>{med.kind ? t(`medicationKind.${med.kind}`, { defaultValue: med.kind }) : '–'}</Table.Td>
                  <Table.Td>{med.defaultDose !== null ? `${med.defaultDose} ${med.unit}` : med.unit}</Table.Td>
                  <Table.Td>{med.brand ?? ''}</Table.Td>
                  <Table.Td>
                    <Text size="sm" truncate maw={280}>
                      {med.excipients ?? ''}
                    </Text>
                  </Table.Td>
                </Table.Tr>
              ))}
            </Table.Tbody>
          </Table>
        </Table.ScrollContainer>
      </Paper>
      )}
      <Modal opened={editing.opened} onClose={editing.close} onExitTransitionEnd={editing.onExitTransitionEnd} title={<Text fw={700}>{t('medications.title')}</Text>} size="lg">
        {editing.item !== null && <MedicationForm med={editing.item === 'new' ? undefined : editing.item} onClose={editing.close} />}
      </Modal>
    </>
  );
}

function MedicationForm({ med, onClose }: { med?: MedicationDefDto; onClose: () => void }) {
  const { t } = useTranslation();
  const save = useSaveCatalogItem('medications');
  const [name, setName] = useState(med?.name ?? '');
  const [unit, setUnit] = useState(med?.unit ?? 'mg');
  const [dose, setDose] = useState<number | string>(med?.defaultDose ?? '');
  const [kind, setKind] = useState<string>(med?.kind ?? 'NONE');
  const [asNeeded, setAsNeeded] = useState(med?.asNeeded ?? false);
  const [brand, setBrand] = useState(med?.brand ?? '');
  const [excipients, setExcipients] = useState(med?.excipients ?? '');
  const [active, setActive] = useState(med?.isActive ?? true);

  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        void runSave(
          () =>
            save.mutateAsync({
              id: med?.id,
              input: {
                name,
                unit,
                defaultDose: dose === '' ? null : Number(dose),
                kind: kind === 'NONE' ? null : kind,
                asNeeded,
                brand: brand.trim() || null,
                excipients: excipients.trim() || null,
                isActive: active,
                sortOrder: med?.sortOrder ?? 0,
                baseRev: med?.rev ?? null,
              },
            }),
          onClose,
        );
      }}
    >
      <Stack>
        <SimpleGrid cols={{ base: 1, sm: 3 }}>
          <TextInput label={t('common.name')} value={name} onChange={(e) => setName(e.currentTarget.value)} required data-autofocus />
          <NumberInput label={t('medications.defaultDose')} value={dose} onChange={setDose} min={0} decimalScale={3} />
          <TextInput label={t('medications.unit')} value={unit} onChange={(e) => setUnit(e.currentTarget.value)} required />
        </SimpleGrid>
        <Select
          label={t('medications.kind')}
          data={KINDS.map((value) => ({ value, label: t(`medicationKind.${value}`) }))}
          value={kind}
          onChange={(value) => setKind(value ?? 'NONE')}
          allowDeselect={false}
        />
        <TextInput label={t('medications.brand')} value={brand} onChange={(e) => setBrand(e.currentTarget.value)} />
        <Textarea
          label={t('medications.excipients')}
          description={t('medications.excipientsHint')}
          value={excipients}
          onChange={(e) => setExcipients(e.currentTarget.value)}
          autosize
          minRows={2}
        />
        <Switch label={t('medications.asNeeded')} checked={asNeeded} onChange={(e) => setAsNeeded(e.currentTarget.checked)} />
        <Switch label={t('common.active')} checked={active} onChange={(e) => setActive(e.currentTarget.checked)} />
        <CatalogActions kind="medications" item={med} busy={save.isPending} onClose={onClose} />
      </Stack>
    </form>
  );
}
