import { useState } from 'react';
import type { Ctx } from '../App';
import { activityDue, addDays, isOverdue, isoDate, relativeDays, spaceColor, todayIso } from '../format';
import { navigate, useEntries, useOpenTasks } from '../hooks';
import { type Space, type TaskItem, assigneeOf } from '../model';
import * as Repo from '../repo';
import { Chip, Dot } from '../ui';
import { TaskRow, assigneeLabel } from './SpaceView';
import { TaskEditor } from './TaskEditor';

type Item =
  | { kind: 'task'; id: string; day: string; sort: number; late: boolean; space: Space; task: TaskItem }
  | { kind: 'activity'; id: string; day: string; sort: number; late: boolean; space: Space; last: string };

/** Termíny zo všetkých oblastí a činnosti s pravidelnou pripomienkou: po termíne, dnes, najbližších 7 dní. */
export function TodayView({ ctx }: { ctx: Ctx }) {
  const areas = ctx.areas ?? [];
  const timed = (ctx.activities ?? []).filter((a) => a.interval);
  const tasks = useOpenTasks(areas.map((a) => a.id));
  const entries = useEntries(timed.map((a) => a.id));
  const [onlyMine, setOnlyMine] = useState(false);
  const [editing, setEditing] = useState<{ space: Space; task: TaskItem } | null>(null);

  if (ctx.all === null || tasks === null) return <div className="center-pane"><div className="spinner" aria-label="Načítavam" /></div>;

  const me = ctx.user.uid;
  const today = todayIso();
  const weekEnd = addDays(today, 7);
  const areaById = new Map(areas.map((a) => [a.id, a]));

  const all: Item[] = [];
  for (const t of tasks) {
    const space = areaById.get(t.spaceId);
    if (!space || t.dueAt == null) continue;
    const day = isoDate(new Date(t.dueAt));
    if (day <= weekEnd) all.push({ kind: 'task', id: t.id, day, sort: t.dueAt, late: isOverdue(t.dueAt, t.hasTime), space, task: t });
  }
  for (const a of timed) {
    const d = activityDue(a.interval, entries.filter((e) => e.spaceId === a.id).map((e) => e.date), today);
    if (d && d.due <= weekEnd) {
      all.push({ kind: 'activity', id: a.id, day: d.due, sort: new Date(`${d.due}T00:00`).getTime(), late: d.due < today, space: a, last: d.last });
    }
  }
  const foreign = (i: Item) => { const a = i.kind === 'task' ? assigneeOf(i.space, i.task) : null; return a != null && a !== me; };
  const hasForeign = all.some(foreign);
  const items = (onlyMine && hasForeign ? all.filter((i) => !foreign(i)) : all).sort((a, b) => a.sort - b.sort);
  const groups = [
    { title: 'Po termíne', late: true, list: items.filter((i) => i.late) },
    { title: 'Dnes', late: false, list: items.filter((i) => !i.late && i.day === today) },
    { title: 'Najbližších 7 dní', late: false, list: items.filter((i) => !i.late && i.day > today) },
  ].filter((g) => g.list.length > 0);

  return (
    <div className="page">
      <header className="page-head"><h1 className="page-title grow">Dnes</h1></header>
      {hasForeign && (
        <div className="chips" role="group" aria-label="Zobraziť">
          <Chip selected={!onlyMine} onClick={() => setOnlyMine(false)}>Všetky</Chip>
          <Chip selected={onlyMine} onClick={() => setOnlyMine(true)}>Moje a nepriradené</Chip>
        </div>
      )}
      {groups.length === 0 && (
        <p className="empty">Na dnes ani na najbližší týždeň nie je nič s termínom.</p>
      )}
      {groups.map((g) => (
        <section key={g.title} className="group">
          <h2 className={`group-title${g.late ? ' late' : ''}`}>{g.title}</h2>
          <ul className="tasks">
            {g.list.map((i) => i.kind === 'task' ? (
              <TaskRow key={i.id} task={i.task} sectionName={i.space.name} assigneeName={assigneeLabel(i.space, i.task, me)}
                onOpen={() => setEditing(i)}
                onCheck={() => {
                  const undo = Repo.completeTask(i.task);
                  ctx.toast({ text: `Hotovo: ${i.task.title}`, action: { label: 'Späť', run: undo } });
                }} />
            ) : (
              <li key={i.id} className="task">
                <span className="act-mark"><Dot color={spaceColor(i.space.color)} size={14} /></span>
                <button type="button" className="task-body" onClick={() => navigate(`/log/${i.space.id}`)}>
                  <span className="task-title">{i.space.name}</span>
                  <span className={`task-meta wrap${i.late ? ' overdue' : ''}`}>termín {relativeDays(i.day, today)} · naposledy {relativeDays(i.last, today)}</span>
                </button>
                <button type="button" className="text" onClick={() => {
                  const undo = Repo.addEntry(i.space.id, today, '');
                  ctx.toast({ text: `Zapísané na dnes: ${i.space.name}`, action: { label: 'Späť', run: undo } });
                }}>Zapísať dnes</button>
              </li>
            ))}
          </ul>
        </section>
      ))}
      {editing && (
        <TaskEditor space={editing.space} task={editing.task} defaultSectionId={null} onClose={() => setEditing(null)} />
      )}
    </div>
  );
}
