"use client";

import { useEffect, useMemo, useRef, useState } from "react";
import {
  DEFAULT_EDITOR_SETTINGS,
  SUBTITLE_FONTS,
  fontById,
  parseEditorSettings,
  type EditorSettings,
} from "../lib/editor-settings";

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
  width: number | null;
  height: number | null;
  transcriptStatus: string;
  transcriptError: string | null;
  language: string;
  editorSettings: EditorSettings;
  overlayKind: string | null;
  overlayName: string | null;
  hasOverlay: boolean;
};

const CHUNK = 1024 * 1024;
const CANVAS_PRESETS = [
  { id: "original", label: "Original", width: 0, height: 0 },
  { id: "hd", label: "1280 × 720", width: 1280, height: 720 },
  { id: "fullhd", label: "1920 × 1080", width: 1920, height: 1080 },
  { id: "square", label: "1080 × 1080", width: 1080, height: 1080 },
  { id: "vertical", label: "1080 × 1920", width: 1080, height: 1920 },
];

function fmt(seconds: number) {
  if (!Number.isFinite(seconds)) return "0.0";
  return seconds.toFixed(1);
}

function pct(value: number) {
  return `${Math.round(value * 100)}%`;
}

export function EditorClient({ projectId }: { projectId: string }) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const overlayVideoRef = useRef<HTMLVideoElement | null>(null);
  const [project, setProject] = useState<Project | null>(null);
  const [cues, setCues] = useState<Cue[]>([]);
  const [clips, setClips] = useState<Clip[]>([]);
  const [settings, setSettings] = useState<EditorSettings>(DEFAULT_EDITOR_SETTINGS);
  const [time, setTime] = useState(0);
  const [start, setStart] = useState(0);
  const [end, setEnd] = useState(5);
  const [burn, setBurn] = useState(true);
  const [playing, setPlaying] = useState(false);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState("");
  const [sourceSize, setSourceSize] = useState({ width: 1280, height: 720 });
  const [overlayStamp, setOverlayStamp] = useState(0);

  async function load() {
    const response = await fetch(`/api/projects/${projectId}`);
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || "No encontré el proyecto.");
    setProject(data.project);
    setCues(data.cues ?? []);
    setClips(data.clips ?? []);
    setSettings(parseEditorSettings(data.project?.editorSettings));
    if (data.project?.width && data.project?.height) {
      setSourceSize({ width: data.project.width, height: data.project.height });
    }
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
  const font = fontById(settings.subtitleFont);
  const cropWidthPx = sourceSize.width * settings.cropW;
  const cropHeightPx = sourceSize.height * settings.cropH;
  const canvasWidth = settings.canvasWidth || cropWidthPx;
  const canvasHeight = settings.canvasHeight || cropHeightPx;
  const fit = Math.min(canvasWidth / cropWidthPx, canvasHeight / cropHeightPx);
  const videoBox = {
    width: ((cropWidthPx * fit) / canvasWidth) * 100,
    height: ((cropHeightPx * fit) / canvasHeight) * 100,
    left: ((canvasWidth - cropWidthPx * fit) / 2 / canvasWidth) * 100,
    top: ((canvasHeight - cropHeightPx * fit) / 2 / canvasHeight) * 100,
  };

  function patchSettings(patch: Partial<EditorSettings>) {
    setSettings((current) => parseEditorSettings({ ...current, ...patch }));
    setSaved("");
  }

  async function persist(nextCues = cues, nextSettings = settings) {
    const response = await fetch(`/api/projects/${projectId}`, {
      method: "PATCH",
      headers: { "content-type": "application/json" },
      body: JSON.stringify({ cues: nextCues, title: project?.title, editorSettings: nextSettings }),
    });
    const data = await response.json();
    if (!response.ok) throw new Error(data.error || "No pude guardar.");
    setCues(data.cues ?? []);
    setProject(data.project);
    setSettings(parseEditorSettings(data.project?.editorSettings));
    return data;
  }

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
        await persist(local.cues, settings);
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
      await persist(next, settings);
      setSaved("Cambios guardados.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude guardar.");
    } finally {
      setBusy("");
    }
  }

  async function saveCanvas() {
    setBusy("canvas");
    setError("");
    try {
      await persist(cues, settings);
      setSaved("Lienzo guardado.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude guardar el lienzo.");
    } finally {
      setBusy("");
    }
  }

  async function uploadOverlay(file: File) {
    setBusy("overlay");
    setError("");
    setSaved("");
    try {
      const created = await fetch(`/api/projects/${projectId}/overlay`, {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({ fileName: file.name, mime: file.type, sizeBytes: file.size }),
      });
      const createdData = await created.json();
      if (!created.ok) throw new Error(createdData.error || "No pude subir el archivo del lienzo.");
      let offset = 0;
      while (offset < file.size) {
        const chunk = file.slice(offset, offset + CHUNK);
        const put = await fetch(`/api/projects/${projectId}/overlay`, {
          method: "PUT",
          body: chunk,
        });
        const putData = await put.json();
        if (!put.ok) throw new Error(putData.error || "Falló la subida del lienzo.");
        offset += chunk.size;
      }
      const fresh = await fetch(`/api/projects/${projectId}`);
      const freshData = await fresh.json();
      if (!fresh.ok) throw new Error(freshData.error || "No pude actualizar el lienzo.");
      setProject(freshData.project);
      setClips(freshData.clips ?? []);
      setOverlayStamp(Date.now());
      setSaved("Archivo incrustado en el lienzo.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude incrustar el archivo.");
    } finally {
      setBusy("");
    }
  }

  async function clearOverlay() {
    setBusy("overlay");
    setError("");
    try {
      const response = await fetch(`/api/projects/${projectId}/overlay`, { method: "DELETE" });
      const data = await response.json();
      if (!response.ok) throw new Error(data.error || "No pude quitar el archivo.");
      setProject(data.project);
      setSaved("Quité el archivo del lienzo.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude quitar el archivo.");
    } finally {
      setBusy("");
    }
  }

  async function exportClip() {
    setBusy("clip");
    setError("");
    setSaved("");
    try {
      await persist(cues, settings);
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

  async function togglePlay() {
    const video = videoRef.current;
    if (!video) return;
    if (video.paused) {
      await video.play();
      setPlaying(true);
      if (overlayVideoRef.current) void overlayVideoRef.current.play();
    } else {
      video.pause();
      overlayVideoRef.current?.pause();
      setPlaying(false);
    }
  }

  if (!project) {
    return (
      <main className="shell">
        <p className="muted">{error || "Cargando proyecto…"}</p>
      </main>
    );
  }

  const overlayUrl = project.hasOverlay ? `/api/projects/${projectId}/overlay?v=${overlayStamp}` : "";

  return (
    <main className="shell">
      <div className="topbar">
        <div className="brand">
          <p><a href="/">← Tus proyectos</a></p>
          <h1>{project.title}</h1>
          <p>Revisa el habla, corrige los subtítulos y arma el lienzo antes de exportar.</p>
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
          <div
            className="stage"
            style={{
              aspectRatio: `${canvasWidth} / ${canvasHeight}`,
              background: settings.background,
              width: `min(100%, calc(62vh * ${canvasWidth} / ${canvasHeight}))`,
            }}
          >
            <div
              className="stage-video"
              style={{
                left: `${videoBox.left}%`,
                top: `${videoBox.top}%`,
                width: `${videoBox.width}%`,
                height: `${videoBox.height}%`,
              }}
            >
              <video
                ref={videoRef}
                src={`/api/projects/${projectId}/media`}
                playsInline
                onLoadedMetadata={(e) => {
                  const video = e.currentTarget;
                  if (video.videoWidth && video.videoHeight) {
                    setSourceSize({ width: video.videoWidth, height: video.videoHeight });
                  }
                }}
                onTimeUpdate={(e) => setTime(e.currentTarget.currentTime)}
                onPlay={() => setPlaying(true)}
                onPause={() => setPlaying(false)}
                style={{
                  width: `${100 / settings.cropW}%`,
                  height: `${100 / settings.cropH}%`,
                  left: `${-(settings.cropX / settings.cropW) * 100}%`,
                  top: `${-(settings.cropY / settings.cropH) * 100}%`,
                }}
              />
            </div>
            {project.hasOverlay && project.overlayKind === "image" ? (
              <img
                className="stage-overlay"
                src={overlayUrl}
                alt={project.overlayName || "Imagen del lienzo"}
                style={{
                  left: `${settings.overlayX * 100}%`,
                  top: `${settings.overlayY * 100}%`,
                  width: `${settings.overlayW * 100}%`,
                }}
              />
            ) : null}
            {project.hasOverlay && project.overlayKind === "video" ? (
              <video
                ref={overlayVideoRef}
                className="stage-overlay"
                src={overlayUrl}
                muted
                loop
                playsInline
                style={{
                  left: `${settings.overlayX * 100}%`,
                  top: `${settings.overlayY * 100}%`,
                  width: `${settings.overlayW * 100}%`,
                }}
              />
            ) : null}
            {activeCue ? (
              <div
                className="stage-caption"
                style={{ fontFamily: `"${font.family}", sans-serif`, fontSize: `${settings.subtitleSize}px` }}
              >
                {activeCue.text}
              </div>
            ) : null}
          </div>
          <div className="row" style={{ marginTop: 12 }}>
            <button className="btn secondary" onClick={() => void togglePlay()}>
              {playing ? "Pausar" : "Reproducir"}
            </button>
            <span className="muted">Los subtítulos se ven sobre el video mientras reproduces.</span>
          </div>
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
            <h2>Lienzo</h2>
            <p className="note">Recorta el video, cambia el tamaño de salida e incrusta una imagen o un video.</p>
            <label className="field">
              Tamaño de salida
              <select
                value={`${settings.canvasWidth}x${settings.canvasHeight}`}
                onChange={(e) => {
                  const preset = CANVAS_PRESETS.find((item) => `${item.width}x${item.height}` === e.target.value);
                  if (preset) patchSettings({ canvasWidth: preset.width, canvasHeight: preset.height });
                }}
              >
                {CANVAS_PRESETS.map((preset) => (
                  <option key={preset.id} value={`${preset.width}x${preset.height}`}>{preset.label}</option>
                ))}
              </select>
            </label>
            <label className="field">
              Recorte horizontal {pct(settings.cropW)}
              <input
                type="range"
                min={10}
                max={100}
                value={Math.round(settings.cropW * 100)}
                onChange={(e) => {
                  const cropW = Number(e.target.value) / 100;
                  patchSettings({ cropW, cropX: Math.min(settings.cropX, 1 - cropW) });
                }}
              />
            </label>
            <label className="field">
              Recorte vertical {pct(settings.cropH)}
              <input
                type="range"
                min={10}
                max={100}
                value={Math.round(settings.cropH * 100)}
                onChange={(e) => {
                  const cropH = Number(e.target.value) / 100;
                  patchSettings({ cropH, cropY: Math.min(settings.cropY, 1 - cropH) });
                }}
              />
            </label>
            <label className="field">
              Posición horizontal del recorte {pct(settings.cropX)}
              <input
                type="range"
                min={0}
                max={Math.round((1 - settings.cropW) * 100)}
                value={Math.round(settings.cropX * 100)}
                onChange={(e) => patchSettings({ cropX: Number(e.target.value) / 100 })}
              />
            </label>
            <label className="field">
              Posición vertical del recorte {pct(settings.cropY)}
              <input
                type="range"
                min={0}
                max={Math.round((1 - settings.cropH) * 100)}
                value={Math.round(settings.cropY * 100)}
                onChange={(e) => patchSettings({ cropY: Number(e.target.value) / 100 })}
              />
            </label>
            <label className="field">
              Incrustar imagen o video
              <input
                type="file"
                accept="image/png,image/jpeg,image/webp,video/mp4,video/webm,video/quicktime"
                onChange={(e) => {
                  const file = e.target.files?.[0];
                  if (file) void uploadOverlay(file);
                  e.currentTarget.value = "";
                }}
              />
            </label>
            {project.hasOverlay ? (
              <>
                <p className="muted">Incrustado: {project.overlayName}</p>
                <label className="field">
                  Ancho del archivo incrustado {pct(settings.overlayW)}
                  <input
                    type="range"
                    min={8}
                    max={80}
                    value={Math.round(settings.overlayW * 100)}
                    onChange={(e) => patchSettings({ overlayW: Number(e.target.value) / 100 })}
                  />
                </label>
                <label className="field">
                  Posición horizontal {pct(settings.overlayX)}
                  <input
                    type="range"
                    min={0}
                    max={90}
                    value={Math.round(settings.overlayX * 100)}
                    onChange={(e) => patchSettings({ overlayX: Number(e.target.value) / 100 })}
                  />
                </label>
                <label className="field">
                  Posición vertical {pct(settings.overlayY)}
                  <input
                    type="range"
                    min={0}
                    max={90}
                    value={Math.round(settings.overlayY * 100)}
                    onChange={(e) => patchSettings({ overlayY: Number(e.target.value) / 100 })}
                  />
                </label>
                <button className="btn ghost" disabled={busy !== ""} onClick={() => void clearOverlay()}>
                  Quitar del lienzo
                </button>
              </>
            ) : null}
            <div className="row" style={{ marginTop: 12 }}>
              <button className="btn" disabled={busy !== ""} onClick={() => void saveCanvas()}>
                {busy === "canvas" ? "Guardando…" : "Guardar lienzo"}
              </button>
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
          <label className="field">
            Fuente
            <select
              value={settings.subtitleFont}
              onChange={(e) => patchSettings({ subtitleFont: e.target.value as EditorSettings["subtitleFont"] })}
            >
              {SUBTITLE_FONTS.map((item) => (
                <option key={item.id} value={item.id}>{item.label}</option>
              ))}
            </select>
          </label>
          <label className="field">
            Tamaño de la fuente {settings.subtitleSize}px
            <input
              type="range"
              min={14}
              max={72}
              value={settings.subtitleSize}
              onChange={(e) => patchSettings({ subtitleSize: Number(e.target.value) })}
            />
          </label>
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
                      setTime(cue.start);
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
