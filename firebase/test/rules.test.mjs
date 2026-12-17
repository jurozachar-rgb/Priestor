// Automatické testy bezpečnostných pravidiel Firestore (spúšťajú sa v GitHub Actions v emulátore).
import { test, before, after, beforeEach } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  initializeTestEnvironment, assertSucceeds, assertFails,
} from '@firebase/rules-unit-testing';
import {
  doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs, query, where,
  serverTimestamp, arrayUnion, arrayRemove, deleteField, Timestamp, writeBatch,
} from 'firebase/firestore';

let env;
const DAY = 24 * 3600 * 1000;

before(async () => {
  env = await initializeTestEnvironment({
    projectId: 'demo-priestor',
    firestore: { rules: readFileSync(new URL('../firestore.rules', import.meta.url), 'utf8') },
  });
});
after(async () => { await env.cleanup(); });

const db = (uid) => env.authenticatedContext(uid).firestore();
const anon = () => env.unauthenticatedContext().firestore();

// Výchozí stav: oblasť "nakup" vlastní alice, je v nej aj bob. Carol je cudzia.
beforeEach(async () => {
  await env.clearFirestore();
  await env.withSecurityRulesDisabled(async (ctx) => {
    const f = ctx.firestore();
    await setDoc(doc(f, 'spaces/nakup'), {
      name: 'Nákup', ownerId: 'alice', members: ['alice', 'bob'],
      memberNames: { alice: 'Alica', bob: 'Bob' }, sections: [], color: 1, createdAt: Timestamp.now(),
    });
    await setDoc(doc(f, 'spaces/nakup/tasks/t1'), {
      title: 'Mlieko', note: '', sectionId: null, dueAt: null, hasTime: false, done: false,
      doneAt: null, doneByName: null, createdBy: 'alice', createdByName: 'Alica', createdAt: Timestamp.now(),
    });
    await setDoc(doc(f, 'invites/ABCD2345'), {
      spaceId: 'nakup', spaceName: 'Nákup', createdBy: 'alice',
      createdAt: Timestamp.now(), expiresAt: Timestamp.fromMillis(Date.now() + 7 * DAY),
    });
    await setDoc(doc(f, 'invites/OLDX2345'), {
      spaceId: 'nakup', spaceName: 'Nákup', createdBy: 'alice',
      createdAt: Timestamp.now(), expiresAt: Timestamp.fromMillis(Date.now() - DAY),
    });
  });
});

const newTask = (uid, extra = {}) => ({
  title: 'Chlieb', note: '', sectionId: null, dueAt: null, hasTime: false, done: false,
  doneAt: null, doneByName: null, createdBy: uid, createdByName: uid, createdAt: serverTimestamp(), ...extra,
});

// ---------- Čítanie ----------

test('neprihlásený nevidí nič', async () => {
  await assertFails(getDoc(doc(anon(), 'spaces/nakup')));
  await assertFails(getDoc(doc(anon(), 'invites/ABCD2345')));
});

test('člen vidí oblasť a úlohy, cudzí nie', async () => {
  await assertSucceeds(getDoc(doc(db('bob'), 'spaces/nakup')));
  await assertSucceeds(getDocs(collection(db('bob'), 'spaces/nakup/tasks')));
  await assertFails(getDoc(doc(db('carol'), 'spaces/nakup')));
  await assertFails(getDocs(collection(db('carol'), 'spaces/nakup/tasks')));
});

test('zoznam oblastí iba s filtrom na seba', async () => {
  await assertSucceeds(getDocs(query(collection(db('carol'), 'spaces'), where('members', 'array-contains', 'carol'))));
  await assertFails(getDocs(collection(db('carol'), 'spaces')));
});

test('zoznam pozvánok iba vlastných', async () => {
  await assertSucceeds(getDocs(query(collection(db('alice'), 'invites'), where('createdBy', '==', 'alice'))));
  await assertFails(getDocs(collection(db('carol'), 'invites')));
});

