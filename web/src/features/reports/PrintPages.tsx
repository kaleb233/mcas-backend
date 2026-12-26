import { Alert, Button, Group, Loader, Text } from '@mantine/core';
import { IconPrinter, IconX } from '@tabler/icons-react';
import { Outlet, useNavigate } from '@tanstack/react-router';
import dayjs from 'dayjs';
import type { TFunction } from 'i18next';
import { useEffect, useMemo, useRef, useState, type ReactNode, type RefObject } from 'react';
import { useTranslation } from 'react-i18next';
import { isApiError } from '../../api/client';
import { useCatalog, useDoctorReport, useMe, useProfile, useSchedules, useTrials } from '../../api/hooks';
import type { CatalogDto, DoctorReportDto, ProfileDto, TrialDto } from '../../api/types.gen';
import { EChart, type ChartOption } from '../../components/EChart';
import i18n, { currentLocale } from '../../i18n';
import { formatMinutes, formatNumber, keyLabel } from '../../lib/analysis';
import { displayName, thumbnailUrl } from '../../lib/attachments';
import { formatDateShort, timeOf, today } from '../../lib/dates';
import { flagOf, formatLabValue, formatReference, labTestName, ruleFormula } from '../../lib/labs';
import { sortIntolerances } from '../../lib/profile';
import { defaultJob, loadJob, reportTitle, type ReportJob } from '../../lib/reports';
import { isRunning, planText } from '../../lib/standing';
import { symptomName } from '../../lib/symptoms';
import { appliesNow, isOver, resultWords, triedMedications, trialName } from '../../lib/trials';
import { CardFaces, SupplementSheet } from './EmergencyCard';

/** Print pages live outside the app frame (it would shift the paper); they still need a session. */
export function PrintLayout() {
  const navigate = useNavigate();
  const me = useMe();
  useEffect(() => {
    if (me.error && isApiError(me.error) && me.error.status === 401) void navigate({ to: '/login' });
  }, [me.error, navigate]);
  return <div className="mcas-print-root">{me.data ? <Outlet /> : <Loader m="xl" />}</div>;
}

/** Ready to print when fonts and images are decoded – printing earlier gives empty boxes. */
function useReady(loaded: boolean, root: RefObject<HTMLDivElement | null>): boolean {
  const [ready, setReady] = useState(false);
  useEffect(() => {
    if (!loaded) return;
    let cancelled = false;
    const images = Array.from(root.current?.querySelectorAll('img') ?? []);
    void Promise.all([document.fonts.ready, ...images.map((img) => img.decode().catch(() => undefined))]).then(() => {
      if (!cancelled) setReady(true);
    });
    return () => {
      cancelled = true;
    };
  }, [loaded, root]);
  return ready;
}

function Toolbar({ ready, hint, warning }: { ready: boolean; hint: string; warning?: string | null }) {
  const { t } = useTranslation();
  const navigate = useNavigate();
  return (
    <div className="mcas-print-toolbar mcas-no-print">
      <Group justify="space-between" wrap="wrap">
        <Text size="sm" c="#333">
          {ready ? hint : t('reports.print.loading')}
        </Text>
        <Group gap="xs">
          <Button variant="default" leftSection={<IconX size={16} />} onClick={() => {
            window.close();
            // Only tabs opened by a script can close themselves.
            window.setTimeout(() => void navigate({ to: '/reports' }), 150);
          }}>
            {t('common.close')}
          </Button>
          <Button leftSection={<IconPrinter size={16} />} disabled={!ready} onClick={() => window.print()}>
            {t('reports.print.printButton')}
          </Button>
        </Group>
      </Group>
      {warning && (
        <Alert color="yellow" mt="xs" variant="light">
          {warning}
        </Alert>
      )}
    </div>
  );
}

// ---- Emergency card ------------------------------------------------------------------------------

