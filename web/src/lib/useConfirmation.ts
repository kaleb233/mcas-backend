import { useState } from 'react';
import type { ChallengeSafetyDto } from '../api/types.gen';

/** What the person says about [ChallengeSafetyDto.known]: a tick, and what goes out with it. */
export interface Confirmation {
  confirmed: boolean;
  /** To be sent. The server asks once more if there is more by now than the person was shown. */
  input: { safetyConfirmed: boolean; safetyConfirmedFor: string[] | null };
  onChange: (confirmed: boolean) => void;
}

/**
 * The tick that a doctor knows of what [safety] names. It is about exactly that: if something is added while the form is open,
 * it has to be set anew.
 */
export function useConfirmation(safety: ChallengeSafetyDto | null | undefined): Confirmation {
  const [confirmedFor, setConfirmedFor] = useState<string | null>(null);
  const known = safety?.known ?? [];
  const shown = JSON.stringify(known);
  const confirmed = confirmedFor === shown;
  return { confirmed, input: { safetyConfirmed: confirmed, safetyConfirmedFor: confirmed ? known : null }, onChange: (value) => setConfirmedFor(value ? shown : null) };
}
