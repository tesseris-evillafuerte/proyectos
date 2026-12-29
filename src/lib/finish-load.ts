import { readApiJson } from "./read-api";

export type LoadProject = {
  id: string;
  durationSec: number | null;
  transcriptStatus: string;
  transcriptError: string | null;
  transcriptEngine?: string | null;
  transcriptNextSec?: number;
  transcriptDurationSec?: number | null;
  generateSubtitles?: boolean;
  generateClips?: boolean;
  autoJobStatus?: string;
  language: string;
};

export type LoadClip = {
  id: string;
  title: string;
  start: number;
  end: number;
  status: string;
  error: string | null;
  exportPartsDone?: number;
  exportPartsTotal?: number;
};

export type LoadProgress = {
  read: number;
  transcript: number | null;
  transcriptLabel: string;
  clipStatus: string;
};

function transcriptPercent(project: LoadProject) {
  const total = project.transcriptDurationSec ?? project.durationSec ?? 0;
  const next = project.transcriptNextSec ?? 0;
  if (!total) return 0;
  return Math.max(0, Math.min(100, Math.round((next / total) * 100)));
}

async function markJob(projectId: string, status: "done" | "error", note?: string) {
  await fetch(`/api/projects/${projectId}/auto-job`, {
    method: "POST",
    headers: { "content-type": "application/json" },
    body: JSON.stringify({ status, note }),
  }).catch(() => undefined);
}

async function transcribeDuringLoad(
  projectId: string,
  project: LoadProject,
  onProgress: (progress: Partial<LoadProgress>) => void,
) {
  if (project.transcriptStatus !== "running" && project.transcriptStatus !== "ready") {
    const response = await fetch(`/api/projects/${projectId}/transcribe`, { method: "POST" });
    const data = await readApiJson<{ error?: string; fallback?: string; project?: LoadProject }>(
      response,
      "No pude transcribir.",
    );
    if (!response.ok) {
      if (data.fallback === "browser") {
        onProgress({ transcriptLabel: "El servidor no pudo usar Whisper small. Transcribiendo en tu navegador…" });
        const { transcribeInBrowser } = await import("./browser-whisper");
        const local = await transcribeInBrowser(`/api/projects/${projectId}/media`, project.language || "es", (message) =>
          onProgress({ transcriptLabel: message }),
        );
        const saved = await fetch(`/api/projects/${projectId}`, {
          method: "PATCH",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ cues: local.cues, transcriptEngine: local.engine }),
        });
        const savedData = await readApiJson<{ error?: string }>(saved, "No pude guardar los subtítulos.");
        if (!saved.ok) throw new Error(savedData.error || "No pude guardar los subtítulos.");
        onProgress({ transcript: 100, transcriptLabel: "Transcripción lista." });
        return;
      }
      throw new Error(data.error || "No pude transcribir.");
    }
  }

  const started = Date.now();
  while (Date.now() - started < 40 * 60 * 1000) {
    const response = await fetch(`/api/projects/${projectId}/transcribe-step`, { method: "POST" });
    const data = await readApiJson<{
      error?: string;
      fallback?: string;
      retry?: boolean;
      busy?: boolean;
      project: LoadProject;
    }>(response, "No pude seguir transcribiendo.");
    if (!response.ok) {
      if (data.retry) {
        onProgress({ transcriptLabel: "La transcripción tardó más de lo previsto. Voy a reintentar este tramo…" });
        await new Promise((resolve) => setTimeout(resolve, 1200));
        continue;
      }
      if (data.fallback === "browser") {
        onProgress({ transcriptLabel: "El servidor no pudo usar Whisper small. Transcribiendo en tu navegador…" });
        const { transcribeInBrowser } = await import("./browser-whisper");
        const local = await transcribeInBrowser(`/api/projects/${projectId}/media`, project.language || "es", (message) =>
          onProgress({ transcriptLabel: message }),
        );
        const saved = await fetch(`/api/projects/${projectId}`, {
          method: "PATCH",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ cues: local.cues, transcriptEngine: local.engine }),
        });
        const savedData = await readApiJson<{ error?: string }>(saved, "No pude guardar los subtítulos.");
        if (!saved.ok) throw new Error(savedData.error || "No pude guardar los subtítulos.");
        onProgress({ transcript: 100, transcriptLabel: "Transcripción lista." });
        return;
      }
      throw new Error(data.error || "No pude transcribir.");
    }
    const percent = transcriptPercent(data.project);
    onProgress({
      transcript: percent,
      transcriptLabel: `Transcribiendo… ${percent}%`,
    });
    if (data.busy) {
      await new Promise((resolve) => setTimeout(resolve, 800));
      continue;
    }
    if (data.project.transcriptStatus === "ready") {
      onProgress({ transcript: 100, transcriptLabel: "Transcripción lista." });
      return;
    }
    if (data.project.transcriptStatus === "error") {
      throw new Error(data.project.transcriptError || "No pude transcribir.");
    }
  }
  throw new Error("La transcripción está tardando demasiado. Recarga la página para continuar.");
}

