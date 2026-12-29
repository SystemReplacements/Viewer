// The start screen shown in place of an untouched blank document.

export interface BlankStart {
  filename: string | null;
  text: string;
  binary: boolean;
  formatId: string | null;
  recovered: boolean;
  /** The user asked for this blank document; it only looks like the boot state. */
  created: boolean;
}

/** Only a fresh, empty, unnamed plain document gets the welcome; anything the user asked for does not. */
export function welcomeWanted(s: BlankStart): boolean {
  return !s.filename && !s.text && !s.binary && !s.formatId && !s.recovered && !s.created;
}

export interface QuickNew {
  /** Format id for createNew, or null for plain text. */
  id: string | null;
  label: string;
  ext: string;
  /** Tile accent, a CSS colour. */
  tint: string;
}

/** A recently opened file, ready to show. */
export interface RecentView {
  id: string;
  name: string;
  /** Extension badge, e.g. "DOCX". */
  ext: string;
  tint: string;
  /** Already formatted, e.g. "2 hours ago". */
  when: string;
}

export interface WelcomeActions {
  open(): void;
  newDialog(): void;
  create(id: string | null): void;
  dismiss(): void;
  formats(): void;
  openRecent(id: string): void;
  forgetRecent(id: string): void;
}

/** Recent files shown before "Show all"; the list itself holds up to RECENT_CAP. */
export const RECENT_SHOWN = 3;

const svg = (d: string): string =>
  `<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">${d}</svg>`;

const ICON = {
  open: svg('<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>'),
  plus: svg('<path d="M12 5v14M5 12h14"/>'),
  lock: svg('<rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4"/>'),
  more: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" aria-hidden="true"><path d="M5 12h.4M12 12h.4M19 12h.4"/></svg>',
};

