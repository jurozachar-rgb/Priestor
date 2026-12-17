import { useState } from 'react';
import { isoDate, parseIso, timeValue } from '../format';
import { type Space, type TaskItem, assigneeOf, memberName, titleSuggestions } from '../model';
import { REPEAT_PRESETS, type RepeatUnit, baseRepeat, parseRepeat, repeatLabel } from '../repeat';
import * as Repo from '../repo';
import { Chip, ConfirmDialog, Modal, Suggestions } from '../ui';

/** Pridanie alebo úprava úlohy. task == null → nová úloha. */
export function TaskEditor({ space, task, defaultSectionId, onClose, allTasks = [] }: {
  space: Space; task: TaskItem | null; defaultSectionId: string | null; onClose: () => void;
  /** všetky úlohy oblasti vrátane archívu – z nich sú návrhy pri písaní */
  allTasks?: TaskItem[];
}) {
  const due = task?.dueAt != null ? new Date(task.dueAt) : null;
  const [title, setTitle] = useState(task?.title ?? '');
  const [note, setNote] = useState(task?.note ?? '');
  const [sectionId, setSectionId] = useState<string | null>(task?.sectionId ?? defaultSectionId);
  const [date, setDate] = useState(due ? isoDate(due) : '');
  const [time, setTime] = useState(due && task?.hasTime ? timeValue(due) : '');
  const [repeat, setRepeat] = useState<string | null>(baseRepeat(task?.repeat ?? null));
  const [custom, setCustom] = useState(repeat != null && !REPEAT_PRESETS.includes(repeat));
  const [assignee, setAssignee] = useState<string | null>(task ? assigneeOf(space, task) : null);
  const me = Repo.currentUser()?.uid;
  const rep = parseRepeat(repeat);
  const [confirmDelete, setConfirmDelete] = useState(false);
  const suggestions = task ? [] : titleSuggestions(title, allTasks);

  const save = () => {
    if (!title.trim()) return;
    let dueAt: number | null = null;
    if (date) {
      const d = parseIso(date);
      if (time) { const [h, m] = time.split(':').map(Number); d.setHours(h, m, 0, 0); }
      dueAt = d.getTime();
    }
    // Ak sa termín ani opakovanie nezmenili, necháme pôvodný kód (pamätá si deň v mesiaci, napr. 31.).
    const same = task != null && task.dueAt === dueAt && baseRepeat(task.repeat) === repeat;
    Repo.saveTask(space.id, task, {
      title, note, sectionId, dueAt, hasTime: !!(date && time), repeat: same ? task.repeat : repeat, assignee,
    });
    onClose();
  };

  return (
    <>
      <Modal title={task ? 'Upraviť úlohu' : 'Nová úloha'} onClose={onClose} actions={<>
        {task && <button type="button" className="text danger push-left" onClick={() => setConfirmDelete(true)}>Zmazať</button>}
        <button type="button" className="text" onClick={onClose}>Zrušiť</button>
        <button type="submit" form="task-form" className="primary" disabled={!title.trim()}>Uložiť</button>
      </>}>
        <form id="task-form" className="stack" onSubmit={(e) => { e.preventDefault(); save(); }}
          onKeyDown={(e) => { if (e.key === 'Enter' && (e.ctrlKey || e.metaKey)) save(); }}>
          <div>
            <label className="label" htmlFor="t-title">Čo treba urobiť</label>
            <input id="t-title" className="field" value={title} maxLength={500} autoFocus
              onChange={(e) => setTitle(e.target.value)} autoComplete="off" />
            {!task && (
              <Suggestions items={suggestions} onPick={(t) => {
                setTitle(t);
                const from = suggestions.find((s) => s.title === t);
                if (sectionId == null && from?.sectionId && space.sections.some((s) => s.id === from.sectionId)) setSectionId(from.sectionId);
              }} />
            )}
          </div>
          <div>
            <label className="label" htmlFor="t-note">Poznámka (nepovinné)</label>
            <textarea id="t-note" className="field" rows={3} value={note} maxLength={5000}
              onChange={(e) => setNote(e.target.value)} />
          </div>
          {space.sections.length > 0 && (
            <div className="chips flat" role="group" aria-label="Sekcia">
              <Chip selected={sectionId == null} onClick={() => setSectionId(null)}>Bez sekcie</Chip>
              {space.sections.map((s) => (
                <Chip key={s.id} selected={sectionId === s.id} onClick={() => setSectionId(s.id)}>{s.name}</Chip>
              ))}
            </div>
          )}
          <div className="row wrap">
            <div>
              <label className="label" htmlFor="t-date">Termín</label>
              <input id="t-date" type="date" className="field" value={date} onChange={(e) => setDate(e.target.value)} />
            </div>
            <div>
              <label className="label" htmlFor="t-time">Čas (nepovinné)</label>
              <input id="t-time" type="time" className="field" value={time} disabled={!date}
                onChange={(e) => setTime(e.target.value)} />
            </div>
            {date && <button type="button" className="text align-end" onClick={() => { setDate(''); setTime(''); setRepeat(null); setCustom(false); }}>Bez termínu</button>}
          </div>
          {date && (
            <div className="row wrap">
              <div>
                <label className="label" htmlFor="t-repeat">Opakovanie</label>
                <select id="t-repeat" className="field" value={custom ? 'custom' : repeat ?? ''} onChange={(e) => {
                  const v = e.target.value;
                  setCustom(v === 'custom');
                  setRepeat(v === 'custom' ? repeat ?? '1m' : v || null);
                }}>
                  <option value="">Neopakovať</option>
                  {REPEAT_PRESETS.map((r) => <option key={r} value={r}>{repeatLabel(r)}</option>)}
                  <option value="custom">vlastné…</option>
                </select>
              </div>
              {custom && rep && (
                <>
                  <div>
                    <label className="label" htmlFor="t-every">Každých</label>
                    <input id="t-every" type="number" min={1} max={99} className="field num" value={rep.every}
                      onChange={(e) => setRepeat(`${Math.min(99, Math.max(1, Math.round(Number(e.target.value)) || 1))}${rep.unit}`)} />
                  </div>
                  <div>
                    <label className="label" htmlFor="t-unit">Jednotka</label>
                    <select id="t-unit" className="field" value={rep.unit}
                      onChange={(e) => setRepeat(`${rep.every}${e.target.value as RepeatUnit}`)}>
                      <option value="d">dní</option><option value="w">týždňov</option>
                      <option value="m">mesiacov</option><option value="y">rokov</option>
                    </select>
                  </div>
                </>
              )}
              {repeat && <p className="hint full">Po odškrtnutí sa sama vytvorí znova s ďalším termínom.</p>}
            </div>
          )}
          {space.members.length > 1 && (
            <div>
              <span className="label">Kto to urobí</span>
              <div className="chips flat" role="group" aria-label="Kto to urobí">
                <Chip selected={assignee == null} onClick={() => setAssignee(null)}>Ktokoľvek</Chip>
                {space.members.map((id) => (
                  <Chip key={id} selected={assignee === id} onClick={() => setAssignee(id)}>
                    {id === me ? 'Ja' : memberName(space, id)}
                  </Chip>
                ))}
              </div>
              {assignee && <p className="hint">Termín pripomenie iba tomuto človeku.</p>}
            </div>
          )}
          {task?.createdByName && <p className="hint">Pridal(a): {task.createdByName}</p>}
        </form>
      </Modal>
      {confirmDelete && task && (
        <ConfirmDialog title="Zmazať úlohu?" text={task.title} confirm="Zmazať" onClose={() => setConfirmDelete(false)}
          onConfirm={() => { Repo.deleteTask(task); onClose(); }} />
      )}
    </>
  );
}
