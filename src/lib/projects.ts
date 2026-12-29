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
  transcript_engine?: string | null;
  transcript_next_sec?: number | null;
  transcript_duration_sec?: number | null;
  generate_subtitles?: boolean | null;
  generate_clips?: boolean | null;
  auto_job_status?: string | null;
  auto_job_note?: string | null;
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
    "select * from cues where project_id = $1 order by start_sec asc, end_sec asc, sort_order asc",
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
    durationSec: row.duration_sec == null ? null : Math.round(Number(row.duration_sec) * 100) / 100,
    width: row.width,
    height: row.height,
    language: row.language,
    transcriptStatus: row.transcript_status,
    transcriptError: row.transcript_error,
    transcriptEngine: row.transcript_engine ?? null,
    transcriptNextSec: row.transcript_next_sec == null ? 0 : Math.round(Number(row.transcript_next_sec) * 100) / 100,
    transcriptDurationSec: row.transcript_duration_sec == null ? null : Math.round(Number(row.transcript_duration_sec) * 100) / 100,
    generateSubtitles: Boolean(row.generate_subtitles),
    generateClips: Boolean(row.generate_clips),
    autoJobStatus: row.auto_job_status ?? "idle",
    autoJobNote: row.auto_job_note ?? null,
    editorSettings: parseEditorSettings(row.editor_settings),
    overlayKind: row.overlay_kind,
    overlayName: row.overlay_name,
    hasOverlay: Boolean(row.overlay_object_id),
    createdAt: row.created_at,
    updatedAt: row.updated_at,
  };
}

export function publicCue(row: CueRow) {
  const start = Math.round(Number(row.start_sec) * 100) / 100;
  const end = Math.round(Number(row.end_sec) * 100) / 100;
  return {
    id: row.id,
    start,
    end,
    text: row.text,
  };
}

export function publicClip(row: ClipRow) {
  return {
    id: row.id,
    title: row.title,
    start: Math.round(Number(row.start_sec) * 100) / 100,
    end: Math.round(Number(row.end_sec) * 100) / 100,
    burnSubtitles: Boolean(row.burn_subtitles),
    status: row.status,
    error: row.error,
    sizeBytes: row.size_bytes == null ? null : Number(row.size_bytes),
    createdAt: row.created_at,
    exportPartsDone: Number(row.export_parts_done ?? 0),
    exportPartsTotal: Number(row.export_parts_total ?? 0),
  };
}