test('iné kolekcie sú zakázané', async () => {
  await assertFails(setDoc(doc(db('alice'), 'users/alice'), { a: 1 }));
  await assertFails(getDoc(doc(db('alice'), 'users/alice')));
});

// ---------- Oblasti ----------

const newSpace = (uid, extra = {}) => ({
  name: 'Chata', ownerId: uid, members: [uid], memberNames: { [uid]: uid },
  sections: [{ id: 'a', name: 'Nakúpiť' }], color: 2, createdAt: serverTimestamp(), ...extra,
});

test('vytvorenie oblasti: iba sám pre seba', async () => {
  await assertSucceeds(setDoc(doc(db('carol'), 'spaces/s1'), newSpace('carol')));
  await assertFails(setDoc(doc(db('carol'), 'spaces/s2'), newSpace('carol', { ownerId: 'alice' })));
  await assertFails(setDoc(doc(db('carol'), 'spaces/s3'), newSpace('carol', { members: ['carol', 'alice'] })));
  await assertFails(setDoc(doc(db('carol'), 'spaces/s4'), newSpace('carol', { name: '' })));
  await assertFails(setDoc(doc(db('carol'), 'spaces/s5'), newSpace('carol', { name: 'x'.repeat(101) })));
  await assertFails(setDoc(doc(db('carol'), 'spaces/s6'), newSpace('carol', { admin: true })));
  await assertFails(setDoc(doc(anon(), 'spaces/s7'), newSpace('carol')));
});

test('člen mení názov a sekcie, nie vlastníka ani členov', async () => {
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), { name: 'Potraviny' }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), { sections: [{ id: 'x', name: 'Drogéria' }] }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { ownerId: 'bob' }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { members: arrayUnion('carol') }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { members: arrayRemove('alice') }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { 'memberNames.alice': 'Hacker' }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), { 'memberNames.bob': 'Bobo' }));
});

test('cudzí nemôže meniť ani mazať oblasť', async () => {
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup'), { name: 'X' }));
  await assertFails(deleteDoc(doc(db('carol'), 'spaces/nakup')));
});

test('mazať oblasť môže iba vlastník', async () => {
  await assertFails(deleteDoc(doc(db('bob'), 'spaces/nakup')));
  await assertSucceeds(deleteDoc(doc(db('alice'), 'spaces/nakup')));
});

test('vlastník odoberie člena, člen nie', async () => {
  const remove = { members: arrayRemove('bob'), 'memberNames.bob': deleteField() };
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup'), remove));
  await assertSucceeds(updateDoc(doc(db('alice'), 'spaces/nakup'), remove));
});

test('vlastník nemôže odobrať sám seba', async () => {
  await assertFails(updateDoc(doc(db('alice'), 'spaces/nakup'), {
    members: arrayRemove('alice'), 'memberNames.alice': deleteField(),
  }));
});

test('člen môže odísť', async () => {
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), {
    members: arrayRemove('bob'), 'memberNames.bob': deleteField(),
  }));
});

// ---------- Pozvánky ----------

const join = (uid, code) => updateDoc(doc(db(uid), 'spaces/nakup'), {
  members: arrayUnion(uid), [`memberNames.${uid}`]: uid, lastJoinCode: code,
});

test('pripojenie s platnou pozvánkou', async () => {
  await assertSucceeds(getDoc(doc(db('carol'), 'invites/ABCD2345')));
  await assertSucceeds(join('carol', 'ABCD2345'));
});

test('pripojenie bez pozvánky, s neplatnou alebo prepadnutou zlyhá', async () => {
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup'), { members: arrayUnion('carol') }));
  await assertFails(join('carol', 'ZZZZ9999'));
  await assertFails(join('carol', 'OLDX2345'));
});

test('pri pripojení sa nedá pridať niekto iný', async () => {
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup'), {
    members: arrayUnion('carol', 'dave'), 'memberNames.carol': 'c', lastJoinCode: 'ABCD2345',
  }));
});

