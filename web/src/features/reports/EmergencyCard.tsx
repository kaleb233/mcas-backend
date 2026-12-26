import { useLayoutEffect, useRef } from 'react';
import type { CatalogDto, ProfileDto, ScheduleDto, TrialDto } from '../../api/types.gen';
import i18n from '../../i18n';
import { today } from '../../lib/dates';
import { cardIntolerances, sortIntolerances } from '../../lib/profile';
import { fitWhole } from '../../lib/reports';

const CARD_DIAGNOSES = 2;
const CARD_MEDS = 3;
const CARD_INTOLERANCES = 4;

/** Card and sheet speak German and English whatever language the app uses. */
function useBilingual() {
  const de = i18n.getFixedT('de');
  const en = i18n.getFixedT('en');
  return (key: string, values: Record<string, unknown> = {}) => {
    const a = de(key, values);
    const b = en(key, values);
    return a === b ? a : `${a} / ${b}`;
  };
}

function formatDate(date: string | null | undefined): string {
  if (!date) return '';
  const [y, m, d] = date.split('-');
  return `${d}.${m}.${y}`;
}

function asOf(profile: ProfileDto): string {
  if (!profile.updatedAt) return '–';
  const date = new Date(profile.updatedAt);
  return `${String(date.getDate()).padStart(2, '0')}.${String(date.getMonth() + 1).padStart(2, '0')}.${date.getFullYear()}`;
}

function More({ hidden }: { hidden: number }) {
  const both = useBilingual();
  if (hidden <= 0) return null;
  return <div className="more">+{hidden} → {both('card.seeSheet')}</div>;
}

/**
 * Front and back of the credit-card sized card (85.6 × 54 mm). Lists show whole entries only and say "+N" for the rest;
 * [onOverflow] reports when long texts still do not fit (the sheet always has everything).
 */
export function CardFaces({
  profile,
  layout = 'row',
  onOverflow,
}: {
  profile: ProfileDto;
  layout?: 'row' | 'column';
  onOverflow?: (overflow: boolean) => void;
}) {
  const both = useBilingual();
  const front = useRef<HTMLDivElement>(null);
  const back = useRef<HTMLDivElement>(null);
  const diagnoses = fitWhole(profile.diagnoses, CARD_DIAGNOSES);
  const meds = fitWhole(profile.emergencyMeds, CARD_MEDS);
  const intolerances = fitWhole(cardIntolerances(profile.intolerances), CARD_INTOLERANCES);
  const contact = profile.contacts[0];
  const doctor = profile.doctors[0];

  useLayoutEffect(() => {
    const over = [front.current, back.current].some((el) => el !== null && el.scrollHeight > el.clientHeight + 1);
    onOverflow?.(over);
  });

  return (
    <div className={`mcas-ec-pair${layout === 'column' ? ' column' : ''}`} data-testid="card-pair">
      <div className="mcas-ec" ref={front} data-testid="card-front">
        <div className="bar" />
        <div className="title">{both('card.title')}</div>
        <div className="name">{profile.name ?? '–'}</div>
        {profile.birthDate && (
          <div>
            {both('card.born')} {formatDate(profile.birthDate)}
          </div>
        )}
        {diagnoses.shown.length > 0 && <div className="label">{both('card.diagnoses')}</div>}
        {diagnoses.shown.map((diagnosis, index) => (
          <div key={index} className="strong">
            {diagnosis.status === 'SUSPECTED' ? `${both('card.suspected')}: ` : ''}
            {diagnosis.text}
          </div>
        ))}
        <More hidden={diagnoses.hidden} />
        <div className="emergency">{both('card.emergencyCall')}: 112</div>
        {contact && (
          <div>
            <span className="label">{both('card.contact')}: </span>
            {contact.name}
            {contact.relation ? ` (${contact.relation})` : ''} {contact.phone}
          </div>
        )}
        <More hidden={profile.contacts.length - 1} />
      </div>
      <div className="mcas-ec" ref={back} data-testid="card-back">
        <div className="label" style={{ marginTop: 0 }}>
          {both('card.emergencyMeds')}
        </div>
        {meds.shown.length === 0 && <div>–</div>}
        {meds.shown.map((med, index) => (
          <div key={index} className="strong">
            {med.name}
            {med.dose ? ` – ${med.dose}` : ''}
          </div>
        ))}
        <More hidden={meds.hidden} />
        <div className="label">{both('card.drugIntolerances')}</div>
        {intolerances.shown.length === 0 && <div>–</div>}
        {intolerances.shown.map((item, index) => (
          <div key={index}>
            <span className={item.severe ? 'strong' : undefined}>{item.substance}</span>
            {item.severe ? ` (${both('card.severe')})` : ''}
          </div>
        ))}
        <More hidden={intolerances.hidden} />
        {doctor && (
          <>
            <div className="label">{both('card.doctor')}</div>
            <div>
              {doctor.name}
              {doctor.phone ? ` · ${doctor.phone}` : ''}
            </div>
          </>
        )}
        <More hidden={profile.doctors.length - 1} />
        <div className="label">
          {both('card.asOf')}: {asOf(profile)} · {both('card.selfMade')}
        </div>
      </div>
    </div>
  );
}

