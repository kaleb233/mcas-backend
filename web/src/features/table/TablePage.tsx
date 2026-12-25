import {
  Badge,
  Box,
  Checkbox,
  Group,
  Menu,
  NumberInput,
  Paper,
  SegmentedControl,
  Select,
  Text,
  TextInput,
  Tooltip,
  Button,
  useComputedColorScheme,
} from '@mantine/core';
import { IconColumns3 } from '@tabler/icons-react';
import { flexRender, getCoreRowModel, useReactTable, type ColumnDef, type VisibilityState } from '@tanstack/react-table';
import { useVirtualizer } from '@tanstack/react-virtual';
import { useNavigate } from '@tanstack/react-router';
import { useMemo, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { api } from '../../api/client';
import { useCatalog, useDays } from '../../api/hooks';
import type { CatalogDto, DailyLogDto, DaySummaryDto } from '../../api/types.gen';
import { useQueryClient } from '@tanstack/react-query';
import { PageHeader } from '../../components/PageHeader';
import { EnergyDot } from '../../components/Pickers';
import { currentLocale } from '../../i18n';
import { formatSg, SG_STEPS, TAG_CATEGORY_COLORS } from '../../lib/colors';
import { dateRange, formatDateShort, shiftDate, timeOf, today } from '../../lib/dates';
import { RATING_FIELDS, type RatingField } from '../../lib/evening';
import { notifyError } from '../../lib/notify';
import { formatValue, primaryPosition, restingOf } from '../../lib/vitals';

type Range = '30' | '90' | '365' | 'all';

interface Row {
  date: string;
  summary?: DaySummaryDto;
}

type EditableField = 'energyLevel' | RatingField | 'weightMorningKg' | 'weightEveningKg' | 'urinVolumeMl' | 'urinSG' | 'comment';

const isRating = (field: EditableField): field is RatingField => (RATING_FIELDS as readonly string[]).includes(field);

const STORAGE_KEY = 'mcas.table.columns';

function loadVisibility(): VisibilityState {
  try {
    return JSON.parse(localStorage.getItem(STORAGE_KEY) ?? '{}') as VisibilityState;
  } catch {
    return {};
  }
}

export function TablePage() {
  const { t } = useTranslation();
  const [range, setRange] = useState<Range>('90');
  const [visibility, setVisibility] = useState<VisibilityState>(loadVisibility);
  const todayIso = today();
  const from = range === 'all' ? '2000-01-01' : shiftDate(todayIso, -Number(range) + 1);
  const days = useDays(from, todayIso);
  const catalog = useCatalog();

  const rows: Row[] = useMemo(() => {
    const byDate = new Map((days.data ?? []).map((d) => [d.date, d]));
    const start = range === 'all' ? (days.data?.[0]?.date ?? todayIso) : from;
    return dateRange(start, todayIso)
      .reverse()
      .map((date) => ({ date, summary: byDate.get(date) }));
  }, [days.data, from, range, todayIso]);

  // Resting-value columns only when the range has any: most days stay without measurements. The same for evening answers.
  const vitalsPosition = primaryPosition(days.data ?? []);
  const hasEvenings = (days.data ?? []).some((day) => RATING_FIELDS.some((field) => day.dailyLog?.[field] != null));
  const columns = useColumns(catalog.data, vitalsPosition, hasEvenings);
  const table = useReactTable({
    data: rows,
    columns,
    state: { columnVisibility: visibility },
    onColumnVisibilityChange: (updater) => {
      setVisibility((old) => {
        const next = typeof updater === 'function' ? updater(old) : updater;
        try {
          localStorage.setItem(STORAGE_KEY, JSON.stringify(next));
        } catch {
          // ignore
        }
        return next;
      });
    },
    getCoreRowModel: getCoreRowModel(),
  });

  const scrollRef = useRef<HTMLDivElement>(null);
  const virtualizer = useVirtualizer({
    count: table.getRowModel().rows.length,
    getScrollElement: () => scrollRef.current,
    estimateSize: () => 40,
    overscan: 12,
  });
  const virtualRows = virtualizer.getVirtualItems();
  const paddingTop = virtualRows.length > 0 ? virtualRows[0].start : 0;
  const paddingBottom = virtualRows.length > 0 ? virtualizer.getTotalSize() - virtualRows[virtualRows.length - 1].end : 0;

  return (
    <>
      <PageHeader
        title={t('table.title')}
        subtitle={t('table.subtitle')}
        right={
          <Group gap="sm">
            <SegmentedControl
              value={range}
              onChange={(value) => setRange(value as Range)}
              data={[
                { value: '30', label: t('table.range30') },
                { value: '90', label: t('table.range90') },
                { value: '365', label: t('table.range365') },
                { value: 'all', label: t('table.rangeAll') },
              ]}
            />
            <Menu closeOnItemClick={false} position="bottom-end">
              <Menu.Target>
                <Button variant="default" leftSection={<IconColumns3 size={16} />}>
                  {t('table.columns')}
                </Button>
              </Menu.Target>
              <Menu.Dropdown>
                {table
                  .getAllLeafColumns()
                  .filter((column) => column.getCanHide())
                  .map((column) => (
                    <Menu.Item key={column.id}>
                      <Checkbox
                        label={String(column.columnDef.header)}
                        checked={column.getIsVisible()}
                        onChange={column.getToggleVisibilityHandler()}
                      />
                    </Menu.Item>
                  ))}
              </Menu.Dropdown>
            </Menu>
          </Group>
        }
      />
      <Paper className="mcas-card" p={0} style={{ overflow: 'hidden' }}>
        <Box ref={scrollRef} style={{ height: 'calc(100vh - 220px)', minHeight: 360, overflow: 'auto' }}>
          <table style={{ width: '100%', borderCollapse: 'separate', borderSpacing: 0, fontSize: 14 }}>
            <thead style={{ position: 'sticky', top: 0, zIndex: 1, background: 'var(--mcas-surface-container)' }}>
              {table.getHeaderGroups().map((group) => (
                <tr key={group.id}>
                  {group.headers.map((header) => (
                    <th
                      key={header.id}
                      style={{
                        textAlign: 'left',
                        padding: '10px 10px',
                        fontWeight: 700,
                        whiteSpace: 'nowrap',
                        borderBottom: '1px solid var(--mcas-outline-variant)',
                        width: header.getSize(),
                      }}
                    >
                      {flexRender(header.column.columnDef.header, header.getContext())}
                    </th>
                  ))}
                </tr>
              ))}
            </thead>
            <tbody>
              {paddingTop > 0 && (
                <tr>
                  <td style={{ height: paddingTop }} />
                </tr>
              )}
              {virtualRows.map((virtualRow) => {
                const row = table.getRowModel().rows[virtualRow.index];
                return (
                  <tr key={row.id} style={{ height: 40 }}>
                    {row.getVisibleCells().map((cell) => (
                      <td
                        key={cell.id}
                        style={{
                          padding: '4px 10px',
                          borderBottom: '1px solid var(--mcas-outline-variant)',
                          whiteSpace: 'nowrap',
                          maxWidth: 320,
                          overflow: 'hidden',
                          textOverflow: 'ellipsis',
                        }}
                      >
                        {flexRender(cell.column.columnDef.cell, cell.getContext())}
                      </td>
                    ))}
                  </tr>
                );
              })}
              {paddingBottom > 0 && (
                <tr>
                  <td style={{ height: paddingBottom }} />
                </tr>
              )}
            </tbody>
          </table>
          {rows.length === 0 && (
            <Text c="dimmed" p="lg">
              {t('table.empty')}
            </Text>
          )}
        </Box>
        <Group justify="flex-end" p="xs" style={{ borderTop: '1px solid var(--mcas-outline-variant)' }}>
          <Text size="xs" c="dimmed">
            {t('table.rows', { count: rows.length })}
          </Text>
        </Group>
      </Paper>
    </>
  );
}

function useColumns(catalog: CatalogDto | undefined, vitalsPosition: string | null, hasEvenings: boolean): ColumnDef<Row>[] {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const locale = currentLocale();
  return useMemo(() => {
    const foods = new Map(catalog?.foods.map((f) => [f.id, f.name]) ?? []);
    const meds = new Map(catalog?.medications.map((m) => [m.id, m]) ?? []);
    const tags = new Map(catalog?.tags.map((tag) => [tag.id, tag]) ?? []);
    const log = (row: Row) => row.summary?.dailyLog ?? null;
    const vitalColumns = (position: string): ColumnDef<Row>[] => [
      {
        id: 'pulse',
        header: `${t('table.pulse')} (${t(`vitals.positionsInline.${position}`)})`,
        size: 110,
        cell: ({ row }) => {
          const resting = restingOf(row.original.summary, position);
          return resting?.heartRate != null ? formatValue(resting.heartRate, locale) : '';
        },
      },
      {
        id: 'bloodPressure',
        header: `${t('table.bloodPressure')} (${t(`vitals.positionsInline.${position}`)})`,
        size: 120,
        cell: ({ row }) => {
          const resting = restingOf(row.original.summary, position);
          return resting?.systolic != null && resting.diastolic != null
            ? `${formatValue(resting.systolic, locale)}/${formatValue(resting.diastolic, locale)}`
            : '';
        },
      },
    ];
    const editable = (field: EditableField, header: string, size = 110): ColumnDef<Row> => ({
      id: field,
      header,
      size,
      cell: ({ row }) => <EditableCell date={row.original.date} field={field} log={log(row.original)} />,
    });
    return [
      {
        id: 'date',
        header: t('table.day'),
        enableHiding: false,
        size: 130,
        cell: ({ row }) => (
          <Text
            size="sm"
            fw={600}
            style={{ cursor: 'pointer' }}
            c="var(--mantine-primary-color-filled)"
            onClick={() => void navigate({ to: '/journal', search: { date: row.original.date } })}
          >
            {formatDateShort(row.original.date, locale)}
          </Text>
        ),
      },
      editable('energyLevel', t('journal.energy'), 90),
      ...(hasEvenings ? RATING_FIELDS.map((field) => editable(field, t(`table.${field}`), 110)) : []),
      editable('weightMorningKg', t('journal.weightMorning')),
      editable('weightEveningKg', t('journal.weightEvening')),
      editable('urinVolumeMl', t('journal.urineVolume')),
      editable('urinSG', t('journal.urineSg'), 90),
      {
        id: 'sleepStart',
        header: t('journal.sleepStart'),
        size: 90,
        cell: ({ row }) => timeOf(log(row.original)?.sleepStartTime),
      },
      ...(vitalsPosition ? vitalColumns(vitalsPosition) : []),
      { id: 'fluidDay', header: t('table.fluidDay'), size: 90, cell: ({ row }) => row.original.summary?.fluidDayMl || '' },
      { id: 'fluidNight', header: t('table.fluidNight'), size: 90, cell: ({ row }) => row.original.summary?.fluidNightMl || '' },
      {
        id: 'fluidTotal',
        header: t('table.fluidTotal'),
        size: 80,
        cell: ({ row }) => {
          const s = row.original.summary;
          const total = s ? s.fluidDayMl + s.fluidNightMl : 0;
          return total ? <Text size="sm" fw={600}>{total}</Text> : '';
        },
      },
      { id: 'wakes', header: t('table.wakes'), size: 80, cell: ({ row }) => row.original.summary?.nightWakeCount || '' },
      { id: 'burden', header: t('table.burden'), size: 100, cell: ({ row }) => row.original.summary?.symptomBurden || '' },
      {
        id: 'reactions',
        header: t('table.reactions'),
        size: 90,
        cell: ({ row }) => {
          const count = row.original.summary?.reactionCount ?? 0;
          const grade = row.original.summary?.maxEpisodeGrade;
          if (!count) return '';
          return (
            <Badge size="sm" color={grade && grade >= 3 ? 'red' : 'orange'} variant={grade && grade >= 3 ? 'filled' : 'light'}>
              {count}
            </Badge>
          );
        },
      },
      { id: 'meals', header: t('table.meals'), size: 80, cell: ({ row }) => row.original.summary?.mealCount || '' },
      {
        id: 'foods',
        header: t('table.foods'),
        size: 260,
        cell: ({ row }) => {
          const names = (row.original.summary?.foodIds ?? []).map((id) => foods.get(id) ?? '?');
          return names.length ? (
            <Tooltip label={names.join(', ')} multiline maw={360} openDelay={300}>
              <Text size="sm" truncate>
                {names.join(', ')}
              </Text>
            </Tooltip>
          ) : (
            ''
          );
        },
      },
      {
        id: 'medications',
        header: t('table.medications'),
        size: 220,
        cell: ({ row }) => {
          const counts = new Map<string, number>();
          for (const m of row.original.summary?.medications ?? []) counts.set(m.medicationDefId, (counts.get(m.medicationDefId) ?? 0) + 1);
          const skipped = new Set(row.original.summary?.skippedMedicationIds ?? []);
          return [
            ...[...counts.entries()].map(([id, count]) => `${meds.get(id)?.name ?? '?'}${count > 1 ? ` ×${count}` : ''}`),
            ...[...skipped].map((id) => t('standing.skippedName', { name: meds.get(id)?.name ?? '?' })),
          ].join(', ');
        },
      },
      {
        id: 'tags',
        header: t('table.tags'),
        size: 240,
        cell: ({ row }) => (
          <Group gap={4} wrap="nowrap">
            {(row.original.summary?.tagIds ?? []).map((id) => {
              const tag = tags.get(id);
              return (
                <Badge key={id} size="sm" variant="light" color={TAG_CATEGORY_COLORS[tag?.category ?? 'OTHER']}>
                  {tag?.name ?? '?'}
                </Badge>
              );
            })}
          </Group>
        ),
      },
      editable('comment', t('common.comment'), 280),
    ];
  }, [catalog, hasEvenings, locale, navigate, t, vitalsPosition]);
}

function EditableCell({ date, field, log }: { date: string; field: EditableField; log: DailyLogDto | null }) {
  const { t } = useTranslation();
  const [editing, setEditing] = useState(false);
  const client = useQueryClient();
  const dark = useComputedColorScheme('light') === 'dark';
  const value = log?.[field] ?? null;

  const save = async (next: unknown) => {
    setEditing(false);
    if (next === value) return;
    try {
      await api.patch<DailyLogDto>(`/daily-logs/${date}`, { [field]: next });
      await client.invalidateQueries({ queryKey: ['days'] });
      await client.invalidateQueries({ queryKey: ['day', date] });
    } catch (error) {
      notifyError(error);
    }
  };

  if (!editing) {
    let display: React.ReactNode = '';
    if (field === 'energyLevel') display = value !== null ? <EnergyDot value={value as number} /> : '';
    else if (field === 'urinSG') display = value !== null ? formatSg(value as number) : '';
    else if (isRating(field)) {
      if (value !== null) {
        display = (
          <Text size="sm" fw={value === 0 ? 400 : 600} c={value === 0 ? 'dimmed' : undefined}>
            {t(`evening.values.${field}.${value}`)}
          </Text>
        );
      }
    }
    else if (typeof value === 'number') display = value.toLocaleString(currentLocale());
    else if (value) display = String(value);
    return (
      <Box className="mcas-table-cell-editable" onClick={() => setEditing(true)} data-dark={dark}>
        {display}
      </Box>
    );
  }

  if (field === 'energyLevel') {
    return (
      <Select
        size="xs"
        autoFocus
        defaultDropdownOpened
        data={['-3', '-2', '-1', '0', '1', '2', '3']}
        value={value === null ? null : String(value)}
        onChange={(v) => void save(v === null ? null : Number(v))}
        onBlur={() => setEditing(false)}
        clearable
      />
    );
  }
  if (isRating(field)) {
    return (
      <Select
        size="xs"
        autoFocus
        defaultDropdownOpened
        data={['-1', '0', '1'].map((rating) => ({ value: rating, label: t(`evening.values.${field}.${rating}`) }))}
        value={value === null ? null : String(value)}
        onChange={(v) => void save(v === null ? null : Number(v))}
        onBlur={() => setEditing(false)}
        clearable
      />
    );
  }
  if (field === 'urinSG') {
    return (
      <Select
        size="xs"
        autoFocus
        defaultDropdownOpened
        data={SG_STEPS.map((s) => ({ value: String(s.value), label: formatSg(s.value) }))}
        value={value === null ? null : String(value)}
        onChange={(v) => void save(v === null ? null : Number(v))}
        onBlur={() => setEditing(false)}
        clearable
      />
    );
  }
  if (field === 'comment') {
    return (
      <TextInput
        size="xs"
        autoFocus
        defaultValue={(value as string | null) ?? ''}
        onBlur={(e) => void save(e.currentTarget.value.trim() || null)}
        onKeyDown={(e) => {
          if (e.key === 'Enter') e.currentTarget.blur();
          if (e.key === 'Escape') setEditing(false);
        }}
      />
    );
  }
  return (
    <NumberInput
      size="xs"
      autoFocus
      hideControls
      decimalSeparator=","
      decimalScale={field === 'urinVolumeMl' ? 0 : 1}
      defaultValue={(value as number | null) ?? ''}
      onBlur={(e) => {
        const raw = e.currentTarget.value.replace(/\./g, '').replace(',', '.').replace(/[^\d.-]/g, '');
        void save(raw === '' ? null : Number(raw));
      }}
      onKeyDown={(e) => {
        if (e.key === 'Enter') e.currentTarget.blur();
        if (e.key === 'Escape') setEditing(false);
      }}
    />
  );
}