const esc = (s: string): string => s.replace(/[&<>"]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[c]!);

/** A page with its type on a coloured label, for recent files and the create tiles. */
function paper(ext: string, tint: string): string {
  const label = esc(ext.slice(0, 4));
  return `<svg class="ot-welcome-paper" viewBox="0 0 38 44" style="color:${esc(tint)}" aria-hidden="true"><path d="M5 4Q5 1 9 1H24L35 12V39Q35 43 31 43H9Q5 43 5 39Z" fill="currentColor" fill-opacity=".12" stroke="currentColor" stroke-opacity=".5"/><path d="M24 1V9Q24 12 27 12H35" fill="currentColor" opacity=".55"/><rect x="1" y="19" width="32" height="16" rx="4" fill="currentColor"/><text x="17" y="30.2" text-anchor="middle" fill="#fff" font-size="${label.length > 3 ? 8 : 9}" font-weight="700" font-family="system-ui,sans-serif">${label}</text></svg>`;
}

const el = <K extends keyof HTMLElementTagNameMap>(tag: K, cls?: string, text?: string): HTMLElementTagNameMap[K] => {
  const e = document.createElement(tag);
  if (cls) e.className = cls;
  if (text != null) e.textContent = text;
  return e;
};

const button = (cls: string, html: string, run: () => void): HTMLButtonElement => {
  const b = el("button", cls);
  b.type = "button";
  b.innerHTML = html;
  b.addEventListener("click", run);
  return b;
};

type Tr = (k: string, vars?: Record<string, string | number>) => string;

interface WelcomeState {
  tr: Tr;
  actions: WelcomeActions;
  expanded: boolean;
  /** Set when a row was removed: the row to move focus to once the list comes back. */
  refocus: number | null;
  recent: RecentView[];
}
const states = new WeakMap<HTMLElement, WelcomeState>();

/** Build the start screen: just "Create new" and "Open file" (SR Viewer keeps no recent files). */
export function renderWelcome(tr: Tr, _quick: QuickNew[], actions: WelcomeActions, opts: { native: boolean; recent?: RecentView[] }): HTMLElement {
  const root = el("section", "ot-welcome sr-welcome");
  root.setAttribute("aria-label", tr("welcome.title"));
  if (opts.native) root.classList.add("native");
  const inner = el("div", "ot-welcome-inner");
  root.appendChild(inner);
  const actionsRow = el("div", "ot-welcome-actions");
  const newBtn = button("ot-welcome-btn primary", `${ICON.plus}<span></span>`, actions.newDialog);
  newBtn.lastElementChild!.textContent = tr("welcome.newDoc");
  const openBtn = button("ot-welcome-btn primary", `${ICON.open}<span></span>`, actions.open);
  openBtn.lastElementChild!.textContent = tr("welcome.openFile");
  actionsRow.append(newBtn, openBtn);
  inner.appendChild(actionsRow);
  states.set(root, { tr, actions, expanded: false, refocus: null, recent: [] });
  return root;
}

/**
 * Fill or refresh the recent files in place. Focus is left where it is, so a list that arrives
 * late never interrupts someone already moving through the screen; only a removal moves it on.
 */
export function setWelcomeRecent(root: HTMLElement, recent: RecentView[]): void {
  const st = states.get(root);
  const slot = root.querySelector<HTMLElement>(".ot-welcome-recent-slot");
  if (!st || !slot) return;
  st.recent = recent;
  const { tr, actions } = st;
  slot.textContent = "";
  if (!recent.length) {
    if (st.refocus !== null) root.querySelector<HTMLElement>(".ot-welcome-btn.primary")?.focus();
    st.refocus = null;
    return;
  }
  if (recent.length <= RECENT_SHOWN) st.expanded = false;
  const sec = el("section", "ot-welcome-section");
  sec.setAttribute("aria-labelledby", "ot-welcome-recent-title");
  const head = el("div", "ot-welcome-section-head");
  const h = el("h2", "ot-welcome-subhead", tr("welcome.recent"));
  h.id = "ot-welcome-recent-title";
  head.appendChild(h);
  const list = el("ul", "ot-welcome-recent");
  list.id = "ot-welcome-recent-list";
  if (recent.length > RECENT_SHOWN) {
    const toggle = button("ot-welcome-link", "", () => {
      st.expanded = !st.expanded;
      setWelcomeRecent(root, st.recent);
      root.querySelector<HTMLElement>(".ot-welcome-recent-toggle")?.focus();
    });
    toggle.classList.add("ot-welcome-recent-toggle");
    toggle.textContent = st.expanded ? tr("welcome.showLess") : tr("welcome.showAll", { n: recent.length });
    toggle.setAttribute("aria-expanded", String(st.expanded));
    toggle.setAttribute("aria-controls", list.id);
    head.appendChild(toggle);
  }
  const shown = st.expanded ? recent : recent.slice(0, RECENT_SHOWN);
  shown.forEach((r, i) => {
    const li = el("li", "ot-welcome-recent-item");
    const open = button("ot-welcome-recent-open", paper(r.ext, r.tint), () => actions.openRecent(r.id));
    const text = el("span", "ot-welcome-recent-text");
    text.append(el("span", "ot-welcome-recent-name", r.name), el("span", "ot-welcome-recent-when", r.when));
    open.appendChild(text);
    const moreBtn = button("ot-welcome-recent-more", ICON.more, () => openRowMenu(moreBtn, tr("welcome.forget"), () => {
      st.refocus = i;
      actions.forgetRecent(r.id);
    }));
    const label = tr("welcome.fileOptions", { name: r.name });
    moreBtn.title = label;
    moreBtn.setAttribute("aria-label", label);
    moreBtn.setAttribute("aria-haspopup", "menu");
    moreBtn.setAttribute("aria-expanded", "false");
    li.append(open, moreBtn);
    list.appendChild(li);
  });
  sec.append(head, list);
  slot.appendChild(sec);
  if (st.refocus !== null) {
    const opens = slot.querySelectorAll<HTMLElement>(".ot-welcome-recent-open");
    opens[Math.min(st.refocus, opens.length - 1)]?.focus();
    st.refocus = null;
  }
}

/** A one-item menu under a row's ⋯ button. It only removes the entry, never the file. */
function openRowMenu(anchor: HTMLButtonElement, label: string, run: () => void): void {
  document.querySelector(".ot-welcome-menu")?.remove();
  const menu = el("div", "ot-welcome-menu");
  menu.setAttribute("role", "menu");
  const item = el("button", "ot-welcome-menu-item", label);
  item.type = "button";
  item.setAttribute("role", "menuitem");
  menu.appendChild(item);
  const r = anchor.getBoundingClientRect();
  menu.style.top = `${r.bottom + 4}px`;
  menu.style.insetInlineEnd = `${Math.max(8, document.documentElement.clientWidth - r.right)}px`;
  if (getComputedStyle(anchor).direction === "rtl") {
    menu.style.insetInlineEnd = "";
    menu.style.left = `${Math.max(8, r.left)}px`;
  }
  anchor.setAttribute("aria-expanded", "true");
  const close = (focusBack: boolean): void => {
    menu.remove();
    anchor.setAttribute("aria-expanded", "false");
    document.removeEventListener("pointerdown", onDown, true);
    document.removeEventListener("keydown", onKey, true);
    if (focusBack) anchor.focus();
  };
  const onDown = (e: PointerEvent): void => {
    if (!menu.contains(e.target as Node)) close(false);
  };
  const onKey = (e: KeyboardEvent): void => {
    if (e.key === "Escape" || e.key === "Tab") {
      if (e.key === "Escape") e.preventDefault();
      close(e.key === "Escape");
    }
  };
  item.addEventListener("click", () => {
    close(false);
    run();
  });
  document.addEventListener("pointerdown", onDown, true);
  document.addEventListener("keydown", onKey, true);
  document.body.appendChild(menu);
  item.focus();
}
