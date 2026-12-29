import { sql } from "./db";
import { parseEditorSettings } from "./editor-settings";
import { isUuid } from "./ids";

export type ProjectRow = {
  id: string;
  owner: string;
  title: string;
  status: string;
  source_name: string | null;
  mime: string | null;
  size_bytes: string | number | null;
  duration_sec: number | null;
  width: number | null;
  height: number | null;
  language: string;
  transcript_status: string;
  transcript_error: string | null;
  source_object_id: string | null;
  editor_settings: string | null;
  overlay_object_id: string | null;
  overlay_kind: string | null;
  overlay_mime: string | null;
  overlay_name: string | null;
  created_at: string;
  updated_at: string;
};

export type CueRow = {
  id: string;
  project_id: string;
  start_sec: number;
  end_sec: number;
  text: string;
  sort_order: number;
};

export type ClipRow = {
  id: string;
  project_id: string;
  owner: string;
  title: string;
  start_sec: number;
  end_sec: number;
  burn_subtitles: boolean;
  status: string;
  error: string | null;
  mime: string | null;
  size_bytes: string | number | null;
  object_id: string | null;
  created_at: string;
  updated_at?: string;
  export_parts_done?: number;
  export_parts_total?: number;
};

export async function getOwnedProject(id: string, owner: string): Promise<ProjectRow | null> {
  if (!isUuid(id)) return null;
  const rows = await sql<ProjectRow>("select * from projects where id = $1 and owner = $2", [id, owner]);
  return rows[0] ?? null;
}

export async function listProjects(owner: string): Promise<ProjectRow[]> {
  return sql<ProjectRow>(
    "select * from projects where owner = $1 order by updated_at desc",
    [owner],
  );
}

export async function listCues(projectId: string): Promise<CueRow[]> {
  return sql<CueRow>(
    "select * from cues where project_id = $1 order by sort_order asc, start_sec asc",
    [projectId],
  );
}

export async function listClips(projectId: string, owner: string): Promise<ClipRow[]> {
  return sql<ClipRow>(
    "select * from clips where project_id = $1 and owner = $2 order by created_at desc",
    [projectId, owner],
  );
}

export async function touchProject(id: string): Promise<void> {
  await sql("update projects set updated_at = now() where id = $1", [id]);
}

export function publicProject(row: ProjectRow) {
  return {
    id: row.id,
    title: row.title,
    status: row.status,
    sourceName: row.source_name,
    mime: row.mime,
    sizeBytes: row.size_bytes == null ? null : Number(row.size_bytes),
    durationSec: row.duration_sec,
    width: row.width,
    height: row.height,
    language: row.language,
    transcriptStatus: row.transcript_status,
    transcriptError: row.transcript_error,
    editorSettings: parseEditorSettings(row.editor_settings),
    overlayKind: row.overlay_kind,
    overlayName: row.overlay_name,
    hasOverlay: Boolean(row.overlay_object_id),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

export function publicCue(row: CueRow) {
  return {
    id: row.id,
    start: Number(row.start_sec),
    end: Number(row.end_sec),
    text: row.text,
  };
}

export function publicClip(row: ClipRow) {
  return {
    id: row.id,
    title: row.title,
    start: Number(row.start_sec),
    end: Number(row.end_sec),
    burnSubtitles: Boolean(row.burn_subtitles),
    status: row.status,
    error: row.error,
    sizeBytes: row.size_bytes == null ? null : Number(row.size_bytes),
    createdAt: row.created_at,
    exportPartsDone: Number(row.export_parts_done ?? 0),
    exportPartsTotal: Number(row.export_parts_total ?? 0),
  };
}