const invite = (uid, extra = {}) => ({
  spaceId: 'nakup', spaceName: 'Nákup', createdBy: uid, createdAt: serverTimestamp(),
  expiresAt: Timestamp.fromMillis(Date.now() + 7 * DAY), ...extra,
});

test('pozvánku vytvorí iba člen, max. 7 dní, kód 8 znakov', async () => {
  await assertSucceeds(setDoc(doc(db('bob'), 'invites/QWER2345'), invite('bob')));
  await assertFails(setDoc(doc(db('carol'), 'invites/QWER2346'), invite('carol')));
  await assertFails(setDoc(doc(db('bob'), 'invites/QWER2347'), invite('alice')));
  await assertFails(setDoc(doc(db('bob'), 'invites/QWER2348'),
    invite('bob', { expiresAt: Timestamp.fromMillis(Date.now() + 30 * DAY) })));
  await assertFails(setDoc(doc(db('bob'), 'invites/SHORT6'), invite('bob')));
});

test('existujúcu pozvánku nemožno prepísať', async () => {
  await assertFails(setDoc(doc(db('bob'), 'invites/ABCD2345'), invite('bob')));
});

// ---------- Úlohy ----------

test('člen pridá úlohu, cudzí nie', async () => {
  await assertSucceeds(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t2'), newTask('bob')));
  await assertFails(setDoc(doc(db('carol'), 'spaces/nakup/tasks/t3'), newTask('carol')));
});

test('autor úlohy sa nedá sfalšovať ani zmeniť', async () => {
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t4'), newTask('alice')));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'), { createdBy: 'bob' }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'), { createdByName: 'Bob' }));
});

test('úloha musí mať platné polia a rozumnú veľkosť', async () => {
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t5'), newTask('bob', { title: '' })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t6'), newTask('bob', { title: 'x'.repeat(501) })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t7'), newTask('bob', { note: 'x'.repeat(5001) })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t8'), newTask('bob', { extra: 1 })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t9'), newTask('bob', { done: true })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t10'), newTask('bob', { dueAt: 'zajtra' })));
});

test('člen odškrtne, upraví a zmaže úlohu', async () => {
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'),
    { done: true, doneAt: serverTimestamp(), doneByName: 'Bob' }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'),
    { title: 'Mlieko 2x', dueAt: Timestamp.fromMillis(Date.now() + DAY), hasTime: true }));
  await assertSucceeds(deleteDoc(doc(db('bob'), 'spaces/nakup/tasks/t1')));
});

test('člen zmení poradie úlohy, poradie musí byť číslo', async () => {
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'), { order: 3 }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'), { order: 1.5 }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'), { order: 'prvá' }));
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup/tasks/t1'), { order: 0 }));
});

test('cudzí nemôže upraviť ani zmazať úlohu', async () => {
  await assertFails(updateDoc(doc(db('carol'), 'spaces/nakup/tasks/t1'), { done: true }));
  await assertFails(deleteDoc(doc(db('carol'), 'spaces/nakup/tasks/t1')));
});

test('odobratý člen stratí prístup', async () => {
  await updateDoc(doc(db('alice'), 'spaces/nakup'), { members: arrayRemove('bob'), 'memberNames.bob': deleteField() });
  await assertFails(getDoc(doc(db('bob'), 'spaces/nakup')));
  await assertFails(getDocs(collection(db('bob'), 'spaces/nakup/tasks')));
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t11'), newTask('bob')));
});

// ---------- Kalendár činností ----------

const seedLog = async () => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const f = ctx.firestore();
    await setDoc(doc(f, 'spaces/kosenie'), {
      name: 'Kosenie', ownerId: 'alice', members: ['alice', 'bob'], memberNames: { alice: 'Alica', bob: 'Bob' },
      sections: [], color: 0, createdAt: Timestamp.now(), kind: 'log',
    });
    await setDoc(doc(f, 'spaces/kosenie/entries/e1'), {
      date: '2026-11-01', note: '', createdBy: 'alice', createdByName: 'Alica', createdAt: Timestamp.now(),
    });
  });
};
const newEntry = (uid, extra = {}) => ({
  date: '2026-12-20', note: 'aj za plotom', createdBy: uid, createdByName: uid, createdAt: serverTimestamp(), ...extra,
});

