"use client";

import { useEffect, useMemo, useRef, useState } from "react";

type Cue = { id?: string; start: number; end: number; text: string };
type Clip = {
  id: string;
  title: string;
  start: number;
  end: number;
  burnSubtitles: boolean;
  status: string;
  error: string | null;
};
type Project = {
  id: string;
  title: string;
  status: string;
  durationSec: number | null;
  transcriptStatus: string;
  transcriptError: string | null;
  language: string;
};

function fmt(seconds: number) {
  if (!Number.isFinite(seconds)) return "0.0";
  return seconds.toFixed(1);
}

export function EditorClient({ projectId }: { projectId: string }) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const [project, setProject] = useState<Project | null>(null);
  const [cues, setCues] = useState<Cue[]>([]);
  const [clips, setClips] = useState<Clip[]>([]);
  const [time, setTime] = useState(0);
  const [start, setStart] = useState(0);
  const [end, setEnd] = useState(5);
  const [burn, setBurn] = useState(true);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState("");

  async function load() {
    const response = await fetch(`/api/projects/${projectId}`);
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || "No encontré el proyecto.");
    setProject(data.project);
    setCues(data.cues ?? []);
    setClips(data.clips ?? []);
    if (data.project?.durationSec) {
      setEnd((current) => (current === 5 ? Math.min(8, data.project.durationSec) : current));
    }
  }

  useEffect(() => {
    load().catch((err) => setError(err instanceof Error ? err.message : "Error al cargar."));
  }, [projectId]);

  const activeCue = useMemo(
    () => cues.find((cue) => time >= cue.start && time <= cue.end) ?? null,
    [cues, time],
  );

  async function transcribe() {
    setBusy("transcribe");
    setError("");
    setSaved("");
    try {
      const response = await fetch(`/api/projects/${projectId}/transcribe`, { method: "POST" });
      const data = await response.json();
      if (response.ok) {
        setProject(data.project);
        setCues(data.cues ?? []);
        return;
      }
      if (data.fallback === "browser") {
        setSaved("Whisper del servidor no está disponible. Transcribiendo en tu navegador…");
        const { transcribeInBrowser } = await import("../lib/browser-whisper");
        const local = await transcribeInBrowser(
          `/api/projects/${projectId}/media`,
          project?.language || "es",
          (message) => setSaved(message),
        );
        const savedResponse = await fetch(`/api/projects/${projectId}`, {
          method: "PATCH",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ cues: local.cues, title: project?.title }),
        });
        const savedData = await savedResponse.json();
        if (!savedResponse.ok) throw new Error(savedData.error || "No pude guardar la transcripción.");
        setProject(savedData.project);
        setCues(savedData.cues ?? []);
        setSaved("Transcripción lista con Whisper en el navegador.");
        return;
      }
      throw new Error(data.error || "No pude transcribir.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude transcribir.");
    } finally {
      setBusy("");
    }
  }

  async function saveCues(next = cues) {
    setBusy("save");
    setError("");
    try {
      const response = await fetch(`/api/projects/${projectId}`, {
        method: "PATCH",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ cues: next, title: project?.title }),
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "No pude guardar.");
      setCues(data.cues ?? []);
      setProject(data.project);
      setSaved("Subtítulos guardados.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude guardar.");
    } finally {
      setBusy("");
    }
  }

  async function exportClip() {
    setBusy("clip");
    setError("");
    setSaved("");
    try {
      await saveCues();
      const response = await fetch(`/api/projects/${projectId}/clips`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ start, end, burnSubtitles: burn }),
      });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "No pude exportar el clip.");
      setClips(data.clips ?? []);
      setSaved("Clip exportado.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude exportar el clip.");
    } finally {
      setBusy("");
    }
  }

  function updateCue(index: number, patch: Partial<Cue>) {
    setCues((current) => current.map((cue, i) => (i === index ? { ...cue, ...patch } : cue)));
    setSaved("");
  }

  if (!project) {
    return (
      <main className="shell">
        <p className="muted">{error || "Cargando proyecto…"}</p>
      </main>
    );
  }

  return (
    <main className="shell">
      <div className="topbar">
        <div className="brand">
          <p><a href="/">← Tus proyectos</a></p>
          <h1>{project.title}</h1>
          <p>Revisa el habla, corrige los subtítulos y marca el tramo que quieres exportar.</p>
        </div>
        <div className="row">
          <a className="btn ghost" href={`/api/projects/${projectId}/srt`}>Descargar SRT</a>
          <button className="btn" disabled={busy !== ""} onClick={() => void transcribe()}>
            {busy === "transcribe" ? "Transcribiendo…" : "Transcribir"}
          </button>
        </div>
      </div>

      {error ? <p className="error">{error}</p> : null}
      {project.transcriptError ? <p className="error">{project.transcriptError}</p> : null}
      {saved ? <p className="ok">{saved}</p> : null}

      <div className="editor">
        <section className="card">
          <video
            ref={videoRef}
            src={`/api/projects/${projectId}/media`}
            controls
            onTimeUpdate={(e) => setTime(e.currentTarget.currentTime)}
          />
          <div className="caption-preview">{activeCue?.text || "Los subtítulos aparecen aquí mientras reproduces."}</div>
          <div className="timeline">
            <input
              type="range"
              min={0}
              max={project.durationSec || 0}
              step={0.1}
              value={time}
              onChange={(e) => {
                const next = Number(e.target.value);
                setTime(next);
                if (videoRef.current) videoRef.current.currentTime = next;
              }}
            />
            <div className="row" style={{ justifyContent: "space-between" }}>
              <span className="muted">{fmt(time)} s</span>
              <span className="muted">Duración {fmt(project.durationSec || 0)} s</span>
            </div>
          </div>

          <div className="card" style={{ marginTop: 16, boxShadow: "none" }}>
            <h2>Clip</h2>
            <div className="row">
              <button className="btn secondary" onClick={() => setStart(Number(time.toFixed(2)))}>Marcar inicio</button>
              <button className="btn secondary" onClick={() => setEnd(Number(time.toFixed(2)))}>Marcar fin</button>
            </div>
            <div className="row">
              <label className="field" style={{ flex: 1 }}>
                Inicio (s)
                <input type="number" step="0.1" value={start} onChange={(e) => setStart(Number(e.target.value))} />
              </label>
              <label className="field" style={{ flex: 1 }}>
                Fin (s)
                <input type="number" step="0.1" value={end} onChange={(e) => setEnd(Number(e.target.value))} />
              </label>
            </div>
            <label className="row">
              <input type="checkbox" checked={burn} onChange={(e) => setBurn(e.target.checked)} />
              Quemar subtítulos en el clip
            </label>
            <div className="row" style={{ marginTop: 12 }}>
              <button className="btn" disabled={busy !== ""} onClick={() => void exportClip()}>
                {busy === "clip" ? "Exportando…" : "Exportar clip"}
              </button>
            </div>
            <div style={{ marginTop: 16 }}>
              {clips.length === 0 ? <p className="muted">Todavía no exportaste clips.</p> : null}
              {clips.map((clip) => (
                <div className="clip-item" key={clip.id}>
                  <div>
                    <strong>{clip.title}</strong>
                    <div className="muted">
                      {fmt(clip.start)}–{fmt(clip.end)} s {clip.burnSubtitles ? "· con subtítulos" : ""} · {clip.status}
                    </div>
                    {clip.error ? <div className="error">{clip.error}</div> : null}
                  </div>
                  {clip.status === "ready" ? (
                    <a className="btn secondary" href={`/api/clips/${clip.id}/media?download=1`}>Descargar</a>
                  ) : null}
                </div>
              ))}
            </div>
          </div>
        </section>

        <section className="card">
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h2>Subtítulos</h2>
            <button
              className="btn ghost"
              onClick={() =>
                setCues((current) => [
                  ...current,
                  { start: Number(time.toFixed(2)), end: Number((time + 2).toFixed(2)), text: "Nuevo subtítulo" },
                ])
              }
            >
              Agregar
            </button>
          </div>
          <p className="note">Puedes corregir el texto y los tiempos. Pulsa Guardar para que queden al recargar.</p>
          <div className="cue-list">
            {cues.length === 0 ? <p className="muted">Transcribe el video o agrega subtítulos a mano.</p> : null}
            {cues.map((cue, index) => (
              <div className={`cue ${activeCue === cue ? "active" : ""}`} key={cue.id ?? index}>
                <div className="times">
                  <input
                    type="number"
                    step="0.1"
                    value={cue.start}
                    onChange={(e) => updateCue(index, { start: Number(e.target.value) })}
                  />
                  <input
                    type="number"
                    step="0.1"
                    value={cue.end}
                    onChange={(e) => updateCue(index, { end: Number(e.target.value) })}
                  />
                  <button
                    className="btn ghost"
                    onClick={() => {
                      if (videoRef.current) videoRef.current.currentTime = cue.start;
                    }}
                  >
                    Ir
                  </button>
                </div>
                <textarea value={cue.text} onChange={(e) => updateCue(index, { text: e.target.value })} />
                <button
                  className="btn danger"
                  style={{ marginTop: 8 }}
                  onClick={() => setCues((current) => current.filter((_, i) => i !== index))}
                >
                  Quitar
                </button>
              </div>
            ))}
          </div>
          <div className="row" style={{ marginTop: 12 }}>
            <button className="btn" disabled={busy !== ""} onClick={() => void saveCues()}>
              {busy === "save" ? "Guardando…" : "Guardar subtítulos"}
            </button>
          </div>
        </section>
      </div>
    </main>
  );
}
