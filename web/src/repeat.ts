// Opakovanie úloh – rovnaké pravidlá ako v Android aplikácii (data/Repeat.kt). Bez závislostí, aby sa dalo testovať.
//
// Uložené ako krátky text: počet + jednotka, napr. '1d', '2w', '1m', '1y'.
// Pri mesiacoch a rokoch môže nasledovať pôvodný deň v mesiaci ('1m@31'), aby úloha z 31. januára
// po februári (28.) pokračovala zase 31. marca.

export type RepeatUnit = 'd' | 'w' | 'm' | 'y';
export interface Repeat { every: number; unit: RepeatUnit; anchor: number | null }

export function parseRepeat(code: string | null): Repeat | null {
  const m = code?.match(/^([1-9][0-9]?)([dwmy])(?:@(29|30|31))?$/);
  return m ? { every: Number(m[1]), unit: m[2] as RepeatUnit, anchor: m[3] ? Number(m[3]) : null } : null;
}

const daysInMonth = (y: number, m0: number) => new Date(y, m0 + 1, 0).getDate();
const isMonthly = (r: Repeat) => r.unit === 'm' || r.unit === 'y';

/** Kód aj s pôvodným dňom v mesiaci, ak je to 29. – 31. */
export function withAnchor(code: string, dueAt: number): string {
  const r = parseRepeat(code);
  if (!r || !isMonthly(r) || r.anchor) return code;
  const day = new Date(dueAt).getDate();
  return day > 28 ? `${code}@${day}` : code;
}

/** Najbližší termín po dueAt, ktorý je neskôr ako dnešný deň. Čas dňa ostáva rovnaký. */
export function nextDue(dueAt: number, code: string, now = Date.now()): number | null {
  const r = parseRepeat(code);
  if (!r) return null;
  const d = new Date(dueAt);
  const n = new Date(now);
  const tomorrow = new Date(n.getFullYear(), n.getMonth(), n.getDate() + 1).getTime();
  for (let k = 1; k < 100000; k++) {
    const step = r.every * k;
    let next: Date;
    if (isMonthly(r)) {
      const first = new Date(d.getFullYear(), d.getMonth() + step * (r.unit === 'y' ? 12 : 1), 1);
      const day = Math.min(r.anchor ?? d.getDate(), daysInMonth(first.getFullYear(), first.getMonth()));
      next = new Date(first.getFullYear(), first.getMonth(), day, d.getHours(), d.getMinutes());
    } else {
      next = new Date(d.getFullYear(), d.getMonth(), d.getDate() + step * (r.unit === 'w' ? 7 : 1), d.getHours(), d.getMinutes());
    }
    if (next.getTime() >= tomorrow) return next.getTime();
  }
  return null;
}

/**
 * ID ďalšieho výskytu. Je dané úlohou a dátumom, takže keď ju dvaja ľudia odškrtnú naraz,
 * nevzniknú dve – druhý zápis databáza odmietne.
 */
export function occurrenceId(taskId: string, due: number): string {
  const d = new Date(due);
  const p = (n: number) => String(n).padStart(2, '0');
  return `${taskId.split('_')[0]}_${d.getFullYear()}${p(d.getMonth() + 1)}${p(d.getDate())}`;
}

const forms: Record<RepeatUnit, [string, string, string]> = {
  d: ['deň', 'dni', 'dní'], w: ['týždeň', 'týždne', 'týždňov'], m: ['mesiac', 'mesiace', 'mesiacov'], y: ['rok', 'roky', 'rokov'],
};

/** „každý týždeň“, „každé 2 týždne“, „každých 6 mesiacov“ */
export function repeatLabel(code: string | null): string | null {
  const r = parseRepeat(code);
  if (!r) return null;
  const f = forms[r.unit];
  if (r.every === 1) return `každý ${f[0]}`;
  return r.every <= 4 ? `každé ${r.every} ${f[1]}` : `každých ${r.every} ${f[2]}`;
}

/** Kód bez pôvodného dňa – na porovnanie s voľbami vo formulári. */
export const baseRepeat = (code: string | null) => code?.split('@')[0] ?? null;
export const REPEAT_PRESETS = ['1d', '1w', '2w', '1m', '3m', '6m', '1y'];
