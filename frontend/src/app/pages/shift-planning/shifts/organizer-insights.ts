import { PersonRecord, ShiftView } from './shift-plan.service';

export type SmartTagId =
  | 'minor-consent'
  | 'minor-no-consent'
  | 'returning'
  | 'first-timer'
  | 'has-car'
  | 'health'
  | 'bring-friend';

export interface SmartTag {
  id: SmartTagId;
  label: string;
  color: 'amber' | 'red' | 'green' | 'blue' | 'teal' | 'purple' | 'slate';
  tooltip: string;
}

export type PreferenceMatchStatus = 'MATCHED' | 'NEUTRAL' | 'MISMATCHED';

export interface PreferenceMatchSummary {
  matched: number;
  stated: number;
  percent: number | null;
}

export interface ShirtBucket {
  label: string;
  count: number;
}

export function foldText(value: string | null | undefined): string {
  if (!value) return '';
  return value
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .toLowerCase()
    .trim();
}

export function extractSmartTags(person: PersonRecord | undefined): SmartTag[] {
  if (!person) return [];
  const tags: SmartTag[] = [];
  const noteRaw = person.notes?.trim() ?? '';
  const folded = foldText(noteRaw);

  if (typeof person.age === 'number' && person.age < 18) {
    if (folded.includes('acord parinte')) {
      tags.push({
        id: 'minor-consent',
        label: 'Minor (Consent)',
        color: 'amber',
        tooltip: noteRaw || `Age ${person.age}`,
      });
    } else {
      tags.push({
        id: 'minor-no-consent',
        label: 'Minor (No consent)',
        color: 'red',
        tooltip: noteRaw || `Age ${person.age} without parental consent note`,
      });
    }
  }

  if (folded.includes('anul trecut') || folded.includes('returning')) {
    tags.push({ id: 'returning', label: 'Returning', color: 'green', tooltip: noteRaw });
  }
  if (folded.includes('prima data') || folded.includes('first time')) {
    tags.push({ id: 'first-timer', label: 'First-timer', color: 'blue', tooltip: noteRaw });
  }
  if (folded.includes('am masina') || folded.includes('masina') || /\bcar\b/.test(folded)) {
    tags.push({ id: 'has-car', label: 'Has car', color: 'teal', tooltip: noteRaw });
  }
  if (folded.includes('alergic') || folded.includes('alergie') || folded.includes('allergy')) {
    tags.push({ id: 'health', label: 'Health / Allergy', color: 'purple', tooltip: noteRaw });
  }
  if (folded.includes('aduce un prieten') || folded.includes('prieten')) {
    tags.push({ id: 'bring-friend', label: 'Bring-a-friend', color: 'slate', tooltip: noteRaw });
  }

  return tags;
}

export function matchPreference(
  preferredPost: string | null | undefined,
  shiftPost: string
): PreferenceMatchStatus {
  const pref = foldText(preferredPost);
  if (!pref) return 'NEUTRAL';
  return pref === foldText(shiftPost) ? 'MATCHED' : 'MISMATCHED';
}

export function computePreferenceMatchRate(
  shifts: readonly ShiftView[],
  peopleById: ReadonlyMap<string, PersonRecord>
): PreferenceMatchSummary {
  let matched = 0;
  let stated = 0;
  for (const sv of shifts) {
    for (const seat of sv.volunteers) {
      const person = peopleById.get(seat.personId);
      const status = matchPreference(person?.preferredPost, sv.shift.post);
      if (status !== 'NEUTRAL') {
        stated++;
        if (status === 'MATCHED') matched++;
      }
    }
  }
  return {
    matched,
    stated,
    percent: stated === 0 ? null : Math.round((matched / stated) * 100),
  };
}

export function computeShirtSummary(people: readonly PersonRecord[]): ShirtBucket[] {
  const counts: Record<string, number> = {
    S: 0,
    M: 0,
    L: 0,
    XL: 0,
    'Other / Not specified': 0,
  };
  for (const p of people) {
    const size = p.shirtSize?.trim().toUpperCase();
    if (size === 'S' || size === 'M' || size === 'L' || size === 'XL') {
      counts[size]++;
    } else {
      counts['Other / Not specified']++;
    }
  }
  return [
    { label: 'S', count: counts['S'] },
    { label: 'M', count: counts['M'] },
    { label: 'L', count: counts['L'] },
    { label: 'XL', count: counts['XL'] },
    { label: 'Not specified', count: counts['Other / Not specified'] },
  ];
}
