import type { StoredPosition } from "./recent-files";

// Reading positions by file fingerprint, for files the recent list does not hold: one opened
// from another app without lasting access (Gmail, Downloads), or pushed out of the list.
// Only the fingerprint and the position are kept, on this device.

export const LOOSE_CAP = 200;

// SR Viewer: reading positions are never kept. Same signatures as upstream, so callers are unchanged.
type Store = Pick<Storage, "getItem" | "setItem">;

/** Always undefined: no position is ever stored. */
export function loosePosition(_fp: string, _store: Store | null = null): StoredPosition | undefined {
  return undefined;
}

/** Does nothing: no position is ever stored. */
export function saveLoosePosition(_pos: StoredPosition, _store: Store | null = null, _cap = LOOSE_CAP): void {}

/** Of two stored positions for the same content, the one saved last. */
export function newerPosition(a: StoredPosition | undefined, b: StoredPosition | undefined): StoredPosition | undefined {
  if (!a) return b;
  if (!b) return a;
  return b.savedAt > a.savedAt ? b : a;
}