export function PrintCardPage() {
  const { t } = useTranslation();
  const profile = useProfile();
  const catalog = useCatalog();
  const schedules = useSchedules();
  const trials = useTrials();
  const root = useRef<HTMLDivElement>(null);
  const [overflow, setOverflow] = useState(false);
  const loaded = Boolean(profile.data && catalog.data && schedules.data && trials.data);
  const phases = (schedules.data ?? []).filter((phase) => isRunning(phase, today()));
  const ready = useReady(loaded, root);
  useEffect(() => {
    document.title = t('reports.cardTitle');
  }, [t]);
  const en = i18n.getFixedT('en');
  const de = i18n.getFixedT('de');
  return (
    <>
      <style>{'@page { size: A4; margin: 0; }'}</style>
      <Toolbar ready={ready} hint={t('reports.print.scaleHint')} warning={overflow ? t('profile.overflow') : null} />
      {loaded && profile.data && (
        <div className="mcas-ec-page" ref={root} data-ready={ready ? 'true' : undefined} data-testid="print-card">
          <CardFaces profile={profile.data} onOverflow={setOverflow} />
          <SupplementSheet
            profile={profile.data}
            catalog={catalog.data}
            phases={phases}
            tried={triedMedications(trials.data ?? [], phases)}
          />
          <div className="mcas-ec-check">
            <div className="line" />
            {de('card.checkLine')} / {en('card.checkLine')}
          </div>
        </div>
      )}
    </>
  );
}

// ---- Doctor's report -----------------------------------------------------------------------------

export function PrintReportPage() {
  const { t } = useTranslation();
  const [job] = useState<ReportJob>(() => loadJob() ?? defaultJob(today()));
  const report = useDoctorReport(job.from, job.to);
  const catalog = useCatalog();
  const root = useRef<HTMLDivElement>(null);
  const loaded = Boolean(report.data && catalog.data);
  const ready = useReady(loaded, root);
  useEffect(() => {
    document.title = reportTitle(t('reports.print.title'), job.from, job.to);
  }, [t, job.from, job.to]);
  return (
    <>
      <style>{'@page { size: A4; margin: 14mm 14mm 16mm; }'}</style>
      <Toolbar ready={ready} hint={t('reports.print.printHint')} />
      {report.isError && (
        <Alert color="red" maw={700} mx="auto">
          {t('errors.generic')}
        </Alert>
      )}
      {loaded && report.data && catalog.data && (
        <div className="mcas-paper" ref={root} data-ready={ready ? 'true' : undefined} data-testid="print-report">
          <DoctorReport report={report.data} catalog={catalog.data} job={job} />
        </div>
      )}
    </>
  );
}

function Section({ title, children }: { title: string; children: ReactNode }) {
  return (
    <section>
      <h2>{title}</h2>
      {children}
    </section>
  );
}

function DoctorReport({ report, catalog, job }: { report: DoctorReportDto; catalog: CatalogDto; job: ReportJob }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const on = (section: string) => job.sections.includes(section as ReportJob['sections'][number]);
  const date = (value: string) => formatDateShort(value, locale);
  return (
    <>
      <h1>{t('reports.print.title')}</h1>
      <p>
        <span className="strong">{report.profile.name ?? t('reports.print.noName')}</span>
        {report.profile.birthDate ? ` · ${t('reports.print.born')} ${date(report.profile.birthDate)}` : ''}
      </p>
      <p>
        {t('reports.print.period')}: {date(report.from)} – {date(report.to)} ·{' '}
        {t('reports.print.generated', { date: new Intl.DateTimeFormat(locale, { dateStyle: 'medium' }).format(report.generatedAt) })}
      </p>
      <p className="small muted">{t('reports.print.disclaimer')}</p>
      <ProfileBlock profile={report.profile} report={report} catalog={catalog} />
      {job.concerns.trim() && (
        <Section title={t('reports.print.concerns')}>
          <p style={{ whiteSpace: 'pre-wrap' }}>{job.concerns.trim()}</p>
        </Section>
      )}
      {on('summary') && <SummarySection report={report} />}
      {on('symptoms') && <SymptomsSection report={report} catalog={catalog} />}
      {on('reactions') && <ReactionsSection report={report} catalog={catalog} includeNotes={job.includeNotes} />}
      {on('medications') && <MedicationsSection report={report} catalog={catalog} />}
      {on('labs') && <LabsSection report={report} catalog={catalog} />}
      {on('triggers') && <TriggersSection report={report} catalog={catalog} />}
      {on('foods') && <FoodsSection report={report} catalog={catalog} />}
      {on('vitals') && <VitalsSection report={report} />}
      {on('photos') && <PhotosSection report={report} photoIds={job.photoIds} />}
      <p className="small muted" style={{ marginTop: '6mm' }}>
        {t('reports.print.methods')}
      </p>
    </>
  );
}