test('činnosť: vytvorenie s kind log, iný kind nie, kind sa nedá zmeniť', async () => {
  await assertSucceeds(setDoc(doc(db('carol'), 'spaces/l1'), newSpace('carol', { sections: [], kind: 'log' })));
  await assertFails(setDoc(doc(db('carol'), 'spaces/l2'), newSpace('carol', { kind: 'admin' })));
  await assertFails(updateDoc(doc(db('carol'), 'spaces/l1'), { kind: deleteField() }));
  await assertFails(updateDoc(doc(db('alice'), 'spaces/nakup'), { kind: 'log' }));
});

test('člen činnosti číta, zapisuje, upravuje a maže záznamy, cudzí nie', async () => {
  await seedLog();
  await assertSucceeds(getDocs(collection(db('bob'), 'spaces/kosenie/entries')));
  await assertSucceeds(setDoc(doc(db('bob'), 'spaces/kosenie/entries/e2'), newEntry('bob')));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/kosenie/entries/e1'), { date: '2026-11-02', note: 'x' }));
  await assertSucceeds(deleteDoc(doc(db('bob'), 'spaces/kosenie/entries/e1')));
  await assertFails(getDocs(collection(db('carol'), 'spaces/kosenie/entries')));
  await assertFails(setDoc(doc(db('carol'), 'spaces/kosenie/entries/e3'), newEntry('carol')));
  await assertFails(deleteDoc(doc(db('carol'), 'spaces/kosenie/entries/e2')));
});

test('záznam: platné polia, autor sa nedá sfalšovať ani zmeniť', async () => {
  await seedLog();
  await assertFails(setDoc(doc(db('bob'), 'spaces/kosenie/entries/a'), newEntry('bob', { createdBy: 'alice' })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/kosenie/entries/b'), newEntry('bob', { date: '20.12.2026' })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/kosenie/entries/c'), newEntry('bob', { note: 'x'.repeat(1001) })));
  await assertFails(setDoc(doc(db('bob'), 'spaces/kosenie/entries/d'), newEntry('bob', { extra: 1 })));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/kosenie/entries/e1'), { createdBy: 'bob' }));
});

test('záznamy sa nedajú zapísať do bežnej oblasti', async () => {
  await assertFails(setDoc(doc(db('bob'), 'spaces/nakup/entries/e1'), newEntry('bob')));
});

// ---------- Checklisty ----------

const seedChecklist = async (n = 1) => {
  await env.withSecurityRulesDisabled(async (ctx) => {
    const f = ctx.firestore();
    await setDoc(doc(f, 'spaces/kufor'), {
      name: 'Dovolenka', ownerId: 'alice', members: ['alice', 'bob'], memberNames: { alice: 'Alica', bob: 'Bob' },
      sections: [], color: 1, createdAt: Timestamp.now(), kind: 'checklist',
    });
    const b = writeBatch(f);
    for (let i = 0; i < n; i++) {
      b.set(doc(f, `spaces/kufor/tasks/p${i}`), newTask('alice', { order: i, done: true, doneByName: 'Alica', createdAt: Timestamp.now() }));
    }
    await b.commit();
  });
};

test('checklist: vytvorenie, bežná oblasť sa naň nedá zmeniť', async () => {
  await assertSucceeds(setDoc(doc(db('carol'), 'spaces/c1'), newSpace('carol', { sections: [], kind: 'checklist' })));
  await assertFails(updateDoc(doc(db('carol'), 'spaces/c1'), { kind: 'log' }));
  await assertFails(updateDoc(doc(db('alice'), 'spaces/nakup'), { kind: 'checklist' }));
});