/**
 * The A6 sheet with everything; it grows (and continues on the next page) instead of cutting anything off. [tried] are the
 * medications that are part of a trial now: what is really taken is what matters here.
 */
export function SupplementSheet({ profile, catalog, phases, tried }: { profile: ProfileDto; catalog?: CatalogDto; phases: ScheduleDto[]; tried: TrialDto[] }) {
  const both = useBilingual();
  const meds = new Map((catalog?.medications ?? []).map((med) => [med.id, med]));
  const amount = (dose: number | null, medicationId: string | null) => (dose === null ? '' : `${dose.toLocaleString('de-DE')} ${meds.get(medicationId ?? '')?.unit ?? ''}`.trim());
  const onTop = tried.filter((trial) => !phases.some((phase) => phase.medicationDefId === trial.medicationDefId));
  // At its own times it is not taken as often as the plan beside it says.
  const plan = (trial: TrialDto) => [amount(trial.dose, trial.medicationDefId), trial.times.length > 0 ? both('card.timesPerDay', { n: trial.times.length }) : ''].filter(Boolean).join(', ');
  // On a day left out it is as usual, and that may be today.
  const exception = (trial: TrialDto) =>
    trial.skippedDates.includes(today()) ? `, ${both(trial.kind === 'MEDICATION' ? 'card.trialNotOn' : 'card.trialUsualOn', { date: formatDate(today()) })}` : '';
  const intolerances = sortIntolerances(profile.intolerances);
  return (
    <div className="mcas-ec-sheet" data-testid="card-sheet">
      <h2>{both('card.sheetTitle')}</h2>
      <p className="strong">
        {profile.name ?? '–'}
        {profile.birthDate ? ` · ${both('card.born')} ${formatDate(profile.birthDate)}` : ''}
        {profile.bloodType ? ` · ${both('card.bloodType')} ${profile.bloodType.replace('-', '−')}` : ''}
      </p>
      <p className="strong">{both('card.emergencyCall')}: 112</p>

      {profile.diagnoses.length > 0 && (
        <>
          <h3>{both('card.diagnoses')}</h3>
          {profile.diagnoses.map((diagnosis, index) => (
            <p key={index}>
              {diagnosis.status === 'SUSPECTED' ? `${both('card.suspected')}: ` : ''}
              {diagnosis.text}
              {diagnosis.since ? ` (${both('card.since')} ${diagnosis.since})` : ''}
            </p>
          ))}
        </>
      )}

      {profile.emergencyPlan && (
        <>
          <h3>{both('card.plan')}</h3>
          <p className="plan">{profile.emergencyPlan}</p>
          {(profile.emergencyPlanAuthor || profile.emergencyPlanDate) && (
            <p>
              {profile.emergencyPlanAuthor ? `${both('card.planBy')} ${profile.emergencyPlanAuthor}` : ''}
              {profile.emergencyPlanAuthor && profile.emergencyPlanDate ? ', ' : ''}
              {profile.emergencyPlanDate ? `${both('card.asOf')} ${formatDate(profile.emergencyPlanDate)}` : ''}
            </p>
          )}
        </>
      )}

      {profile.emergencyMeds.length > 0 && (
        <>
          <h3>{both('card.emergencyMeds')}</h3>
          {profile.emergencyMeds.map((med, index) => {
            const excipients = med.medicationDefId ? meds.get(med.medicationDefId)?.excipients : null;
            return (
              <p key={index}>
                <span className="strong">{med.name}</span>
                {med.dose ? ` – ${med.dose}` : ''}
                {med.instructions ? ` – ${med.instructions}` : ''}
                {excipients ? ` (${both('card.excipients')}: ${excipients})` : ''}
              </p>
            );
          })}
        </>
      )}

      {(phases.length > 0 || onTop.length > 0) && (
        <>
          <h3>{both('card.regularMeds')}</h3>
          {phases.map((phase) => {
            const med = meds.get(phase.medicationDefId);
            const trial = tried.find((item) => item.medicationDefId === phase.medicationDefId);
            return (
              <p key={phase.id}>
                <span className="strong">{med?.name ?? '?'}</span>
                {phase.dose !== null ? ` ${amount(phase.dose, phase.medicationDefId)}` : ''}
                {phase.timesPerDay ? `, ${both('card.timesPerDay', { n: phase.timesPerDay })}` : ''}
                {(phase.everyDays ?? 1) > 1 ? `, ${both('card.everyDays', { n: phase.everyDays })}` : ''}
                {med?.excipients ? ` (${both('card.excipients')}: ${med.excipients})` : ''}
                {trial && (
                  <>
                    {' – '}
                    <span className="strong">
                      {both(trial.kind === 'OMIT' ? 'card.trialWithout' : 'card.trialDose', { plan: plan(trial), until: formatDate(trial.endDate) })}
                      {exception(trial)}
                    </span>
                  </>
                )}
              </p>
            );
          })}
          {onTop.map((trial) => {
            const med = meds.get(trial.medicationDefId ?? '');
            return (
              <p key={trial.id}>
                <span className="strong">{med?.name ?? '?'}</span>
                {trial.dose !== null ? ` ${amount(trial.dose, trial.medicationDefId)}` : ''}
                {trial.times.length > 0 ? `, ${both('card.timesPerDay', { n: trial.times.length })}` : ''}
                {trial.everyDays > 1 ? `, ${both('card.everyDays', { n: trial.everyDays })}` : ''}
                {med?.excipients ? ` (${both('card.excipients')}: ${med.excipients})` : ''} –{' '}
                <span className="strong">
                  {both('card.trialNew', { until: formatDate(trial.endDate) })}
                  {exception(trial)}
                </span>
              </p>
            );
          })}
        </>
      )}

      {intolerances.length > 0 && (
        <>
          <h3>{both('card.intolerances')}</h3>
          {intolerances.map((item, index) => (
            <p key={index}>
              <span className={item.severe ? 'strong' : undefined}>{item.substance}</span> ({both(`card.kinds.${item.kind}`)}
              {item.severe ? `, ${both('card.severe')}` : ''}){item.reaction ? `: ${item.reaction}` : ''}
            </p>
          ))}
        </>
      )}

      {profile.anesthesiaNotes && (
        <>
          <h3>{both('card.anesthesia')}</h3>
          <p className="plan">{profile.anesthesiaNotes}</p>
        </>
      )}

      {profile.contacts.length > 0 && (
        <>
          <h3>{both('card.contacts')}</h3>
          {profile.contacts.map((contact, index) => (
            <p key={index}>
              {contact.name}
              {contact.relation ? ` (${contact.relation})` : ''}: {contact.phone}
            </p>
          ))}
        </>
      )}

      {profile.doctors.length > 0 && (
        <>
          <h3>{both('card.doctors')}</h3>
          {profile.doctors.map((doctor, index) => (
            <p key={index}>
              {doctor.name}
              {doctor.specialty ? ` (${doctor.specialty})` : ''}
              {doctor.phone ? ` · ${doctor.phone}` : ''}
              {doctor.address ? ` · ${doctor.address}` : ''}
            </p>
          ))}
        </>
      )}

      {profile.notes && (
        <>
          <h3>{both('card.notes')}</h3>
          <p className="plan">{profile.notes}</p>
        </>
      )}

      <p className="muted" style={{ marginTop: '3mm' }}>
        {both('card.notCertificate')} · {both('card.asOf')}: {asOf(profile)}
      </p>
    </div>
  );
}
