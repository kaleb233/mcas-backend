import { Badge, Stack, Text, ThemeIcon, Title } from '@mantine/core';
import { IconSparkles } from '@tabler/icons-react';
import { useParams } from '@tanstack/react-router';
import { useTranslation } from 'react-i18next';

export type SoonFeature = 'overview' | 'reactions' | 'analysis' | 'challenges' | 'reports' | 'labs' | 'vitals';

const PHASE: Record<SoonFeature, string> = {
  overview: '2',
  reactions: '2',
  analysis: '2',
  challenges: '4',
  reports: '4',
  labs: '4',
  vitals: '4',
};

const TITLE: Record<SoonFeature, string> = {
  overview: 'nav.overview',
  reactions: 'nav.reactions',
  analysis: 'nav.analysis',
  challenges: 'nav.challenges',
  reports: 'nav.reports',
  labs: 'nav.labs',
  vitals: 'nav.vitals',
};

export function ComingSoonPage() {
  const { t } = useTranslation();
  const { feature } = useParams({ strict: false }) as { feature: SoonFeature };
  return (
    <Stack maw={640} mx="auto" mt="xl" gap="md" align="flex-start">
      <ThemeIcon size={56} radius="xl" variant="light">
        <IconSparkles size={30} />
      </ThemeIcon>
      <Title order={2}>{t(TITLE[feature])}</Title>
      <Badge variant="light">{t('soon.phase', { phase: PHASE[feature] })}</Badge>
      <Text size="lg" className="mcas-muted">
        {t(`soon.${feature}`)}
      </Text>
    </Stack>
  );
}