function ProfileBlock({ profile, report, catalog }: { profile: ProfileDto; report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const meds = new Map(catalog.medications.map((med) => [med.id, med]));
  const none = t('reports.print.none');
  // What is tried at the end of the period is not taken as the phases say.
  const tried = report.medicationTrials.filter((trial) => trial.startDate <= report.to && !isOver(trial, report.to) && appliesNow(trial, report.runningPhases));
  const regular = [
    ...report.runningPhases.map((phase) => {
      const med = meds.get(phase.medicationDefId);
      const trial = tried.find((item) => item.medicationDefId === phase.medicationDefId);
      return `${med?.name ?? '?'} ${planText(phase, med?.unit ?? '', t, currentLocale())}${trial ? ` (${triedText(trial, meds, t, currentLocale())})` : ''}`;
    }),
    ...tried
      .filter((trial) => !report.runningPhases.some((phase) => phase.medicationDefId === trial.medicationDefId))
      .map((trial) => `${meds.get(trial.medicationDefId ?? '')?.name ?? '?'} ${triedText(trial, meds, t, currentLocale())}`),
  ];
  return (
    <table className="kv keep">
      <tbody>
        <tr>
          <td>{t('reports.print.diagnoses')}</td>
          <td>
            {profile.diagnoses.length === 0
              ? none
              : profile.diagnoses.map((d) => `${d.status === 'SUSPECTED' ? `${t('profile.statuses.SUSPECTED')}: ` : ''}${d.text}`).join('; ')}
          </td>
        </tr>
        <tr>
          <td>{t('reports.print.regular')}</td>
          <td>
            {regular.length === 0 ? none : regular.join('; ')}
          </td>
        </tr>
        <tr>
          <td>{t('reports.print.emergency')}</td>
          <td>{profile.emergencyMeds.length === 0 ? none : profile.emergencyMeds.map((m) => `${m.name}${m.dose ? ` ${m.dose}` : ''}`).join('; ')}</td>
        </tr>
        <tr>
          <td>{t('reports.print.intolerances')}</td>
          <td>
            {profile.intolerances.length === 0
              ? none
              : sortIntolerances(profile.intolerances)
                  .map((i) => `${i.substance}${i.severe ? ` (${t('profile.severe')})` : ''}`)
                  .join(', ')}
          </td>
        </tr>
      </tbody>
    </table>
  );
}

function SummarySection({ report }: { report: DoctorReportDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const s = report.summary;
  const option = useMemo<ChartOption>(
    () => ({
      animation: false,
      grid: { left: 36, right: 10, top: 14, bottom: 26 },
      xAxis: {
        type: 'category',
        data: report.weeks.map((week) => new Intl.DateTimeFormat(locale, { day: '2-digit', month: '2-digit' }).format(dayjs(week.weekStart).toDate())),
        axisLabel: { fontSize: 9, color: '#333' },
      },
      yAxis: { type: 'value', minInterval: 1, axisLabel: { fontSize: 9, color: '#333' } },
      series: [{ type: 'bar', data: report.weeks.map((week) => week.reactions), itemStyle: { color: '#c92a2a' }, barMaxWidth: 18 }],
    }),
    [report.weeks, locale],
  );
  const g = s.episodesByGrade;
  return (
    <Section title={t('reports.sections.summary')}>
      <table className="kv keep">
        <tbody>
          <tr>
            <td>{t('reports.print.observed')}</td>
            <td>{t('reports.print.observedValue', { observed: s.observedDays, days: s.days })}</td>
          </tr>
          <tr>
            <td>{t('reports.print.reactions')}</td>
            <td>
              {t('reports.print.reactionsValue', { n: s.reactions, days: s.reactionDays })}
              {s.approximateReactions > 0 ? ` (${t('reports.print.approximate', { n: s.approximateReactions })})` : ''}
            </td>
          </tr>
          <tr>
            <td>{t('reports.print.episodes')}</td>
            <td>{t('reports.print.episodesValue', { g1: g[0], g2: g[1], g3: g[2], g4: g[3] })}</td>
          </tr>
          <tr>
            <td>{t('reports.print.burden')}</td>
            <td>{formatNumber(s.avgBurden, locale)}</td>
          </tr>
          <tr>
            <td>{t('reports.print.energy')}</td>
            <td>{formatNumber(s.avgEnergy, locale)}</td>
          </tr>
          <tr>
            <td>{t('reports.print.fluid')}</td>
            <td>{s.avgFluidMl !== null ? `${formatNumber(s.avgFluidMl, locale, 0)} ml` : '–'}</td>
          </tr>
          {(s.answeredEvenings ?? 0) > 0 && (
            <tr>
              <td>{t('reports.print.worse')}</td>
              <td>{t('reports.print.worseValue', { worse: s.worseDays, answered: s.answeredEvenings })}</td>
            </tr>
          )}
          {s.symptomFreeDays > 0 && (
            <tr>
              <td>{t('reports.print.symptomFree')}</td>
              <td>{s.symptomFreeDays}</td>
            </tr>
          )}
          {s.resting && (
            <tr>
              <td>{t('reports.print.resting', { position: t(`vitals.positionsInline.${s.resting.position}`), days: s.resting.days })}</td>
              <td>
                {[
                  s.resting.heartRate !== null ? `${t('vitals.heartRate')} ${formatNumber(s.resting.heartRate, locale)}/min` : null,
                  s.resting.systolic !== null && s.resting.diastolic !== null
                    ? `${t('vitals.bloodPressure')} ${formatNumber(s.resting.systolic, locale)}/${formatNumber(s.resting.diastolic, locale)} mmHg`
                    : null,
                ]
                  .filter(Boolean)
                  .join(' · ')}
              </td>
            </tr>
          )}
        </tbody>
      </table>
      {report.weeks.length > 1 && (
        <div className="keep">
          <h3>{t('reports.print.weekly')}</h3>
          <EChart option={option} renderer="svg" light width={640} height={150} />
        </div>
      )}
    </Section>
  );
}

function SymptomsSection({ report, catalog }: { report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const defs = new Map(catalog.symptoms.map((s) => [s.id, s]));
  const tags = new Map(catalog.tags.map((tag) => [tag.id, tag]));
  return (
    <Section title={t('reports.sections.symptoms')}>
      {report.symptoms.length === 0 ? (
        <p className="muted">{t('reports.print.noSymptoms')}</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>{t('reports.print.organ')}</th>
              <th>{t('reports.print.symptom')}</th>
              <th>{t('reports.print.days')}</th>
              <th>{t('reports.print.entries')}</th>
              <th>{t('reports.print.maxSeverity')}</th>
            </tr>
          </thead>
          <tbody>
            {report.symptoms.map((s, index) => (
              <tr key={index}>
                <td>{index === 0 || report.symptoms[index - 1].organSystem !== s.organSystem ? t(`organ.${s.organSystem}`) : ''}</td>
                <td>
                  {s.symptomDefId ? symptomName(defs.get(s.symptomDefId), t) : `${tags.get(s.tagId ?? '')?.name ?? '?'} (${t('reports.print.tag')})`}
                </td>
                <td>{s.days}</td>
                <td>{s.entries}</td>
                {/* Tags from the app carry no severity (they only count as moderate in the burden). */}
                <td>{s.symptomDefId ? t(`symptom.severities.${s.maxSeverity}`) : '–'}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Section>
  );
}

function ReactionsSection({ report, catalog, includeNotes }: { report: DoctorReportDto; catalog: CatalogDto; includeNotes: boolean }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const foods = new Map(catalog.foods.map((f) => [f.id, f.name]));
  const tags = new Map(catalog.tags.map((tag) => [tag.id, tag.name]));
  const meds = new Map(catalog.medications.map((m) => [m.id, m]));
  const rules = new Map(report.tryptase.map((rule) => [rule.resultId, rule]));
  return (
    <Section title={t('reports.sections.reactions')}>
      <p className="small muted">{t('reports.print.reactionsNote')}</p>
      {report.reactions.length === 0 ? (
        <p className="muted">{t('reports.print.noReactions')}</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>{t('reports.print.start')}</th>
              <th>{t('reports.print.duration')}</th>
              <th>{t('reports.print.grade')}</th>
              <th>{t('reports.print.organs')}</th>
              <th>{t('reports.print.suspects')}</th>
              <th>{t('reports.print.acute')}</th>
              <th>{t('reports.print.tryptase')}</th>
            </tr>
          </thead>
          <tbody>
            {report.reactions.map((r) => (
              <tr key={`${r.start}-${r.episodeId ?? ''}`}>
                <td>
                  {formatDateShort(r.date, locale)} {timeOf(r.start)}
                </td>
                <td>{r.end ? formatMinutes((r.end - r.start) / 60_000) : r.episodeId ? t('reports.print.open') : '–'}</td>
                <td className={r.critical ? 'alert' : undefined}>
                  {r.grade ? t('reports.print.gradeValue', { n: r.grade }) : t('reports.print.criticalNoEpisode')}
                </td>
                <td>{r.organSystems.map((o) => t(`organ.${o}`)).join(', ') || '–'}</td>
                <td>
                  {[...r.suspectedFoodIds.map((id) => foods.get(id) ?? '?'), ...r.suspectedTagIds.map((id) => tags.get(id) ?? '?')].join(', ') || '–'}
                  {includeNotes && r.comment ? <div className="small muted">{r.comment}</div> : null}
                </td>
                <td>
                  {r.acuteMedications.length === 0
                    ? '–'
                    : r.acuteMedications
                        .map((m) => {
                          const med = meds.get(m.medicationDefId);
                          return `${med?.name ?? '?'}${m.dose !== null ? ` ${formatNumber(m.dose, locale, 2)} ${med?.unit ?? ''}` : ''} (${timeOf(m.timestamp)})`;
                        })
                        .join('; ')}
                </td>
                <td>
                  {r.tryptaseResultIds.map((id) => rules.get(id)).filter(Boolean).map((rule) => t(`tryptase.outcome.${rule!.outcome}`)).join('; ') || '–'}
                  {r.photos > 0 ? <div className="small muted">{t('reports.print.photosLinked', { n: r.photos })}</div> : null}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </Section>
  );
}

/** "im Versuch: 40 mg · 08:00", or that it was left out. */
function triedText(trial: TrialDto, meds: Map<string, CatalogDto['medications'][number]>, t: TFunction, locale: string): string {
  if (trial.kind === 'OMIT') return t('reports.print.triedWithout');
  const plan = planText({ dose: trial.dose, timesPerDay: null, times: trial.times, everyDays: trial.everyDays }, meds.get(trial.medicationDefId ?? '')?.unit ?? '', t, locale);
  return t('reports.print.triedPlan', { plan });
}

function MedicationsSection({ report, catalog }: { report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const meds = new Map(catalog.medications.map((m) => [m.id, m]));
  return (
    <Section title={t('reports.sections.medications')}>
      {report.medications.length === 0 ? (
        <p className="muted">{t('reports.print.noIntakes')}</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>{t('reports.print.medication')}</th>
              <th>{t('reports.print.intakes')}</th>
              <th>{t('reports.print.days')}</th>
              <th>{t('reports.print.asNeeded')}</th>
            </tr>
          </thead>
          <tbody>
            {report.medications.map((use) => (
              <tr key={use.medicationDefId}>
                <td>{meds.get(use.medicationDefId)?.name ?? '?'}</td>
                <td>
                  {use.intakes}
                  {use.assumed ? ` ${t('reports.print.assumed', { n: use.assumed })}` : ''}
                </td>
                <td>{use.days}</td>
                <td>{use.asNeeded ? t('reports.print.per30', { n: formatNumber(use.per30Days, locale) }) : ''}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {report.medications.some((use) => use.assumed) && <p className="small muted">{t('reports.print.assumedNote')}</p>}
      {(report.phases.length > 0 || report.medicationTrials.length > 0) && (
        <>
          <h3>{t('reports.print.phases')}</h3>
          <table>
            <thead>
              <tr>
                <th>{t('reports.print.medication')}</th>
                <th>{t('reports.print.phaseRange')}</th>
                <th>{t('reports.print.dose')}</th>
                <th>{t('reports.print.adherence')}</th>
              </tr>
            </thead>
            <tbody>
              {report.phases.map((phase) => {
                const med = meds.get(phase.schedule.medicationDefId);
                return (
                  <tr key={phase.schedule.id}>
                    <td>{med?.name ?? '?'}</td>
                    <td>
                      {formatDateShort(phase.schedule.startDate, locale)} – {phase.schedule.endDate ? formatDateShort(phase.schedule.endDate, locale) : t('reports.print.ongoing')}
                    </td>
                    <td>{planText(phase.schedule, med?.unit ?? '', t, locale)}</td>
                    <td>
                      {phase.ratio !== null
                        ? t(phase.assumed || phase.skipped ? 'reports.print.adherenceStanding' : 'reports.print.adherenceValue', {
                            ratio: (phase.ratio * 100).toLocaleString(locale, { maximumFractionDigits: 0 }),
                            skipped: phase.skipped ?? 0,
                            logged: phase.loggedDays,
                            days: phase.days,
                          })
                        : t('reports.print.adherenceNone')}
                    </td>
                  </tr>
                );
              })}
              {report.medicationTrials.map((trial) => (
                <tr key={trial.id}>
                  <td>{meds.get(trial.medicationDefId ?? '')?.name ?? '?'}</td>
                  <td>
                    {formatDateShort(trial.startDate, locale)} – {formatDateShort(trial.endDate, locale)}
                  </td>
                  <td>{triedText(trial, meds, t, locale)}</td>
                  <td>–</td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
    </Section>
  );
}

function LabsSection({ report, catalog }: { report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const tests = new Map(catalog.labTests.map((test) => [test.id, test]));
  const sampling = (rule: DoctorReportDto['tryptase'][number]) => {
    const timing = t(`tryptase.timing.${rule.timing}`);
    return rule.latencyMin !== null && rule.latencyMin >= 0
      ? t('reports.print.samplingAt', { latency: t('tryptase.latency', { value: formatMinutes(rule.latencyMin) }), timing })
      : t('reports.print.sampling', { timing });
  };
  return (
    <Section title={t('reports.sections.labs')}>
      {report.labs.length === 0 && report.tryptase.length === 0 && <p className="muted">{t('reports.print.noLabs')}</p>}
      {report.labs.map((lab) => (
        <div key={lab.labTestId}>
          <h3>{labTestName(tests.get(lab.labTestId), t)}</h3>
          <table>
            <thead>
              <tr>
                <th>{t('common.date')}</th>
                <th>{t('reports.print.value')}</th>
                <th>{t('reports.print.reference')}</th>
                <th>{t('reports.print.context')}</th>
              </tr>
            </thead>
            <tbody>
              {lab.values.map((value) => {
                const flag = flagOf(value);
                return (
                  <tr key={value.id}>
                    <td>
                      {formatDateShort(value.date, locale)}
                      {value.timestamp ? ` ${timeOf(value.timestamp)}` : ''}
                    </td>
                    <td className={flag ? 'strong' : undefined}>
                      {formatLabValue(value, locale)} {value.unit ?? ''}
                      {flag === 'HIGH' ? ' ↑' : flag === 'LOW' ? ' ↓' : ''}
                    </td>
                    <td>{formatReference(value, locale)}</td>
                    <td>{t(`labs.contexts.${value.context}`)}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      ))}
      {report.tryptase.length > 0 && (
        <div className="keep">
          <h3>{t('tryptase.title')}</h3>
          {report.tryptase.map((rule) => (
            <p key={rule.resultId}>
              <span className="strong">
                {formatDateShort(rule.date, locale)}
                {rule.timestamp ? ` ${timeOf(rule.timestamp)}` : ''}: {t('tryptase.acute')}{' '}
                {rule.value !== null ? `${rule.comparator ?? ''}${formatNumber(rule.value, locale, 2)} ${rule.unit}` : '–'} –{' '}
                {t(`tryptase.outcome.${rule.outcome}`)}
              </span>
              {rule.baseline ? ` (${ruleFormula(rule, locale)})` : ''}. {t(`tryptase.explain.${rule.outcome}`)}
              {rule.outcome === 'MET' || rule.outcome === 'NOT_MET' ? ` ${sampling(rule)}` : ''}
            </p>
          ))}
          <p className="small muted">{t('tryptase.rule')}</p>
        </div>
      )}
    </Section>
  );
}

function TriggersSection({ report, catalog }: { report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const tr = report.triggers;
  const foods = new Map(catalog.foods.map((f) => [f.id, f.name]));
  const table = (rows: DoctorReportDto['triggers']['suspicious']) => (
    <table>
      <thead>
        <tr>
          <th>{t('reports.print.candidate')}</th>
          <th>{t('reports.print.opportunities')}</th>
          <th>{t('reports.print.observedExpected')}</th>
          <th>{t('reports.print.ratio')}</th>
          <th>{t('reports.print.latency')}</th>
          <th>{t('reports.print.remark')}</th>
        </tr>
      </thead>
      <tbody>
        {rows.map((c) => {
          const together = c.sameMeal.find((co) => co.share >= 0.5);
          return (
            <tr key={c.key}>
              <td className="strong">{keyLabel(c.key, catalog, t)}</td>
              <td>{c.n}</td>
              <td>
                {c.observed} ({formatNumber(c.expected, locale)})
              </td>
              <td>
                {c.ratio !== null ? formatNumber(c.ratio, locale) : '–'}
                {c.ratioLow !== null && c.ratioHigh !== null ? ` (${formatNumber(c.ratioLow, locale)}–${formatNumber(c.ratioHigh, locale)})` : ''}
              </td>
              <td>{formatMinutes(c.medianLatencyMin)}</td>
              <td>
                {c.severe ? <span className="alert">{t('reports.print.doctor')}</span> : null}
                {together ? <div className="small">{t('reports.print.together', { name: keyLabel(together.key, catalog, t) })}</div> : null}
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
  return (
    <Section title={t('reports.sections.triggers')}>
      {!tr.available ? (
        <p className="muted">{t('reports.print.triggersUnavailable')}</p>
      ) : (
        <>
          <p className="small">
            {t('reports.print.triggersIntro', {
              from: tr.from ? formatDateShort(tr.from, locale) : '–',
              to: tr.to ? formatDateShort(tr.to, locale) : '–',
              days: tr.observedDays,
              reactions: tr.reactions,
              window: tr.window,
              severity: tr.minSeverity,
            })}
          </p>
          <h3>{t('analysis.categories.SUSPICIOUS')}</h3>
          {tr.suspicious.length === 0 ? <p className="muted">{t('reports.print.noneSuspicious')}</p> : table(tr.suspicious)}
          <h3>{t('reports.print.watchTitle')}</h3>
          <p className="small muted">{t('reports.print.chance', { tested: tr.tested, chance: formatNumber(tr.chanceWatch, locale) })}</p>
          {tr.watch.length === 0 ? <p className="muted">{t('reports.print.noneWatch')}</p> : table(tr.watch)}
        </>
      )}
      <h3>{t('reports.print.challenges')}</h3>
      {report.challenges.length === 0 ? (
        <p className="muted">{t('reports.print.noChallenges')}</p>
      ) : (
        <>
          <table>
            <thead>
              <tr>
                <th>{t('reports.print.food')}</th>
                <th>{t('reports.print.start')}</th>
                <th>{t('reports.print.status')}</th>
                <th>{t('reports.print.verdict')}</th>
              </tr>
            </thead>
            <tbody>
              {report.challenges.map((challenge) => (
                <tr key={challenge.id}>
                  <td>{foods.get(challenge.foodItemId) ?? '?'}</td>
                  <td>{formatDateShort(challenge.startDate, locale)}</td>
                  <td>{t(`challenges.statuses.${challenge.status}`)}</td>
                  <td>{challenge.verdict ? t(`challenges.verdicts.${challenge.verdict}`) : '–'}</td>
                </tr>
              ))}
            </tbody>
          </table>
          <p className="small muted">{t('reports.print.challengeNote')}</p>
        </>
      )}
      {report.trials.length > 0 && (
        <>
          <h3>{t('reports.print.trials')}</h3>
          <table>
            <thead>
              <tr>
                <th>{t('reports.print.tried')}</th>
                <th>{t('reports.print.trialDays')}</th>
                <th>{t('reports.print.compared')}</th>
                <th>{t('reports.print.verdict')}</th>
              </tr>
            </thead>
            {report.trials.map((group) => {
              const taken = group.trials.filter((trial) => trial.startDate <= today() && !trial.held);
              return (
                <tbody key={group.trialId} style={{ breakInside: 'avoid' }}>
                  {taken.map((trial, index) => (
                    <tr key={trial.id}>
                      {index === 0 && <td rowSpan={taken.length}>{trialName(trial, catalog, t, locale)}</td>}
                      <td>
                        {formatDateShort(trial.startDate, locale)} – {formatDateShort(trial.endDate, locale)}
                      </td>
                      {index === 0 && (
                        <td rowSpan={taken.length}>
                          {resultWords(group, t) || '–'}
                          {group.safety.required ? <div className="alert">{t('reports.print.doctor')}</div> : null}
                        </td>
                      )}
                      <td>{trial.verdict ? t(`trials.verdicts.${trial.verdict}`) : !isOver(trial, today()) ? t('trials.states.RUNNING') : '–'}</td>
                    </tr>
                  ))}
                </tbody>
              );
            })}
          </table>
          <p className="small muted">{t('reports.print.trialsNote')}</p>
        </>
      )}
    </Section>
  );
}

function FoodsSection({ report, catalog }: { report: DoctorReportDto; catalog: CatalogDto }) {
  const { t } = useTranslation();
  const names = new Map(catalog.foods.map((f) => [f.id, f.name]));
  const line = (ids: string[]) => (ids.length === 0 ? '–' : ids.map((id) => names.get(id) ?? '?').join(', '));
  return (
    <Section title={t('reports.sections.foods')}>
      <table className="kv">
        <tbody>
          <tr>
            <td>{t('tolerance.SAFE')}</td>
            <td>{line(report.foods.safe)}</td>
          </tr>
          <tr>
            <td>{t('tolerance.DOSE_DEPENDENT')}</td>
            <td>{line(report.foods.doseDependent)}</td>
          </tr>
          <tr>
            <td>{t('tolerance.AVOID')}</td>
            <td>{line(report.foods.avoid)}</td>
          </tr>
        </tbody>
      </table>
      <p className="small muted">{t('reports.print.foodsNote')}</p>
    </Section>
  );
}

function VitalsSection({ report }: { report: DoctorReportDto }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  return (
    <Section title={t('reports.sections.vitals')}>
      {report.standTests.length === 0 ? (
        <p className="muted">{t('reports.print.noStandTests')}</p>
      ) : (
        <table>
          <thead>
            <tr>
              <th>{t('reports.print.start')}</th>
              <th>{t('standTest.protocol')}</th>
              <th>{t('reports.print.result')}</th>
              <th>{t('vitals.heartRate')}</th>
              <th>{t('vitals.bloodPressure')}</th>
            </tr>
          </thead>
          <tbody>
            {report.standTests.map((item) => (
              <tr key={item.test.id}>
                <td>
                  {formatDateShort(item.test.date, locale)} {timeOf(item.test.startTime)}
                </td>
                <td>
                  {t(`standTest.protocols.${item.test.protocol}`)}
                  <div className="small muted">{t(`standTest.statuses.${item.test.status}`)}</div>
                </td>
                <td className={item.doctorReasons.length > 0 ? 'alert' : 'strong'}>
                  {t(`standTest.overallShort.${item.overall}`)}
                  {item.doctorReasons.length > 0 ? <div className="small">{t('standTest.doctor')}</div> : null}
                </td>
                <td>
                  {t('reports.print.hrValue', { k: item.heartRate.readingsMet, n: item.heartRate.readings })}
                  {item.heartRate.maxIncrease !== null ? `, max. +${formatNumber(item.heartRate.maxIncrease, locale)}/min` : ''}
                </td>
                <td>{t(`standTest.bpOutcomes.${item.bloodPressure.outcome}`)}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <p className="small muted">{t('reports.print.standTestNote')}</p>
    </Section>
  );
}

function PhotosSection({ report, photoIds }: { report: DoctorReportDto; photoIds: string[] }) {
  const { t } = useTranslation();
  const locale = currentLocale();
  const chosen = report.photos.filter((photo) => photoIds.includes(photo.id));
  if (chosen.length === 0) return null;
  return (
    <Section title={t('reports.sections.photos')}>
      <div className="photos">
        {chosen.map((photo) => (
          <div key={photo.id} className="photo">
            <img src={thumbnailUrl(photo.id)} alt={displayName(photo)} />
            <div>
              {formatDateShort(photo.date, locale)}
              {photo.timestamp ? ` ${timeOf(photo.timestamp)}` : ''} · {displayName(photo)}
            </div>
          </div>
        ))}
      </div>
    </Section>
  );
}
