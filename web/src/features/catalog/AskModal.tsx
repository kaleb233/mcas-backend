import { Button, Group, Modal, SegmentedControl, Stack, Text } from '@mantine/core';
import { useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useStopMedication } from '../../api/hooks';
import type { CatalogDto } from '../../api/types.gen';
import { currentLocale } from '../../i18n';
import { formatDateShort, shiftDate, today } from '../../lib/dates';
import { notifyError } from '../../lib/notify';
import { latestResume, planText, type RegularMedication } from '../../lib/standing';
import type { useModalItem } from '../../lib/useModalItem';
import { DayInput } from './PhaseForm';

/** What the person is about to do with a medication; what it means is said before they do it. [open]: until further notice. */
export type Ask = { item: RegularMedication; what: 'pause' | 'end'; open?: boolean };

/** Asks before a medication is paused or ended, from its card or from the day. */
export function AskModal({ asking, catalog }: { asking: ReturnType<typeof useModalItem<Ask>>; catalog: CatalogDto }) {
  return (
    <Modal opened={asking.opened} onClose={asking.close} onExitTransitionEnd={asking.onExitTransitionEnd} title={asking.item && <AskTitle ask={asking.item} catalog={catalog} />}>
      {asking.item && <AskForm ask={asking.item} catalog={catalog} onClose={asking.close} />}
    </Modal>
  );
}

function AskTitle({ ask, catalog }: { ask: Ask; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const name = catalog.medications.find((med) => med.id === ask.item.medicationId)?.name ?? '?';
  return <Text fw={700}>{t(ask.what === 'end' ? 'therapy.stopTitle' : 'therapy.pauseTitle', { name })}</Text>;
}

function AskForm({ ask, catalog, onClose }: { ask: Ask; catalog: CatalogDto; onClose: () => void }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const stop = useStopMedication();
  const { item, what } = ask;
  const tomorrow = shiftDate(today(), 1);
  const running = item.state === 'RUNNING';
  const latest = latestResume(item);
  // On the last day of all there is no day left to come back on.
  const comesBack = latest === null || latest >= tomorrow;
  const back = !running && item.planned.length > 0 ? item.planned[0].startDate : null;
  const [open, setOpen] = useState(what === 'end' || !comesBack || (running ? ask.open === true : back === null));
  const inAWeek = shiftDate(today(), 7);
  const [day, setDay] = useState<string | null>(back ?? (latest !== null && latest < inAWeek ? latest : inAWeek));
  const unit = catalog.medications.find((med) => med.id === item.medicationId)?.unit ?? '';
  const dropped = open ? item.planned : [];
  const incomplete = !open && !day;

  const submit = async () => {
    try {
      await stop.mutateAsync({ id: item.medicationId, input: { baseRev: item.rev, ended: what === 'end', resumeOn: open ? null : day } });
      onClose();
    } catch (error) {
      notifyError(error);
    }
  };

  return (
    <Stack>
      {what === 'pause' && comesBack && (
        <>
          <SegmentedControl
            value={open ? 'open' : 'day'}
            onChange={(value) => setOpen(value === 'open')}
            data={[
              { value: 'day', label: t('therapy.pauseDay') },
              { value: 'open', label: t('therapy.pauseOpen') },
            ]}
          />
          {!open && (
            <DayInput label={t('therapy.resumeOn')} description={t('therapy.resumeOnHint')} value={day} onChange={setDay} min={tomorrow} max={latest ?? undefined} />
          )}
        </>
      )}
      <Text size="sm">
        {what === 'end' ? t('therapy.stopHint') : t(running ? 'therapy.pauseHint' : 'therapy.offHint')}
      </Text>
      {dropped.map((phase) => (
        <Text key={phase.id} size="sm" c="var(--mcas-notice)">
          {t('therapy.dropped', { date: formatDateShort(phase.startDate, locale), plan: planText(phase, unit, t, locale) })}
        </Text>
      ))}
      <Text size="xs" c="dimmed">
        {t('therapy.discuss')}
      </Text>
      <Group justify="flex-end">
        <Button variant="default" onClick={onClose}>
          {t('common.cancel')}
        </Button>
        <Button onClick={() => void submit()} loading={stop.isPending} disabled={incomplete}>
          {t(what === 'end' ? 'therapy.stopNow' : running ? 'therapy.pauseNow' : 'common.save')}
        </Button>
      </Group>
    </Stack>
  );
}