test('checklist: člen pridá, zaškrtne, presunie a zmaže položku, cudzí nie', async () => {
  await seedChecklist();
  await assertSucceeds(setDoc(doc(db('bob'), 'spaces/kufor/tasks/n'), newTask('bob', { order: 1 })));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/kufor/tasks/n'), { done: true, doneAt: serverTimestamp(), doneByName: 'Bob' }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/kufor/tasks/n'), { title: 'Pas a lístky' }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/kufor/tasks/n'), { order: 0 }));
  await assertSucceeds(deleteDoc(doc(db('bob'), 'spaces/kufor/tasks/n')));
  await assertFails(getDocs(collection(db('carol'), 'spaces/kufor/tasks')));
  await assertFails(updateDoc(doc(db('carol'), 'spaces/kufor/tasks/p0'), { done: false }));
  await assertFails(setDoc(doc(db('carol'), 'spaces/kufor/tasks/x'), newTask('carol')));
});

test('checklist: vyčistenie 200 zaškrtnutí naraz, položky zostanú', async () => {
  await seedChecklist(200);
  const f = db('bob');
  const b = writeBatch(f);
  for (let i = 0; i < 200; i++) b.update(doc(f, `spaces/kufor/tasks/p${i}`), { done: false, doneAt: null, doneByName: null });
  await assertSucceeds(b.commit());
  const after = (await getDocs(collection(f, 'spaces/kufor/tasks'))).docs;
  assert.equal(after.length, 200);
  assert.ok(after.every((d) => d.get('done') === false));
});

// ---------- Zneplatnenie pozvánok ----------

const removeBob = { members: arrayRemove('bob'), 'memberNames.bob': deleteField(), invitesValidFrom: serverTimestamp() };

test('odobratý člen sa nevráti starým kódom, novou pozvánkou áno', async () => {
  await assertSucceeds(updateDoc(doc(db('alice'), 'spaces/nakup'), removeBob));
  await assertFails(join('bob', 'ABCD2345'));
  await assertFails(join('carol', 'ABCD2345'));
  await assertSucceeds(setDoc(doc(db('alice'), 'invites/NEWC2345'), invite('alice')));
  await assertSucceeds(join('bob', 'NEWC2345'));
});

test('odobratý člen si nevytvorí novú pozvánku a jeho stará neplatí', async () => {
  await assertSucceeds(setDoc(doc(db('bob'), 'invites/BBBB2345'), invite('bob')));
  // aj staršia verzia aplikácie, ktorá invitesValidFrom neposiela
  await assertSucceeds(updateDoc(doc(db('alice'), 'spaces/nakup'), { members: arrayRemove('bob'), 'memberNames.bob': deleteField() }));
  await assertFails(join('bob', 'BBBB2345'));
  await assertFails(setDoc(doc(db('bob'), 'invites/BBBB2346'), invite('bob')));
});

test('zneplatniť pozvánky môže iba vlastník a iba k aktuálnemu času', async () => {
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { invitesValidFrom: serverTimestamp() }));
  await assertFails(updateDoc(doc(db('alice'), 'spaces/nakup'), { invitesValidFrom: Timestamp.fromMillis(0) }));
  await assertSucceeds(updateDoc(doc(db('alice'), 'spaces/nakup'), { invitesValidFrom: serverTimestamp() }));
  await assertFails(updateDoc(doc(db('alice'), 'spaces/nakup'), { invitesValidFrom: deleteField() }));
});

test('sekcií môže byť najviac 30', async () => {
  const many = (n) => Array.from({ length: n }, (_, i) => ({ id: `s${i}`, name: `Sekcia ${i}` }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), { sections: many(30) }));
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup'), { name: 'S 30 sekciami' }));
  await assertFails(updateDoc(doc(db('bob'), 'spaces/nakup'), { sections: many(31) }));
});

test('záznam s nezmyselným dátumom neprejde', async () => {
  await seedLog();
  await assertFails(setDoc(doc(db('bob'), 'spaces/kosenie/entries/z'), newEntry('bob', { date: '2026-99-99' })));
});

