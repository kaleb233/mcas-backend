import { Alert, Button, Group, Modal, Paper, Stack, Table, Text, Title } from '@mantine/core';
import { IconDeviceMobile, IconPlugConnectedX, IconQrcode } from '@tabler/icons-react';
import { useEffect, useRef, useState } from 'react';
import { useTranslation } from 'react-i18next';
import { useCreatePairingCode, useDevices, useRevokeDevice } from '../../api/hooks';
import type { DeviceDto, PairingCodeDto } from '../../api/types.gen';
import { QrCode } from '../../components/QrCode';
import { currentLocale } from '../../i18n';
import { formatDateTime } from '../../lib/dates';
import { notifyError, notifySuccess } from '../../lib/notify';
import { formatCountdown } from '../../lib/qr';

export function DevicesTab() {
  const { t } = useTranslation();
  const [pairing, setPairing] = useState(false);
  const devices = useDevices(pairing ? 3000 : false);
  const list = devices.data ?? [];
  return (
    <Paper className="mcas-card" p="lg" maw={900}>
      <Stack>
        <Group justify="space-between">
          <Title order={4}>{t('devices.title')}</Title>
          <Button leftSection={<IconQrcode size={16} />} onClick={() => setPairing(true)}>
            {t('devices.pair')}
          </Button>
        </Group>
        <Text size="sm" c="dimmed">
          {t('devices.intro')}
        </Text>
        {list.length === 0 ? (
          <Text size="sm" c="dimmed">
            {t('devices.none')}
          </Text>
        ) : (
          <DeviceTable devices={list} />
        )}
        <Text size="xs" c="dimmed">
          {t('devices.rights')}
        </Text>
      </Stack>
      <PairingModal opened={pairing} known={list} onClose={() => setPairing(false)} />
    </Paper>
  );
}

function DeviceTable({ devices }: { devices: DeviceDto[] }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <Table.ScrollContainer minWidth={700}>
      <Table>
        <Table.Thead>
          <Table.Tr>
            <Table.Th>{t('devices.name')}</Table.Th>
            <Table.Th>{t('devices.app')}</Table.Th>
            <Table.Th>{t('devices.pairedAt')}</Table.Th>
            <Table.Th>{t('devices.lastSeen')}</Table.Th>
            <Table.Th>{t('devices.lastSync')}</Table.Th>
            <Table.Th />
          </Table.Tr>
        </Table.Thead>
        <Table.Tbody>
          {devices.map((device) => (
            <Table.Tr key={device.id}>
              <Table.Td>
                <Group gap="xs" wrap="nowrap">
                  <IconDeviceMobile size={16} />
                  <Text size="sm" fw={600}>
                    {device.name}
                  </Text>
                </Group>
              </Table.Td>
              <Table.Td>
                <Text size="sm">{[device.platform, device.appVersion].filter(Boolean).join(' · ') || '–'}</Text>
              </Table.Td>
              <Table.Td>
                <Text size="sm">{formatDateTime(device.createdAt, locale)}</Text>
              </Table.Td>
              <Table.Td>
                <Text size="sm">{device.lastSeenAt ? formatDateTime(device.lastSeenAt, locale) : '–'}</Text>
              </Table.Td>
              <Table.Td>
                <Text size="sm">{device.lastSyncAt ? formatDateTime(device.lastSyncAt, locale) : '–'}</Text>
              </Table.Td>
              <Table.Td>
                <RevokeButton device={device} />
              </Table.Td>
            </Table.Tr>
          ))}
        </Table.Tbody>
      </Table>
    </Table.ScrollContainer>
  );
}

function RevokeButton({ device }: { device: DeviceDto }) {
  const { t } = useTranslation();
  const revoke = useRevokeDevice();
  const [confirm, setConfirm] = useState(false);
  return (
    <Button
      size="xs"
      color="red"
      variant={confirm ? 'filled' : 'subtle'}
      leftSection={<IconPlugConnectedX size={14} />}
      loading={revoke.isPending}
      onBlur={() => setConfirm(false)}
      onClick={async () => {
        if (!confirm) {
          setConfirm(true);
          return;
        }
        try {
          await revoke.mutateAsync(device.id);
          notifySuccess(t('devices.revoked'));
        } catch (error) {
          notifyError(error);
        }
      }}
    >
      {confirm ? t('devices.revokeConfirm') : t('devices.revoke')}
    </Button>
  );
}

/** Shows a fresh one-time code; closes by itself once the new device shows up in the list. */
function PairingModal({ opened, known, onClose }: { opened: boolean; known: DeviceDto[]; onClose: () => void }) {
  const { t } = useTranslation();
  const create = useCreatePairingCode();
  const [code, setCode] = useState<PairingCodeDto | null>(null);
  const [now, setNow] = useState(() => Date.now());
  const knownIds = useRef<Set<string>>(new Set());

  const newCode = async () => {
    try {
      setCode(await create.mutateAsync());
    } catch (error) {
      notifyError(error);
    }
  };

  useEffect(() => {
    if (!opened) return;
    knownIds.current = new Set(known.map((device) => device.id));
    void newCode();
    const timer = window.setInterval(() => setNow(Date.now()), 1000);
    return () => window.clearInterval(timer);
    // Only when the dialog opens: a new code each time, compared with the devices known at that moment.
  }, [opened]);

  useEffect(() => {
    if (!opened) return;
    const added = known.find((device) => !knownIds.current.has(device.id));
    if (added) {
      notifySuccess(t('devices.paired', { name: added.name }));
      onClose();
    }
  }, [known, opened, onClose, t]);

  const expired = code !== null && now >= code.expiresAt;
  return (
    <Modal opened={opened} onClose={onClose} onExitTransitionEnd={() => setCode(null)} title={<Text fw={700}>{t('devices.pair')}</Text>} radius="lg">
      <Stack align="center">
        <Text size="sm" c="dimmed" ta="center">
          {t('devices.pairHint')}
        </Text>
        {code && !expired && <QrCode qr={code.qr} label={t('devices.qr')} />}
        {code && expired && (
          <Alert color="yellow" w="100%">
            {t('devices.expired')}
          </Alert>
        )}
        {code && (
          <Stack gap={4} align="center">
            <Text size="xs" c="dimmed" tt="uppercase" fw={700}>
              {t('devices.code')}
            </Text>
            <Text data-testid="pairing-code" ff="monospace" fz={28} fw={700} style={{ letterSpacing: 2 }}>
              {code.code}
            </Text>
            <Text size="xs" c="dimmed" tt="uppercase" fw={700} mt="xs">
              {t('devices.address')}
            </Text>
            <Text size="sm" ff="monospace">
              {code.url}
            </Text>
            {!expired && (
              <Text size="sm" c="dimmed" mt="xs">
                {t('devices.validFor', { time: formatCountdown(code.expiresAt, now) })}
              </Text>
            )}
          </Stack>
        )}
        <Text size="xs" c="dimmed" ta="center">
          {t('devices.addressHint')}
        </Text>
        {expired && (
          <Button onClick={() => void newCode()} loading={create.isPending}>
            {t('devices.newCode')}
          </Button>
        )}
      </Stack>
    </Modal>
  );
}
