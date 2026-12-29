// Recently opened files, for the start screen. Only files the app can actually open again are
// remembered: a File System Access handle (Chrome/Edge) or an Android document with a lasting
// permission. An uploaded copy or an "Open with" file (temporary grant) is not.

export const RECENT_CAP = 8;

/** Chromium's file handle, as far as reopening needs it. */
export interface RecentHandle {
  name: string;
  kind?: string;
  getFile(): Promise<File>;
  isSameEntry?(other: RecentHandle): Promise<boolean>;
  queryPermission?(o: { mode: "read" | "readwrite" }): Promise<PermissionState>;
  requestPermission?(o: { mode: "read" | "readwrite" }): Promise<PermissionState>;
}

/** Where the reader left a file: the editor that saved it, its own position data, and the
    file's fingerprint then (a changed file is not restored). */
export interface StoredPosition {
  editor: string;
  at: Record<string, unknown>;
  fp: string;
  savedAt: number;
}

export type RecentEntry =
  | { id: string; name: string; openedAt: number; kind: "handle"; handle: RecentHandle; position?: StoredPosition }
  | { id: string; name: string; openedAt: number; kind: "android"; uri: string; key?: string; position?: StoredPosition };

/**
 * Put `entry` first, dropping any older entry for the same file, and keep at most `cap`.
 * `same` decides identity; Android entries match by URI, handles by the caller's check.
 */
export function mergeRecent(list: RecentEntry[], entry: RecentEntry, same: (a: RecentEntry) => boolean, cap = RECENT_CAP): RecentEntry[] {
  return [entry, ...list.filter((e) => !same(e))].sort((a, b) => b.openedAt - a.openedAt).slice(0, cap);
}

// SR Viewer: recent files and their reading positions are never stored. The functions keep
// upstream's signatures, so every caller works unchanged, but they read and write nothing.

/** Always empty. */
export async function listRecent(): Promise<RecentEntry[]> {
  return [];
}

/** Ids of the entries in `list` that are the same file as `entry`. Handles cannot be compared by value, so each one with the same name is asked. */
export async function sameFileIds(list: RecentEntry[], entry: RecentEntry): Promise<Set<string>> {
  const ids = new Set<string>();
  for (const e of list) {
    if (entry.kind === "android") {
      // By identity, not URI: Android can hand out the same file under two different URIs.
      if (e.kind === "android" && (e.key ?? e.uri) === (entry.key ?? entry.uri)) ids.add(e.id);
    } else if (e.kind === "handle" && e.name === entry.name) {
      try {
        if (await entry.handle.isSameEntry?.(e.handle)) ids.add(e.id);
      } catch {
        /* a handle to a file that no longer exists is not the same file */
      }
    }
  }
  return ids;
}

/** An entry before it has an id: Omit is applied to each kind separately, so their own fields survive. */
export type NewRecent = (RecentEntry extends infer E ? (E extends RecentEntry ? Omit<E, "id" | "openedAt"> : never) : never) & { openedAt?: number };

/** Does nothing. */
export async function rememberRecent(_entry: NewRecent): Promise<void> {}

/** Always undefined. */
export async function recentPosition(_entry: NewRecent): Promise<StoredPosition | undefined> {
  return undefined;
}

/** Does nothing. */
export async function saveRecentPosition(_entry: NewRecent, _position: StoredPosition): Promise<void> {}

export async function forgetRecent(_id: string): Promise<RecentEntry | undefined> {
  return undefined;
}

export async function getRecent(_id: string): Promise<RecentEntry | undefined> {
  return undefined;
}
