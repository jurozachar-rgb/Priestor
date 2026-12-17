import { useState } from 'react';
import type { Ctx } from '../App';
import { firstFreeColor } from '../format';
import { navigate, useTasks } from '../hooks';
import { type Space, type TaskItem, checklistOrder } from '../model';
import * as Repo from '../repo';
import { ColorPicker, ConfirmDialog, Icon, IconButton, Menu, Modal, TextInputDialog, Tile } from '../ui';
import { ColorDialog } from './SpaceView';

/** Prehľad checklistov (Dovolenka, Chata, Lyžovačka…). */
export function ChecklistsView({ ctx }: { ctx: Ctx }) {
  const lists = ctx.checklists;
  const [creating, setCreating] = useState(false);
  if (lists === null) return <div className="center-pane"><div className="spinner" aria-label="Načítavam" /></div>;

  const dialog = creating && (
    <NewChecklistDialog usedColors={lists.map((l) => l.color)} onClose={() => setCreating(false)}
      onCreate={(name, color) => { setCreating(false); navigate(`/check/${Repo.createChecklist(name, color)}`); }} />
  );

  if (lists.length === 0) {
    return (
      <div className="center-pane narrow-text">
        <span className="big-icon"><Icon name="checklist" size={48} /></span>
        <h1 className="page-title">Checklisty</h1>
        <p className="muted">Zoznam na kontrolu, či máte všetko – napríklad pri balení na dovolenku. Zaškrtnuté položky v ňom zostanú a pred ďalšou cestou ich jedným tlačidlom vyčistíte.</p>
        <div className="button-col">
          <button type="button" className="primary" onClick={() => setCreating(true)}>Vytvoriť checklist</button>
        </div>
        {dialog}
      </div>
    );
  }
  return (
    <div className="page">
      <header className="page-head">
        <h1 className="page-title grow">Checklisty</h1>
        <button type="button" className="primary" onClick={() => setCreating(true)}><Icon name="add" size={20} /> Nový checklist</button>
      </header>
      <div className="cards">
        {lists.map((l) => <ChecklistCard key={l.id} list={l} />)}
      </div>
      {dialog}
    </div>
  );
}

function ChecklistCard({ list }: { list: Space }) {
  const items = useTasks(list.id);
  return (
    <button type="button" className="card" onClick={() => navigate(`/check/${list.id}`)}>
      <Tile name={list.name} color={list.color} size={44} />
      <span className="card-text">
        <span className="card-title">{list.name}</span>
        <span className="card-sub">{items ? progressText(items) : '\u00a0'}</span>
      </span>
      {list.members.length > 1 && <span className="side-count" title="Zdieľané"><Icon name="people" size={16} />{list.members.length}</span>}
    </button>
  );
}

function progressText(items: TaskItem[]): string {
  if (items.length === 0) return 'Zatiaľ bez položiek';
  const done = items.filter((t) => t.done).length;
  return done === items.length ? `Všetko zaškrtnuté (${done})` : `Zaškrtnuté ${done} z ${items.length}`;
}

