import { Alert, Box, Button, Center, Group, Paper, PasswordInput, Stack, Text, TextInput, Title } from '@mantine/core';
import { useQueryClient } from '@tanstack/react-query';
import { useNavigate } from '@tanstack/react-router';
import { useEffect, useState, type FormEvent } from 'react';
import { useTranslation } from 'react-i18next';
import { api } from '../../api/client';
import { keys, useInfo } from '../../api/hooks';
import type { UserDto } from '../../api/types.gen';
import { errorMessage } from '../../lib/notify';

function AuthCard({ title, text, children }: { title: string; text?: string; children: React.ReactNode }) {
  const { t } = useTranslation();
  return (
    <Center mih="100vh" p="md">
      <Paper className="mcas-card" p="xl" w="100%" maw={420} shadow="sm">
        <Stack gap="lg">
          <Group gap="sm">
            <img src="/favicon.svg" width={40} height={40} alt="" />
            <Box>
              <Title order={3}>{t('app.name')}</Title>
              <Text size="sm" c="dimmed">
                {t('app.tagline')}
              </Text>
            </Box>
          </Group>
          <Box>
            <Title order={2}>{title}</Title>
            {text && (
              <Text mt={6} c="dimmed">
                {text}
              </Text>
            )}
          </Box>
          {children}
        </Stack>
      </Paper>
    </Center>
  );
}

export function LoginPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const client = useQueryClient();
  const info = useInfo();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (info.data?.needsSetup) void navigate({ to: '/setup' });
  }, [info.data, navigate]);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    setBusy(true);
    setError(null);
    try {
      const user = await api.post<UserDto>('/auth/login', { username, password });
      client.setQueryData(keys.me, user);
      void navigate({ to: '/journal' });
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <AuthCard title={t('auth.loginTitle')}>
      <form onSubmit={submit}>
        <Stack>
          {error && <Alert color="red">{error}</Alert>}
          <TextInput label={t('auth.username')} value={username} onChange={(e) => setUsername(e.currentTarget.value)} autoComplete="username" autoFocus required />
          <PasswordInput label={t('auth.password')} value={password} onChange={(e) => setPassword(e.currentTarget.value)} autoComplete="current-password" required />
          <Button type="submit" loading={busy} size="md">
            {t('auth.login')}
          </Button>
        </Stack>
      </form>
    </AuthCard>
  );
}

export function SetupPage() {
  const { t } = useTranslation();
  const navigate = useNavigate();
  const client = useQueryClient();
  const info = useInfo();
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [repeat, setRepeat] = useState('');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    if (info.data && !info.data.needsSetup) void navigate({ to: '/login' });
  }, [info.data, navigate]);

  const submit = async (event: FormEvent) => {
    event.preventDefault();
    if (password.length < 8) return setError(t('auth.passwordTooShort'));
    if (password !== repeat) return setError(t('auth.passwordMismatch'));
    setBusy(true);
    setError(null);
    try {
      const user = await api.post<UserDto>('/setup', { username, password });
      client.setQueryData(keys.me, user);
      await client.invalidateQueries({ queryKey: keys.info });
      void navigate({ to: '/settings', search: { tab: 'data' } });
    } catch (e) {
      setError(errorMessage(e));
    } finally {
      setBusy(false);
    }
  };

  return (
    <AuthCard title={t('auth.setupTitle')} text={t('auth.setupText')}>
      <form onSubmit={submit}>
        <Stack>
          {error && <Alert color="red">{error}</Alert>}
          <TextInput label={t('auth.username')} value={username} onChange={(e) => setUsername(e.currentTarget.value)} autoComplete="username" autoFocus required />
          <PasswordInput
            label={t('auth.password')}
            description={t('auth.passwordTooShort')}
            value={password}
            onChange={(e) => setPassword(e.currentTarget.value)}
            autoComplete="new-password"
            required
          />
          <PasswordInput label={t('auth.passwordRepeat')} value={repeat} onChange={(e) => setRepeat(e.currentTarget.value)} autoComplete="new-password" required />
          <Button type="submit" loading={busy} size="md">
            {t('auth.createAccount')}
          </Button>
        </Stack>
      </form>
    </AuthCard>
  );
}
