import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { App } from './App';
import './styles.css';

const root = document.getElementById('root')!;
if (window.top !== window.self) {
  // Ochrana proti clickjackingu: cudzia stránka nesmie aplikáciu vložiť do rámu. (GitHub Pages nevie poslať hlavičku.)
  root.textContent = 'Priestor sa nedá zobraziť vložený v inej stránke. Otvorte priestor.jurajzachar.sk priamo.';
} else {
  createRoot(root).render(<StrictMode><App /></StrictMode>);
}