async function exportClipDuringLoad(
  clipId: string,
  onProgress: (progress: Partial<LoadProgress>) => void,
  label: string,
) {
  const started = Date.now();
  while (Date.now() - started < 12 * 60 * 1000) {
    const response = await fetch(`/api/clips/${clipId}/export-step`, { method: "POST" });
    const data = await readApiJson<{ error?: string; busy?: boolean; clip?: LoadClip }>(
      response,
      "No pude seguir exportando el clip.",
    );
    if (!response.ok) throw new Error(data.error || "No pude seguir exportando el clip.");
    const clip = data.clip;
    if (clip?.status === "ready") return;
    if (clip?.status === "error") throw new Error(clip.error || "No pude exportar el clip.");
    onProgress({ clipStatus: label });
    if (data.busy) await new Promise((resolve) => setTimeout(resolve, 1200));
  }
  throw new Error("La exportación está tardando demasiado. Recarga la página para continuar.");
}

export async function finishLoadJob(
  projectId: string,
  project: LoadProject,
  onProgress: (progress: Partial<LoadProgress>) => void,
) {
  onProgress({ read: 100 });
  try {
    if (project.generateSubtitles) {
      if (project.transcriptStatus === "ready") {
        onProgress({ transcript: 100, transcriptLabel: "Transcripción lista." });
      } else {
        onProgress({ transcript: transcriptPercent(project), transcriptLabel: "Transcribiendo…" });
        await transcribeDuringLoad(projectId, project, onProgress);
      }
    } else {
      onProgress({ transcript: null, transcriptLabel: "No se pidió" });
    }

    if (project.generateClips) {
      onProgress({ clipStatus: "Partiendo el video en clips por los silencios de la voz…" });
      const response = await fetch(`/api/projects/${projectId}/auto-clips`, { method: "POST" });
      const data = await readApiJson<{ error?: string; clips?: LoadClip[]; note?: string | null }>(
        response,
        "No pude partir el video en clips.",
      );
      if (!response.ok) throw new Error(data.error || "No pude partir el video en clips.");
      const pending = (data.clips ?? []).filter((clip) => clip.status === "running");
      for (const [index, clip] of pending.entries()) {
        const label = `Exportando clip ${index + 1} de ${pending.length}…`;
        onProgress({ clipStatus: label });
        await exportClipDuringLoad(clip.id, onProgress, label);
      }
      const note = data.note
        ? `${data.note} Los clips quedaron guardados en este proyecto.`
        : "Los clips quedaron guardados en este proyecto.";
      await markJob(projectId, "done", note);
      onProgress({ clipStatus: note });
    } else if (project.autoJobStatus === "pending" || project.autoJobStatus === "clips") {
      await markJob(projectId, "done");
    }
  } catch (error) {
    const message = error instanceof Error ? error.message : "No pude terminar la carga.";
    await markJob(projectId, "error", message);
    throw error;
  }
}
