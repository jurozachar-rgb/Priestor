import assert from 'node:assert/strict';
import { test } from 'node:test';
import { nextDue, occurrenceId, parseRepeat, repeatLabel, withAnchor } from '../src/repeat.ts';

const at = (y: number, m: number, d: number, h = 0, min = 0) => new Date(y, m - 1, d, h, min).getTime();
const eq = (a: number | null, b: number) => assert.equal(a && new Date(a).toString(), new Date(b).toString());

test('včas alebo skôr: presne o jeden interval', () => {
  eq(nextDue(at(2026, 12, 18), '1w', at(2026, 12, 18, 10)), at(2026, 12, 25));
  eq(nextDue(at(2026, 12, 18), '1w', at(2026, 12, 16)), at(2026, 12, 25));
  eq(nextDue(at(2026, 12, 18, 14, 30), '1d', at(2026, 12, 18, 20)), at(2026, 12, 19, 14, 30));
});
test('po termíne: preskočí zmeškané a zachová deň v týždni', () => {
  eq(nextDue(at(2026, 12, 1), '1w', at(2026, 12, 17)), at(2026, 12, 22));
  eq(nextDue(at(2026, 12, 1), '1w', at(2026, 12, 8)), at(2026, 12, 15));
});
test('koniec mesiaca sa nestratí po februári', () => {
  const code = withAnchor('1m', at(2027, 1, 31));
  assert.equal(code, '1m@31');
  eq(nextDue(at(2027, 1, 31), code, at(2027, 1, 31)), at(2027, 2, 28));
  eq(nextDue(at(2027, 2, 28), code, at(2027, 2, 28)), at(2027, 3, 31));
  eq(nextDue(at(2028, 2, 29), '1y@29', at(2028, 2, 29)), at(2029, 2, 28));
});
test('zmena času: rovnaká hodina', () => {
  eq(nextDue(at(2027, 3, 27, 8), '1d', at(2027, 3, 27, 9)), at(2027, 3, 28, 8));
});
test('ID výskytu sa nereťazí', () => {
  assert.equal(occurrenceId('abc', at(2027, 1, 5)), 'abc_20270105');
  assert.equal(occurrenceId('abc_20270105', at(2027, 1, 12)), 'abc_20270112');
});
test('texty a neplatné kódy', () => {
  assert.equal(repeatLabel('1w'), 'každý týždeň');
  assert.equal(repeatLabel('2w'), 'každé 2 týždne');
  assert.equal(repeatLabel('6m'), 'každých 6 mesiacov');
  for (const c of ['0d', '1x', '', '100d', '1m@28']) assert.equal(parseRepeat(c), null);
});