// ---------- Opakovanie, priradenie, interval činnosti ----------

test('opakovaná a priradená úloha: platné hodnoty prejdú, nezmysly nie', async () => {
  const t = (id) => doc(db('bob'), `spaces/nakup/tasks/${id}`);
  const due = Timestamp.fromMillis(Date.now() + DAY);
  for (const [i, repeat] of ['1d', '2w', '1m', '1m@31', '99y'].entries()) {
    await assertSucceeds(setDoc(t(`r${i}`), newTask('bob', { dueAt: due, repeat, assignee: 'alice' })));
  }
  for (const [i, repeat] of ['0d', '1x', '100d', '1m@28', 'm', '', 5].entries()) {
    await assertFails(setDoc(t(`z${i}`), newTask('bob', { dueAt: due, repeat })));
  }
  await assertFails(setDoc(t('a1'), newTask('bob', { assignee: 'x'.repeat(129) })));
  await assertFails(setDoc(t('a2'), newTask('bob', { assignee: 5 })));
  await assertSucceeds(updateDoc(t('t1'), { repeat: '1w', assignee: 'bob' }));
  await assertSucceeds(updateDoc(t('t1'), { repeat: null, assignee: null }));
});

test('ďalší výskyt opakovanej úlohy sa nedá vytvoriť dvakrát', async () => {
  const next = { dueAt: Timestamp.fromMillis(Date.now() + 8 * DAY), repeat: '1w' };
  await assertSucceeds(updateDoc(doc(db('bob'), 'spaces/nakup/tasks/t1'),
    { done: true, doneAt: serverTimestamp(), doneByName: 'Bob', repeat: null }));
  await assertSucceeds(setDoc(doc(db('bob'), 'spaces/nakup/tasks/t1_20270101'), newTask('bob', next)));
  await assertFails(setDoc(doc(db('alice'), 'spaces/nakup/tasks/t1_20270101'), newTask('alice', next)));
});

test('interval činnosti nastaví člen, cudzí nie, iba rozumný počet dní', async () => {
  await seedLog();
  const s = (uid) => doc(db(uid), 'spaces/kosenie');
  await assertSucceeds(updateDoc(s('bob'), { interval: 14 }));
  await assertSucceeds(updateDoc(s('alice'), { interval: 365 }));
  await assertFails(updateDoc(s('bob'), { interval: 0 }));
  await assertFails(updateDoc(s('bob'), { interval: 3651 }));
  await assertFails(updateDoc(s('bob'), { interval: '14' }));
  await assertFails(updateDoc(s('carol'), { interval: 14 }));
  await assertSucceeds(updateDoc(s('bob'), { interval: deleteField() }));
});

test('kópia checklistu: 200 položiek naraz do nového zoznamu', async () => {
  const f = db('bob');
  await assertSucceeds(setDoc(doc(f, 'spaces/kopia'), newSpace('bob', { sections: [], kind: 'checklist' })));
  const b = writeBatch(f);
  for (let i = 0; i < 200; i++) b.set(doc(f, `spaces/kopia/tasks/k${i}`), newTask('bob', { order: i }));
  await assertSucceeds(b.commit());
});

test('nové úlohy od poslednej kontroly a úlohy s blížiacim sa termínom sa dajú vyhľadať, cudzí nemôže', async () => {
  const q = (uid) => query(collection(db(uid), 'spaces/nakup/tasks'), where('createdAt', '>', Timestamp.fromMillis(0)));
  const d = (uid) => query(collection(db(uid), 'spaces/nakup/tasks'), where('dueAt', '>=', Timestamp.fromMillis(0)));
  assert.equal((await assertSucceeds(getDocs(q('bob')))).size, 1);
  await assertSucceeds(getDocs(d('bob')));
  await assertFails(getDocs(q('carol')));
  await assertFails(getDocs(d('carol')));
});