/** Jeden checklist. Zaškrtnuté položky zostávajú na svojom mieste. */
export function ChecklistView({ space, ctx }: { space: Space; ctx: Ctx }) {
  const tasks = useTasks(space.id);
  const [quick, setQuick] = useState('');
  const [editing, setEditing] = useState<TaskItem | null>(null);
  const [dialog, setDialog] = useState<null | 'copy' | 'rename' | 'color' | 'delete' | 'leave'>(null);
  const [drag, setDrag] = useState<{ id: string; items: TaskItem[] } | null>(null);

  const isOwner = space.ownerId === ctx.user.uid;
  const saved = [...(tasks ?? [])].sort(checklistOrder);
  const items = drag?.items ?? saved;
  const checked = saved.filter((t) => t.done);

  const add = () => {
    if (!quick.trim()) return;
    Repo.addChecklistItem(space.id, quick, Math.max(saved.length - 1, ...saved.map((t) => t.order ?? 0)) + 1);
    setQuick('');
  };
  const move = (from: number, to: number) => {
    const next = [...saved];
    next.splice(to, 0, ...next.splice(from, 1));
    Repo.reorderTasks(space.id, next);
  };
  const clear = () => {
    Repo.setAllDone(space.id, checked, false);
    ctx.toast({ text: 'Zaškrtnutia sú vyčistené.', action: { label: 'Späť', run: () => Repo.setAllDone(space.id, checked, true) } });
  };
  const remove = (t: TaskItem, index: number) => {
    Repo.deleteTask(t);
    ctx.toast({ text: `Zmazané: ${t.title}`, action: { label: 'Späť', run: () => Repo.restoreChecklistItem(t, t.order ?? index) } });
  };

  return (
    <div className="page">
      <header className="page-head">
        <IconButton icon="back" label="Späť na checklisty" onClick={() => navigate('/check')} />
        <Tile name={space.name} color={space.color} size={40} />
        <h1 className="page-title grow">{space.name}</h1>
        <IconButton icon="personAdd" label="Členovia a pozvánky" onClick={() => navigate(`/s/${space.id}/members`)} />
        <Menu items={[
          { label: 'Vytvoriť kópiu', onClick: () => setDialog('copy') },
          { label: 'Premenovať', onClick: () => setDialog('rename') },
          { label: 'Zmeniť farbu', onClick: () => setDialog('color') },
          isOwner
            ? { label: 'Zmazať checklist', onClick: () => setDialog('delete'), danger: true }
            : { label: 'Opustiť checklist', onClick: () => setDialog('leave'), danger: true },
        ]} />
      </header>

      <form className="quick-add inline" onSubmit={(e) => { e.preventDefault(); add(); }}>
        <input className="field" value={quick} onChange={(e) => setQuick(e.target.value)} maxLength={500}
          placeholder="Pridať položku…" aria-label="Nová položka" autoComplete="off" />
        <button type="submit" className="primary" disabled={!quick.trim()}>Pridať</button>
      </form>

      {tasks === null ? (
        <div className="center-pane"><div className="spinner" aria-label="Načítavam" /></div>
      ) : saved.length === 0 ? (
        <p className="empty">Zatiaľ bez položiek. Napíšte prvú do poľa vyššie a stlačte Enter.</p>
      ) : (
        <>
          <div className="check-bar">
            <div className="check-progress">
              <span role="status">{progressText(saved)}</span>
              <progress max={saved.length} value={checked.length} aria-hidden />
            </div>
            <button type="button" className="outline" disabled={checked.length === 0} onClick={clear}>Vyčistiť zaškrtnutia</button>
          </div>
          <ul className="tasks">
            {items.map((t, i) => (
              <li key={t.id} className={`task check-item${t.done ? ' checked' : ''}${drag?.id === t.id ? ' dragging' : ''}`} draggable
                onDragStart={(e) => {
                  e.dataTransfer.effectAllowed = 'move';
                  e.dataTransfer.setData('text/plain', t.id);
                  setDrag({ id: t.id, items: saved });
                }}
                onDragOver={(e) => {
                  if (!drag) return;
                  e.preventDefault();
                  if (drag.id === t.id) return;
                  const from = drag.items.findIndex((x) => x.id === drag.id);
                  const to = drag.items.findIndex((x) => x.id === t.id);
                  if (from < 0 || to < 0) return;
                  const next = [...drag.items];
                  next.splice(to, 0, ...next.splice(from, 1));
                  setDrag({ ...drag, items: next });
                }}
                onDrop={(e) => e.preventDefault()}
                onDragEnd={() => { if (drag) Repo.reorderTasks(space.id, drag.items); setDrag(null); }}>
                <label className="check-label">
                  <input type="checkbox" className="check" checked={t.done} onChange={() => Repo.setDone(t, !t.done)} />
                  <span className="task-title">{t.title}</span>
                </label>
                <span className="check-tools">
                  <IconButton icon="up" label={`Posunúť hore: ${t.title}`} disabled={i === 0} onClick={() => move(i, i - 1)} />
                  <IconButton icon="down" label={`Posunúť dole: ${t.title}`} disabled={i === items.length - 1} onClick={() => move(i, i + 1)} />
                  <Menu items={[
                    { label: 'Upraviť', onClick: () => setEditing(t) },
                    { label: 'Zmazať', onClick: () => remove(t, i), danger: true },
                  ]} />
                </span>
              </li>
            ))}
          </ul>
        </>
      )}

      {editing && (
        <TextInputDialog title="Upraviť položku" initial={editing.title} confirm="Uložiť" maxLength={500} onClose={() => setEditing(null)}
          onConfirm={(v) => { Repo.renameChecklistItem(editing, v); setEditing(null); }} />
      )}
      {dialog === 'copy' && (
        <TextInputDialog title="Názov kópie" initial={`${space.name.slice(0, 91)} – kópia`} confirm="Vytvoriť" onClose={() => setDialog(null)}
          onConfirm={(v) => {
            setDialog(null);
            navigate(`/check/${Repo.copyChecklist(v, firstFreeColor((ctx.checklists ?? []).map((l) => l.color)), saved)}`);
            ctx.toast({ text: 'Kópia je vytvorená, nič v nej nie je zaškrtnuté.' });
          }} />
      )}
      {dialog === 'rename' && (
        <TextInputDialog title="Premenovať checklist" initial={space.name} confirm="Uložiť" onClose={() => setDialog(null)}
          onConfirm={(v) => { Repo.renameSpace(space.id, v); setDialog(null); }} />
      )}
      {dialog === 'color' && <ColorDialog space={space} onClose={() => setDialog(null)} />}
      {dialog === 'delete' && (
        <ConfirmDialog title={`Zmazať „${space.name}“?`}
          text="Zmaže sa celý checklist aj s položkami, pre všetkých členov. Nedá sa to vrátiť." confirm="Zmazať"
          onClose={() => setDialog(null)}
          onConfirm={() => { setDialog(null); navigate('/check'); Repo.deleteSpace(space.id).catch(console.error); }} />
      )}
      {dialog === 'leave' && (
        <ConfirmDialog title={`Opustiť „${space.name}“?`}
          text="Checklist zmizne z vášho zoznamu. Späť sa dostanete len cez novú pozvánku." confirm="Opustiť"
          onClose={() => setDialog(null)}
          onConfirm={() => { setDialog(null); navigate('/check'); Repo.leaveSpace(space.id).catch(console.error); }} />
      )}
    </div>
  );
}

function NewChecklistDialog({ usedColors, onClose, onCreate }: {
  usedColors: number[]; onClose: () => void; onCreate: (name: string, color: number) => void;
}) {
  const [name, setName] = useState('');
  const [color, setColor] = useState(() => firstFreeColor(usedColors));
  return (
    <Modal title="Nový checklist" onClose={onClose} actions={<>
      <button type="button" className="text" onClick={onClose}>Zrušiť</button>
      <button type="submit" form="new-checklist" className="primary" disabled={!name.trim()}>Vytvoriť</button>
    </>}>
      <form id="new-checklist" className="stack" onSubmit={(e) => { e.preventDefault(); if (name.trim()) onCreate(name, color); }}>
        <div>
          <label className="label" htmlFor="nc-name">Názov</label>
          <input id="nc-name" className="field" value={name} maxLength={100} placeholder="napr. Dovolenka pri mori" autoFocus
            onChange={(e) => setName(e.target.value)} />
        </div>
        <ColorPicker value={color} onChange={setColor} />
      </form>
    </Modal>
  );
}
