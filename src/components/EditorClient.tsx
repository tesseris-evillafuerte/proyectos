"use client";

import { useEffect, useMemo, useRef, useState, type PointerEvent as ReactPointerEvent } from "react";
import {
  CANVAS_PRESETS,
  DEFAULT_EDITOR_SETTINGS,
  MAX_VIDEO_SIZE,
  MIN_CROP_SIZE,
  MIN_VIDEO_SIZE,
  SUBTITLE_FONTS,
  fitVideoBox,
  fontById,
  parseEditorSettings,
  presetForCanvas,
  type CanvasPresetId,
  type EditorSettings,
} from "../lib/editor-settings";
import { finishLoadJob } from "../lib/finish-load";
import { readApiJson } from "../lib/read-api";
import { sortCues, uniqueCues } from "../lib/subtitles";
import { LoadBars } from "./LoadBars";

type Cue = { id?: string; start: number; end: number; text: string };
type Clip = {
  id: string;
  title: string;
  start: number;
  end: number;
  burnSubtitles: boolean;
  status: string;
  error: string | null;
  exportPartsDone?: number;
  exportPartsTotal?: number;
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
  transcriptEngine?: string | null;
  transcriptNextSec?: number;
  transcriptDurationSec?: number | null;
  generateSubtitles?: boolean;
  generateClips?: boolean;
  autoJobStatus?: string;
  autoJobNote?: string | null;
  language: string;
  editorSettings: EditorSettings;
  overlayKind: string | null;
  overlayName: string | null;
  hasOverlay: boolean;
};

type Handle = "move" | "n" | "s" | "e" | "w" | "ne" | "nw" | "se" | "sw";
type DragTarget = "video" | "caption" | "overlay" | "crop";
type DragState = {
  target: DragTarget;
  handle: Handle;
  startX: number;
  startY: number;
  settings: EditorSettings;
};

const CHUNK = 1024 * 1024;
const HANDLES: Handle[] = ["n", "s", "e", "w", "ne", "nw", "se", "sw"];

function fmt(seconds: number) {
  if (!Number.isFinite(seconds)) return "0.0";
  return seconds.toFixed(1);
}

function roundTime(value: number) {
  if (!Number.isFinite(value)) return 0;
  return Math.round(value * 100) / 100;
}

function timeInput(value: number) {
  return roundTime(value).toFixed(2);
}

function normalizeCues(cues: Cue[]) {
  return uniqueCues(cues.map((cue) => ({ ...cue, start: roundTime(cue.start), end: roundTime(cue.end) })));
}

function localCueId() {
  return `local-${Date.now()}-${Math.random().toString(16).slice(2)}`;
}

function parseTimeDraft(raw: string) {
  const normalized = raw.trim().replace(",", ".");
  if (!normalized || normalized === "." || normalized === "-") return null;
  const value = Number(normalized);
  return Number.isFinite(value) ? value : null;
}

function ClipDownload({ clipId, title }: { clipId: string; title: string }) {
  return (
    <a
      className="clip-download"
      href={`/api/clips/${clipId}/media?download=1`}
      aria-label={`Descargar ${title}`}
      title="Descargar"
    >
      <svg viewBox="0 0 24 24" aria-hidden="true">
        <path
          fill="currentColor"
          d="M11 3h2v10.2l3.6-3.6 1.4 1.4-6 6-6-6 1.4-1.4L11 13.2V3zm-6 16h14v2H5v-2z"
        />
      </svg>
    </a>
  );
}

function CueText({
  value,
  onChange,
  onFocus,
}: {
  value: string;
  onChange: (next: string) => void;
  onFocus: () => void;
}) {
  const ref = useRef<HTMLTextAreaElement | null>(null);
  useEffect(() => {
    const node = ref.current;
    if (!node) return;
    node.style.height = "34px";
    node.style.height = `${Math.min(120, Math.max(34, node.scrollHeight))}px`;
  }, [value]);
  return (
    <textarea
      ref={ref}
      className="cue-text"
      rows={1}
      aria-label="Texto del subtítulo"
      value={value}
      onChange={(e) => onChange(e.target.value)}
      onFocus={onFocus}
    />
  );
}

function TimeField({
  value,
  label,
  className,
  onCommit,
}: {
  value: number;
  label: string;
  className?: string;
  onCommit: (next: number) => void;
}) {
  const [draft, setDraft] = useState(timeInput(value));
  const [focused, setFocused] = useState(false);

  useEffect(() => {
    if (!focused) setDraft(timeInput(value));
  }, [value, focused]);

  return (
    <input
      className={className}
      type="text"
      inputMode="decimal"
      aria-label={label}
      value={focused ? draft : timeInput(value)}
      onFocus={() => {
        setFocused(true);
        setDraft(timeInput(value));
      }}
      onChange={(e) => setDraft(e.target.value)}
      onBlur={() => {
        const parsed = parseTimeDraft(draft);
        setFocused(false);
        if (parsed == null) {
          setDraft(timeInput(value));
          return;
        }
        const next = roundTime(parsed);
        setDraft(timeInput(next));
        onCommit(next);
      }}
      onKeyDown={(e) => {
        if (e.key !== "Enter") return;
        e.preventDefault();
        e.currentTarget.blur();
      }}
    />
  );
}

function engineLabel(engine: string | null | undefined) {
  if (!engine) return "";
  if (engine.includes("small") && engine.includes("navegador")) return "Whisper small en el navegador";
  if (engine.includes("base") && engine.includes("navegador")) return "Whisper base en el navegador";
  if (engine.includes("medium")) return "Whisper medium en el servidor";
  if (engine.includes("small")) return "Whisper small en el servidor";
  if (engine.includes("base")) return "Whisper base en el servidor";
  return engine;
}

function clipFileName(title: string) {
  return `${title.replace(/[^\w\-]+/g, "_") || "clip"}.mp4`;
}

function clipLocationText(title: string) {
  const fileName = clipFileName(title);
  return `Guardado en este proyecto. No se crea al lado del video original. Descargar guarda ${fileName} en la carpeta de descargas del navegador.`;
}

function clamp(value: number, min: number, max: number) {
  return Math.min(max, Math.max(min, value));
}

function clampMove(pos: number, size: number) {
  const visible = 0.08;
  return clamp(pos, visible - size, 1 - visible);
}

function resizeVideoKeepingAspect(
  box: { x: number; y: number; w: number; h: number },
  handle: Handle,
  dx: number,
  dy: number,
  canvasW: number,
  canvasH: number,
) {
  const pixelAspect = (box.w * canvasW) / Math.max(0.0001, box.h * canvasH);
  const fromWest = handle.includes("w");
  const fromNorth = handle.includes("n");
  const nextW = fromWest ? box.w - dx : box.w + dx;
  const nextH = fromNorth ? box.h - dy : box.h + dy;
  const dwPx = Math.abs((nextW - box.w) * canvasW);
  const dhPx = Math.abs((nextH - box.h) * canvasH);
  let w = box.w;
  let h = box.h;
  if (dwPx >= dhPx) {
    w = clamp(nextW, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
    h = clamp((w * canvasW) / pixelAspect / canvasH, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
    w = clamp((h * canvasH * pixelAspect) / canvasW, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
  } else {
    h = clamp(nextH, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
    w = clamp((h * canvasH * pixelAspect) / canvasW, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
    h = clamp((w * canvasW) / pixelAspect / canvasH, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
  }
  const x = fromWest ? box.x + box.w - w : box.x;
  const y = fromNorth ? box.y + box.h - h : box.y;
  return { x, y, w, h };
}

function fontFromBox(boxH: number, canvasH: number) {
  return Math.round(clamp((boxH * canvasH) / 4.6, 14, 72));
}

export function EditorClient({ projectId }: { projectId: string }) {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const overlayVideoRef = useRef<HTMLVideoElement | null>(null);
  const stageRef = useRef<HTMLDivElement | null>(null);
  const clipListRef = useRef<HTMLDivElement | null>(null);
  const dragRef = useRef<DragState | null>(null);
  const [project, setProject] = useState<Project | null>(null);
  const [cues, setCues] = useState<Cue[]>([]);
  const [clips, setClips] = useState<Clip[]>([]);
  const [settings, setSettings] = useState<EditorSettings>(DEFAULT_EDITOR_SETTINGS);
  const settingsRef = useRef(settings);
  const [time, setTime] = useState(0);
  const [start, setStart] = useState(0);
  const [end, setEnd] = useState(5);
  const [burn, setBurn] = useState(true);
  const [playing, setPlaying] = useState(false);
  const [busy, setBusy] = useState("");
  const [error, setError] = useState("");
  const [saved, setSaved] = useState("");
  const [clipNotice, setClipNotice] = useState("");
  const [clipError, setClipError] = useState("");
  const [sourceSize, setSourceSize] = useState({ width: 1280, height: 720 });
  const [overlayStamp, setOverlayStamp] = useState(0);
  const [stageHeight, setStageHeight] = useState(360);
  const [customWidth, setCustomWidth] = useState(1280);
  const [customHeight, setCustomHeight] = useState(720);
  const [cropMode, setCropMode] = useState(false);
  const [preparing, setPreparing] = useState(true);
  const [loadRead, setLoadRead] = useState(0);
  const [loadTranscript, setLoadTranscript] = useState<number | null>(0);
  const [loadTranscriptLabel, setLoadTranscriptLabel] = useState("Revisando la carga…");
  const [loadClipStatus, setLoadClipStatus] = useState("");
  const [selectedClipId, setSelectedClipId] = useState<string | null>(null);
  const [loadBlocked, setLoadBlocked] = useState(false);
  const autoJobStarted = useRef(false);
  const persistQueue = useRef(Promise.resolve());

  async function load() {
    const response = await fetch(`/api/projects/${projectId}`);
    const data = await readApiJson<{
      error?: string;
      project: Project;
      cues?: Cue[];
      clips?: Clip[];
    }>(response, "No encontré el proyecto.");
    if (!response.ok) throw new Error(data.error || "No encontré el proyecto.");
    setProject(data.project);
    setCues(normalizeCues(data.cues ?? []));
    setClips(data.clips ?? []);
    const loaded = parseEditorSettings(data.project?.editorSettings);
    settingsRef.current = loaded;
    setSettings(loaded);
    setCustomWidth(loaded.canvasWidth || data.project?.width || 1280);
    setCustomHeight(loaded.canvasHeight || data.project?.height || 720);
    if (data.project?.width && data.project?.height) {
      setSourceSize({ width: data.project.width, height: data.project.height });
    }
    if (data.project?.durationSec) {
      setEnd((current) => (current === 5 ? roundTime(Math.min(8, data.project.durationSec ?? 8)) : current));
    }
    return { clips: data.clips ?? [], project: data.project };
  }

  useEffect(() => {
    load()
      .then(async (loaded) => {
        const autoPending =
          loaded.project?.autoJobStatus === "pending" || loaded.project?.autoJobStatus === "clips";
        if (autoPending && loaded.project) {
          if (autoJobStarted.current) return;
          autoJobStarted.current = true;
          setPreparing(true);
          setLoadRead(100);
          setLoadTranscript(loaded.project.generateSubtitles ? 0 : null);
          setLoadTranscriptLabel(loaded.project.generateSubtitles ? "Transcribiendo…" : "No se pidió");
          try {
            await finishLoadJob(projectId, loaded.project, (progress) => {
              if (progress.read != null) setLoadRead(progress.read);
              if (progress.transcript !== undefined) setLoadTranscript(progress.transcript);
              if (progress.transcriptLabel) setLoadTranscriptLabel(progress.transcriptLabel);
              if (progress.clipStatus != null) setLoadClipStatus(progress.clipStatus);
            });
            const fresh = await load();
            const ordered = [...fresh.clips].sort((a, b) => a.start - b.start);
            if (ordered[0]) setSelectedClipId(ordered[0].id);
          } catch (err) {
            setError(err instanceof Error ? err.message : "No pude terminar la carga.");
            setLoadBlocked(true);
          } finally {
            setPreparing(false);
          }
          return;
        }
        const ordered = [...loaded.clips].sort((a, b) => a.start - b.start);
        if (loaded.project?.generateClips && ordered[0]) setSelectedClipId(ordered[0].id);
        setPreparing(false);
        if (loaded.clips.some((clip) => clip.status === "running")) {
          void watchRunningClips();
        }
        if (loaded.project?.transcriptStatus === "running") {
          void transcribe(true);
        }
      })
      .catch((err) => {
        setPreparing(false);
        setError(err instanceof Error ? err.message : "Error al cargar.");
      });
  }, [projectId]);

  useEffect(() => {
    if (!project?.generateClips || !selectedClipId) return;
    const clip = clips.find((item) => item.id === selectedClipId);
    if (!clip) return;
    setStart(roundTime(clip.start));
    setEnd(roundTime(clip.end));
    setTime(clip.start);
    const video = videoRef.current;
    if (video) video.currentTime = clip.start;
  }, [project?.generateClips, selectedClipId]);

  useEffect(() => {
    const stage = stageRef.current;
    if (!stage) return;
    const update = () => setStageHeight(stage.getBoundingClientRect().height || 360);
    update();
    const observer = new ResizeObserver(update);
    observer.observe(stage);
    return () => observer.disconnect();
  }, [project, settings.canvasWidth, settings.canvasHeight, sourceSize]);

  const activeCue = useMemo(
    () => cues.find((cue) => time >= cue.start && time <= cue.end) ?? null,
    [cues, time],
  );
  const font = fontById(settings.subtitleFont);
  const canvasWidth = settings.canvasWidth || sourceSize.width;
  const canvasHeight = settings.canvasHeight || sourceSize.height;
  const canvasPresetValue =
    settings.canvasWidth > 1 && settings.canvasHeight > 1
      ? settings.canvasPreset
      : presetForCanvas(canvasWidth, canvasHeight);
  const videoBox =
    settings.videoW > 0 && settings.videoH > 0
      ? { x: settings.videoX, y: settings.videoY, w: settings.videoW, h: settings.videoH }
      : (() => {
          const fitted = fitVideoBox(
            sourceSize.width * settings.cropW,
            sourceSize.height * settings.cropH,
            canvasWidth,
            canvasHeight,
          );
          return { x: fitted.videoX, y: fitted.videoY, w: fitted.videoW, h: fitted.videoH };
        })();
  const previewFont = Math.max(12, settings.subtitleSize * (stageHeight / Math.max(1, canvasHeight)));

  function patchSettings(patch: Partial<EditorSettings>) {
    setSettings((current) => {
      const next = parseEditorSettings({ ...current, ...patch });
      settingsRef.current = next;
      return next;
    });
    setSaved("");
  }

  async function persist(
    nextCues: Cue[] | null = cues,
    nextSettings = settings,
    transcriptEngine?: string,
  ) {
    const run = persistQueue.current.then(async () => {
      const response = await fetch(`/api/projects/${projectId}`, {
        method: "PATCH",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          ...(nextCues !== null ? { cues: normalizeCues(nextCues) } : {}),
          title: project?.title,
          editorSettings: nextSettings,
          transcriptEngine,
        }),
      });
      const data = await readApiJson<{
        error?: string;
        project: Project;
        cues?: Cue[];
        clips?: Clip[];
      }>(response, "No pude guardar.");
      if (!response.ok) throw new Error(data.error || "No pude guardar.");
      if (nextCues !== null) setCues(normalizeCues(data.cues ?? []));
      setProject(data.project);
      const loaded = parseEditorSettings(data.project?.editorSettings);
      settingsRef.current = loaded;
      setSettings(loaded);
      return data;
    });
    persistQueue.current = run.then(
      () => undefined,
      () => undefined,
    );
    return run;
  }

  function currentSettings(): EditorSettings {
    const nextWidth = settingsRef.current.canvasWidth || sourceSize.width;
    const nextHeight = settingsRef.current.canvasHeight || sourceSize.height;
    return parseEditorSettings({
      ...settingsRef.current,
      canvasWidth: nextWidth,
      canvasHeight: nextHeight,
      canvasPreset:
        settingsRef.current.canvasPreset === "custom" ? "custom" : presetForCanvas(nextWidth, nextHeight),
      videoX: settingsRef.current.videoW > 0 ? settingsRef.current.videoX : videoBox.x,
      videoY: settingsRef.current.videoH > 0 ? settingsRef.current.videoY : videoBox.y,
      videoW: settingsRef.current.videoW > 0 ? settingsRef.current.videoW : videoBox.w,
      videoH: settingsRef.current.videoH > 0 ? settingsRef.current.videoH : videoBox.h,
    });
  }

  async function applyCanvas(width: number, height: number, preset: CanvasPresetId) {
    const nextWidth = Math.round(clamp(width, 240, 1920));
    const nextHeight = Math.round(clamp(height, 240, 1920));
    const fitted = fitVideoBox(
      sourceSize.width * settingsRef.current.cropW,
      sourceSize.height * settingsRef.current.cropH,
      nextWidth,
      nextHeight,
    );
    const next = parseEditorSettings({
      ...currentSettings(),
      canvasWidth: nextWidth,
      canvasHeight: nextHeight,
      canvasPreset: preset,
      videoX: fitted.videoX,
      videoY: fitted.videoY,
      videoW: fitted.videoW,
      videoH: fitted.videoH,
      subtitleX: 0.08,
      subtitleY: 0.7,
      subtitleW: 0.84,
      subtitleH: 0.24,
      subtitleSize: fontFromBox(0.24, nextHeight),
    });
    settingsRef.current = next;
    setSettings(next);
    setCustomWidth(nextWidth);
    setCustomHeight(nextHeight);
    setSaved("");
    await saveLayout(next);
  }

  async function saveLayout(next = currentSettings()) {
    try {
      await persist(null, next);
      setSaved("Lienzo guardado.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude guardar el lienzo.");
    }
  }

  function beginDrag(event: ReactPointerEvent<HTMLElement>, target: DragTarget, handle: Handle) {
    event.preventDefault();
    event.stopPropagation();
    const stage = stageRef.current;
    if (!stage) return;
    stage.setPointerCapture(event.pointerId);
    const locked = currentSettings();
    setSettings(locked);
    dragRef.current = {
      target,
      handle,
      startX: event.clientX,
      startY: event.clientY,
      settings: locked,
    };
  }

  function onStagePointerMove(event: ReactPointerEvent<HTMLDivElement>) {
    const drag = dragRef.current;
    const stage = stageRef.current;
    if (!drag || !stage) return;
    const rect = stage.getBoundingClientRect();
    const dx = (event.clientX - drag.startX) / Math.max(1, rect.width);
    const dy = (event.clientY - drag.startY) / Math.max(1, rect.height);
    const base = drag.settings;

    if (drag.target === "overlay") {
      if (drag.handle === "move") {
        patchSettings({
          overlayX: clamp(base.overlayX + dx, 0, 1 - base.overlayW),
          overlayY: clamp(base.overlayY + dy, 0, 0.95),
        });
        return;
      }
      const nextW = clamp(base.overlayW + (drag.handle.includes("w") ? -dx : dx), 0.08, 0.8);
      const nextX = drag.handle.includes("w") ? clamp(base.overlayX + base.overlayW - nextW, 0, 1 - nextW) : base.overlayX;
      patchSettings({ overlayW: nextW, overlayX: nextX });
      return;
    }

    if (drag.target === "crop") {
      const box = { x: base.cropX, y: base.cropY, w: base.cropW, h: base.cropH };
      let { x, y, w, h } = box;
      if (drag.handle === "move") {
        x = clamp(box.x + dx / Math.max(0.0001, base.videoW), 0, 1 - box.w);
        y = clamp(box.y + dy / Math.max(0.0001, base.videoH), 0, 1 - box.h);
      } else {
        const localDx = dx / Math.max(0.0001, base.videoW);
        const localDy = dy / Math.max(0.0001, base.videoH);
        if (drag.handle.includes("e")) w = clamp(box.w + localDx, MIN_CROP_SIZE, 1 - box.x);
        if (drag.handle.includes("s")) h = clamp(box.h + localDy, MIN_CROP_SIZE, 1 - box.y);
        if (drag.handle.includes("w")) {
          const nextX = clamp(box.x + localDx, 0, box.x + box.w - MIN_CROP_SIZE);
          w = box.w + (box.x - nextX);
          x = nextX;
        }
        if (drag.handle.includes("n")) {
          const nextY = clamp(box.y + localDy, 0, box.y + box.h - MIN_CROP_SIZE);
          h = box.h + (box.y - nextY);
          y = nextY;
        }
      }
      patchSettings({ cropX: x, cropY: y, cropW: w, cropH: h, canvasWidth, canvasHeight });
      return;
    }

    const box =
      drag.target === "video"
        ? { x: base.videoX, y: base.videoY, w: base.videoW, h: base.videoH }
        : { x: base.subtitleX, y: base.subtitleY, w: base.subtitleW, h: base.subtitleH };
    const minW = drag.target === "video" ? MIN_VIDEO_SIZE : 0.18;
    const minH = drag.target === "video" ? MIN_VIDEO_SIZE : 0.08;
    const maxW = drag.target === "video" ? MAX_VIDEO_SIZE : 1;
    const maxH = drag.target === "caption" ? 0.45 : drag.target === "video" ? MAX_VIDEO_SIZE : 1;
    let { x, y, w, h } = box;
    if (drag.handle === "move") {
      if (drag.target === "video") {
        x = clampMove(box.x + dx, box.w);
        y = clampMove(box.y + dy, box.h);
      } else {
        x = clamp(box.x + dx, 0, 1 - box.w);
        y = clamp(box.y + dy, 0, 1 - box.h);
      }
    } else if (drag.target === "video" && drag.handle.length === 2) {
      ({ x, y, w, h } = resizeVideoKeepingAspect(box, drag.handle, dx, dy, canvasWidth, canvasHeight));
    } else {
      if (drag.handle.includes("e")) w = clamp(box.w + dx, minW, Math.min(maxW, drag.target === "video" ? maxW : 1 - box.x));
      if (drag.handle.includes("s")) h = clamp(box.h + dy, minH, Math.min(maxH, drag.target === "video" ? maxH : 1 - box.y));
      if (drag.handle.includes("w")) {
        const nextX = clamp(
          box.x + dx,
          drag.target === "video" ? box.x + box.w - maxW : 0,
          box.x + box.w - minW,
        );
        w = box.w + (box.x - nextX);
        x = nextX;
      }
      if (drag.handle.includes("n")) {
        const nextY = clamp(
          box.y + dy,
          drag.target === "video" ? box.y + box.h - maxH : Math.max(0, box.y + box.h - maxH),
          box.y + box.h - minH,
        );
        h = box.h + (box.y - nextY);
        y = nextY;
      }
    }
    if (drag.target === "video") {
      patchSettings({ videoX: x, videoY: y, videoW: w, videoH: h, canvasWidth, canvasHeight });
    } else {
      patchSettings({
        subtitleX: x,
        subtitleY: y,
        subtitleW: w,
        subtitleH: h,
        subtitleSize: fontFromBox(h, canvasHeight),
        canvasWidth,
        canvasHeight,
      });
    }
  }

  function onStagePointerUp(event: ReactPointerEvent<HTMLDivElement>) {
    if (!dragRef.current) return;
    dragRef.current = null;
    if (stageRef.current?.hasPointerCapture(event.pointerId)) {
      stageRef.current.releasePointerCapture(event.pointerId);
    }
    void saveLayout(currentSettings());
  }

  async function applyCrop() {
    const croppedW = sourceSize.width * settingsRef.current.cropW;
    const croppedH = sourceSize.height * settingsRef.current.cropH;
    const box = currentSettings();
    const pixelW = box.videoW * canvasWidth;
    const nextH = clamp((pixelW * croppedH) / Math.max(1, croppedW) / canvasHeight, MIN_VIDEO_SIZE, MAX_VIDEO_SIZE);
    const next = parseEditorSettings({
      ...box,
      videoH: nextH,
      canvasWidth,
      canvasHeight,
    });
    settingsRef.current = next;
    setSettings(next);
    setCropMode(false);
    await saveLayout(next);
    setSaved("Recorte aplicado.");
  }

  async function clearCrop() {
    const next = parseEditorSettings({
      ...currentSettings(),
      cropX: 0,
      cropY: 0,
      cropW: 1,
      cropH: 1,
    });
    settingsRef.current = next;
    setSettings(next);
    setCropMode(false);
    await saveLayout(next);
    setSaved("Quité el recorte.");
  }

  async function transcribeInBrowserFallback() {
    setSaved("El servidor no pudo usar Whisper small. Transcribiendo en tu navegador…");
    const { transcribeInBrowser } = await import("../lib/browser-whisper");
    const local = await transcribeInBrowser(
      `/api/projects/${projectId}/media`,
      project?.language || "es",
      (message) => setSaved(message),
    );
    const saved = await persist(local.cues, currentSettings(), local.engine);
    const label = engineLabel(saved.project.transcriptEngine || local.engine);
    setSaved(`Transcripción lista con ${label}. Puedes corregir el texto si hace falta.`);
  }

  async function transcribe(resume = false) {
    setBusy("transcribe");
    setError("");
    setSaved("");
    let ok = false;
    try {
      if (!resume) {
        const response = await fetch(`/api/projects/${projectId}/transcribe`, { method: "POST" });
        const data = await readApiJson<{
          error?: string;
          fallback?: string;
          project: Project;
        }>(response, "No pude transcribir.");
        if (!response.ok) {
          if (data.fallback === "browser") {
            await transcribeInBrowserFallback();
            ok = true;
            return ok;
          }
          throw new Error(data.error || "No pude transcribir.");
        }
        setProject(data.project);
      }

      const started = Date.now();
      while (Date.now() - started < 40 * 60 * 1000) {
        const response = await fetch(`/api/projects/${projectId}/transcribe-step`, { method: "POST" });
        const data = await readApiJson<{
          error?: string;
          fallback?: string;
          retry?: boolean;
          busy?: boolean;
          project: Project;
          cues?: Cue[];
          engine?: string | null;
        }>(response, "No pude seguir transcribiendo.");
        if (!response.ok) {
          if (data.retry) {
            setSaved("La transcripción tardó más de lo previsto. Voy a reintentar este tramo…");
            await new Promise((resolve) => setTimeout(resolve, 1200));
            continue;
          }
          if (data.fallback === "browser") {
            await transcribeInBrowserFallback();
            ok = true;
            return ok;
          }
          throw new Error(data.error || "No pude transcribir.");
        }
        setProject(data.project);
        const next = data.project.transcriptNextSec ?? 0;
        const total = data.project.transcriptDurationSec ?? data.project.durationSec ?? 0;
        const label = engineLabel(data.engine || data.project.transcriptEngine) || "Whisper small en el servidor";
        setSaved(`Transcribiendo con ${label}… ${timeInput(next)} de ${timeInput(total)} s.`);
        if (data.busy) {
          await new Promise((resolve) => setTimeout(resolve, 800));
          continue;
        }
        if (data.project.transcriptStatus === "ready") {
          setCues(normalizeCues(data.cues ?? []));
          setSaved(`Transcripción lista con ${label}. Puedes corregir el texto si hace falta.`);
          ok = true;
          return ok;
        }
        if (data.project.transcriptStatus === "error") {
          throw new Error(data.project.transcriptError || "No pude transcribir.");
        }
      }
      throw new Error("La transcripción está tardando demasiado. Recarga la página para continuar.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude transcribir.");
    } finally {
      setBusy("");
    }
    return ok;
  }

  async function saveCues(next = cues) {
    setBusy("save");
    setError("");
    try {
      await persist(next, currentSettings());
      setSaved("Cambios guardados.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude guardar.");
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
      const createdData = await readApiJson<{ error?: string }>(created, "No pude subir el archivo del lienzo.");
      if (!created.ok) throw new Error(createdData.error || "No pude subir el archivo del lienzo.");
      let offset = 0;
      while (offset < file.size) {
        const chunk = file.slice(offset, offset + CHUNK);
        const put = await fetch(`/api/projects/${projectId}/overlay`, {
          method: "PUT",
          body: chunk,
        });
        const putData = await readApiJson<{ error?: string }>(put, "Falló la subida del lienzo.");
        if (!put.ok) throw new Error(putData.error || "Falló la subida del lienzo.");
        offset += chunk.size;
      }
      const fresh = await fetch(`/api/projects/${projectId}`);
      const freshData = await readApiJson<{ error?: string; project: Project; clips?: Clip[] }>(
        fresh,
        "No pude actualizar el lienzo.",
      );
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
      const data = await readApiJson<{ error?: string; project: Project }>(response, "No pude quitar el archivo.");
      if (!response.ok) throw new Error(data.error || "No pude quitar el archivo.");
      setProject(data.project);
      setSaved("Quité el archivo del lienzo.");
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude quitar el archivo.");
    } finally {
      setBusy("");
    }
  }

  async function refreshClips() {
    const fresh = await fetch(`/api/projects/${projectId}`);
    const freshData = await readApiJson<{ error?: string; clips?: Clip[] }>(fresh, "No pude actualizar los clips.");
    if (!fresh.ok) throw new Error(freshData.error || "No pude actualizar los clips.");
    const next = freshData.clips ?? [];
    setClips(next);
    return next;
  }

  function showClipResult(kind: "ok" | "error", message: string) {
    if (kind === "ok") {
      setClipError("");
      setClipNotice(message);
      setSaved(message);
      setError("");
    } else {
      setClipNotice("");
      setClipError(message);
      setError(message);
      setSaved("");
    }
    requestAnimationFrame(() => {
      clipListRef.current?.scrollIntoView({ behavior: "smooth", block: "nearest" });
    });
  }

  function clipStatusLabel(status: string) {
    if (status === "ready") return "listo";
    if (status === "error") return "error";
    if (status === "running") return "exportando";
    return status;
  }

  function showClipReady(ready: Clip) {
    const fileName = clipFileName(ready.title);
    showClipResult(
      "ok",
      `Clip exportado: ${fileName}. Quedó guardado en este proyecto, en la lista de abajo. No se crea al lado del video original. Pulsa Descargar para guardarlo en la carpeta de descargas del navegador.`,
    );
  }

  async function advanceClip(clipId: string) {
    const response = await fetch(`/api/clips/${clipId}/export-step`, { method: "POST" });
    const data = await readApiJson<{ error?: string; busy?: boolean; clip?: Clip }>(
      response,
      "No pude seguir exportando el clip. Voy a revisar el estado.",
    );
    if (!response.ok) throw new Error(data.error || "No pude seguir exportando el clip.");
    return data;
  }

  function exportProgressText(clip: Clip | undefined, elapsed: number) {
    const done = clip?.exportPartsDone ?? 0;
    const total = clip?.exportPartsTotal ?? 0;
    const part = total > 1 ? ` Parte ${Math.min(done + 1, total)} de ${total}.` : "";
    return `Exportando el clip… ${elapsed} s.${part} Un clip largo con subtítulos puede tardar más de un minuto.`;
  }

  async function waitForClip(clipId: string) {
    const started = Date.now();
    const limitMs = 12 * 60 * 1000;
    while (Date.now() - started < limitMs) {
      const elapsed = Math.max(1, Math.round((Date.now() - started) / 1000));
      let current: Clip | undefined;
      try {
        const step = await advanceClip(clipId);
        current = step.clip;
        if (current) {
          setClips((clips) => {
            const others = clips.filter((clip) => clip.id !== current!.id);
            return [current!, ...others];
          });
        }
        if (step.busy) {
          await new Promise((resolve) => setTimeout(resolve, 1200));
        }
      } catch {
        const nextClips = await refreshClips();
        current = nextClips.find((clip) => clip.id === clipId);
      }
      setClipNotice(exportProgressText(current, elapsed));
      if (!current) {
        const nextClips = await refreshClips();
        current = nextClips.find((clip) => clip.id === clipId);
      }
      if (!current) throw new Error("El clip no quedó en la lista. Inténtalo de nuevo.");
      if (current.status === "ready") return current;
      if (current.status === "error") {
        throw new Error(current.error || "No pude exportar el clip.");
      }
    }
    throw new Error("La exportación está tardando demasiado. Recarga la página para ver si el clip ya quedó listo.");
  }

  async function watchRunningClips() {
    setBusy("clip");
    setClipError("");
    try {
      const started = Date.now();
      const limitMs = 12 * 60 * 1000;
      const initial = await refreshClips();
      const watching = new Set(initial.filter((clip) => clip.status === "running").map((clip) => clip.id));
      while (Date.now() - started < limitMs) {
        const elapsed = Math.max(1, Math.round((Date.now() - started) / 1000));
        setClipNotice(`Hay un clip exportándose… ${elapsed} s. Espera a que quede listo.`);
        const nextClips = await refreshClips();
        const running = nextClips.filter((clip) => watching.has(clip.id) && clip.status === "running");
        if (running.length === 0) {
          const ready = nextClips.find((clip) => watching.has(clip.id) && clip.status === "ready");
          const failed = nextClips.find((clip) => watching.has(clip.id) && clip.status === "error");
          if (ready) showClipReady(ready);
          else if (failed) showClipResult("error", failed.error || "No pude exportar el clip.");
          return;
        }
        for (const clip of running) {
          try {
            await advanceClip(clip.id);
          } catch {
            // Keep polling even if one step is cut; the next turn can resume.
          }
        }
      }
      showClipResult(
        "error",
        "La exportación sigue en curso. Recarga la página para ver si el clip ya quedó listo.",
      );
    } catch (err) {
      showClipResult("error", err instanceof Error ? err.message : "No pude exportar el clip.");
    } finally {
      setBusy("");
    }
  }

  async function exportClip() {
    setBusy("clip");
    setError("");
    setSaved("");
    setClipError("");
    setClipNotice("Exportando el clip…");
    try {
      if (!Number.isFinite(start) || !Number.isFinite(end) || end <= start) {
        throw new Error("Marca un inicio y un fin válidos.");
      }
      await persist(cues, currentSettings());
      let created: Clip | undefined;
      try {
        const response = await fetch(`/api/projects/${projectId}/clips`, {
          method: "POST",
          headers: { "content-type": "application/json" },
          body: JSON.stringify({ start: roundTime(start), end: roundTime(end), burnSubtitles: burn }),
        });
        const data = await readApiJson<{ error?: string; clip?: Clip; clips?: Clip[] }>(
          response,
          "No pude exportar el clip. Voy a revisar si quedó en la lista.",
        );
        if (!response.ok) throw new Error(data.error || "No pude exportar el clip.");
        if (data.clips) setClips(data.clips);
        created = data.clip ?? data.clips?.[0];
      } catch (err) {
        const nextClips = await refreshClips();
        created =
          nextClips.find((clip) => clip.status === "running") ??
          nextClips.find(
            (clip) => Math.abs(clip.start - start) < 0.05 && Math.abs(clip.end - end) < 0.05,
          );
        if (!created) {
          throw err instanceof Error ? err : new Error("No pude exportar el clip.");
        }
      }
      if (!created) throw new Error("El clip no quedó en la lista. Inténtalo de nuevo.");
      const ready = created.status === "ready" ? created : await waitForClip(created.id);
      showClipReady(ready);
    } catch (err) {
      const message = err instanceof Error ? err.message : "No pude exportar el clip.";
      showClipResult("error", message);
      try {
        await refreshClips();
      } catch {
        // Keep the export error on screen even if the list cannot refresh.
      }
    } finally {
      setBusy("");
    }
  }

  function updateCue(index: number, patch: Partial<Cue>) {
    setCues((current) => {
      const next = current.map((cue, i) => {
        if (i !== index) return cue;
        return { ...cue, ...patch };
      });
      if (patch.start !== undefined || patch.end !== undefined) return sortCues(next);
      return next;
    });
    setSaved("");
  }

  function insertCue(index: number) {
    setCues((current) => {
      const previous = current[index - 1];
      const following = current[index];
      const start = roundTime(previous ? previous.end : time);
      const end = roundTime(following && following.start > start ? following.start : start + 2);
      const next = [...current];
      next.splice(index, 0, {
        id: localCueId(),
        start,
        end: Math.max(end, roundTime(start + 0.4)),
        text: "Nuevo subtítulo",
      });
      return sortCues(next);
    });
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

  if (preparing || loadBlocked || !project) {
    return (
      <main className="shell">
        <div className="topbar">
          <div className="brand">
            <p><a href="/">← Tus proyectos</a></p>
            <h1>Cargando el video</h1>
            <p>La lectura, la transcripción y los clips terminan aquí, antes de abrir el editor.</p>
          </div>
        </div>
        <section className="card">
          <LoadBars
            read={loadRead}
            transcript={loadTranscript}
            transcriptLabel={loadTranscriptLabel}
            clipStatus={loadClipStatus}
            error={error}
          />
        </section>
      </main>
    );
  }

  const overlayUrl = project.hasOverlay ? `/api/projects/${projectId}/overlay?v=${overlayStamp}` : "";
  const clipMode = Boolean(project.generateClips);
  const orderedClips = [...clips].sort((a, b) => a.start - b.start || a.end - b.end);
  const selectedClip = orderedClips.find((clip) => clip.id === selectedClipId) ?? orderedClips[0] ?? null;
  const timelineMin = clipMode && selectedClip ? selectedClip.start : 0;
  const timelineMax = clipMode && selectedClip ? selectedClip.end : project.durationSec || 0;

  function selectClip(clip: Clip) {
    setSelectedClipId(clip.id);
    setStart(roundTime(clip.start));
    setEnd(roundTime(clip.end));
    setTime(clip.start);
    const video = videoRef.current;
    if (video) {
      video.pause();
      video.currentTime = clip.start;
      setPlaying(false);
    }
    overlayVideoRef.current?.pause();
  }

  return (
    <main className={clipMode ? "shell wide" : "shell"}>
      <div className="topbar">
        <div className="brand">
          <p><a href="/">← Tus proyectos</a></p>
          <h1>{project.title}</h1>
          <p>Arrastra las esquinas del video para cambiar su tamaño sin deformarlo. El video puede salirse del lienzo. El recorte se hace sobre el lienzo. Arrastra el recuadro de subtítulos para moverlo o dejar el texto en 1, 2 o 3 líneas.</p>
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
      {project.transcriptEngine ? <p className="muted">Modelo de subtítulos: {engineLabel(project.transcriptEngine)}.</p> : null}
      {project.autoJobNote ? <p className="note">{project.autoJobNote}</p> : null}
      <p className="ok status-line">{saved || "\u00a0"}</p>

      <div className={clipMode ? "clip-workspace" : undefined}>
      {clipMode ? (
        <aside className="card">
          <h2>Clips</h2>
          <p className="note">Elige un clip. A la derecha puedes editar su tamaño, fuente, subtítulos, lienzo y recorte.</p>
          {orderedClips.length === 0 ? <p className="muted">Todavía no hay clips en este proyecto.</p> : null}
          {orderedClips.map((clip) => (
            <div key={clip.id} className={`clip-pick${selectedClip?.id === clip.id ? " active" : ""}`}>
              <div className="clip-title-row">
                <button type="button" className="clip-choose" onClick={() => selectClip(clip)}>
                  <strong>{clip.title}</strong>
                </button>
                {clip.status === "ready" ? <ClipDownload clipId={clip.id} title={clip.title} /> : null}
              </div>
              <button type="button" className="clip-choose" onClick={() => selectClip(clip)}>
                <div className="muted">
                  {fmt(clip.start)}–{fmt(clip.end)} s {clip.burnSubtitles ? "· con subtítulos" : ""} · {clipStatusLabel(clip.status)}
                </div>
              </button>
              {clip.error ? <div className="error">{clip.error}</div> : null}
            </div>
          ))}
        </aside>
      ) : null}
      <div className="editor">
        <section className="card">
          <div className="stage-shell">
          <div
            ref={stageRef}
            className="stage"
            onPointerMove={onStagePointerMove}
            onPointerUp={onStagePointerUp}
            onPointerCancel={onStagePointerUp}
            style={{
              aspectRatio: `${canvasWidth} / ${canvasHeight}`,
              background: settings.background,
              width: `min(100%, calc(62vh * ${canvasWidth} / ${canvasHeight}))`,
            }}
          >
            <div
              className="stage-video"
              style={{
                left: `${videoBox.x * 100}%`,
                top: `${videoBox.y * 100}%`,
                width: `${videoBox.w * 100}%`,
                height: `${videoBox.h * 100}%`,
              }}
              onPointerDown={(event) => beginDrag(event, cropMode ? "crop" : "video", "move")}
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
                  if (clipMode && selectedClip) {
                    video.currentTime = selectedClip.start;
                    setTime(selectedClip.start);
                    setStart(roundTime(selectedClip.start));
                    setEnd(roundTime(selectedClip.end));
                  }
                }}
                onTimeUpdate={(e) => {
                  const video = e.currentTarget;
                  if (clipMode && selectedClip) {
                    if (video.currentTime < selectedClip.start) {
                      video.currentTime = selectedClip.start;
                    }
                    if (video.currentTime >= selectedClip.end) {
                      video.pause();
                      video.currentTime = selectedClip.end;
                      overlayVideoRef.current?.pause();
                      setPlaying(false);
                      setTime(selectedClip.end);
                      return;
                    }
                  }
                  setTime(video.currentTime);
                }}
                onPlay={() => setPlaying(true)}
                onPause={() => setPlaying(false)}
                style={
                  cropMode
                    ? { width: "100%", height: "100%", left: 0, top: 0 }
                    : {
                        width: `${100 / settings.cropW}%`,
                        height: `${100 / settings.cropH}%`,
                        left: `${-(settings.cropX / settings.cropW) * 100}%`,
                        top: `${-(settings.cropY / settings.cropH) * 100}%`,
                      }
                }
              />
              {cropMode ? (
                <div
                  className="stage-crop"
                  style={{
                    left: `${settings.cropX * 100}%`,
                    top: `${settings.cropY * 100}%`,
                    width: `${settings.cropW * 100}%`,
                    height: `${settings.cropH * 100}%`,
                  }}
                  onPointerDown={(event) => beginDrag(event, "crop", "move")}
                >
                  <span className="crop-label">Recorte</span>
                  {HANDLES.map((handle) => (
                    <span
                      key={handle}
                      className={`handle handle-${handle}`}
                      onPointerDown={(event) => beginDrag(event, "crop", handle)}
                    />
                  ))}
                </div>
              ) : (
                HANDLES.map((handle) => (
                  <span
                    key={handle}
                    className={`handle handle-${handle}`}
                    onPointerDown={(event) => beginDrag(event, "video", handle)}
                  />
                ))
              )}
            </div>
            {project.hasOverlay && project.overlayKind === "image" ? (
              <img
                className="stage-overlay"
                src={overlayUrl}
                alt={project.overlayName || "Imagen del lienzo"}
                draggable={false}
                onPointerDown={(event) => beginDrag(event, "overlay", "move")}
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
                onPointerDown={(event) => beginDrag(event, "overlay", "move")}
                style={{
                  left: `${settings.overlayX * 100}%`,
                  top: `${settings.overlayY * 100}%`,
                  width: `${settings.overlayW * 100}%`,
                }}
              />
            ) : null}
            {project.hasOverlay ? (
              <>
                <span
                  className="handle handle-e overlay-handle"
                  style={{
                    left: `calc(${(settings.overlayX + settings.overlayW) * 100}% - 7px)`,
                    top: `calc(${settings.overlayY * 100}% + 12px)`,
                  }}
                  onPointerDown={(event) => beginDrag(event, "overlay", "e")}
                />
                <span
                  className="handle handle-w overlay-handle"
                  style={{
                    left: `calc(${settings.overlayX * 100}% - 7px)`,
                    top: `calc(${settings.overlayY * 100}% + 12px)`,
                  }}
                  onPointerDown={(event) => beginDrag(event, "overlay", "w")}
                />
              </>
            ) : null}
            <div
              className="stage-caption"
              onPointerDown={(event) => beginDrag(event, "caption", "move")}
              style={{
                left: `${settings.subtitleX * 100}%`,
                top: `${settings.subtitleY * 100}%`,
                width: `${settings.subtitleW * 100}%`,
                height: `${settings.subtitleH * 100}%`,
                fontFamily: `"${font.family}", sans-serif`,
                fontSize: `${previewFont}px`,
                fontWeight: settings.subtitleBold ? 700 : 400,
                color: settings.subtitleColor,
              }}
            >
              <span className="caption-text">{activeCue?.text || "Subtítulos"}</span>
              {HANDLES.map((handle) => (
                <span
                  key={handle}
                  className={`handle handle-${handle}`}
                  onPointerDown={(event) => beginDrag(event, "caption", handle)}
                />
              ))}
            </div>
          </div>
          </div>
          <div className="row" style={{ marginTop: 12 }}>
            <button className="btn secondary" onClick={() => void togglePlay()}>
              {playing ? "Pausar" : "Reproducir"}
            </button>
            <span className="muted">
              {cropMode
                ? "Arrastra el recuadro para elegir qué parte del video se queda."
                : "Usa el mouse: arrastra el video o los subtítulos. Las esquinas conservan la proporción."}
            </span>
          </div>
          <div className="row" style={{ marginTop: 10 }}>
            {cropMode ? (
              <>
                <button className="btn" disabled={busy !== ""} onClick={() => void applyCrop()}>
                  Aplicar recorte
                </button>
                <button className="btn secondary" disabled={busy !== ""} onClick={() => setCropMode(false)}>
                  Cancelar
                </button>
              </>
            ) : (
              <button className="btn secondary" disabled={busy !== ""} onClick={() => setCropMode(true)}>
                Recortar
              </button>
            )}
            <button className="btn ghost" disabled={busy !== ""} onClick={() => void clearCrop()}>
              Quitar recorte
            </button>
          </div>
          <div className="timeline">
            <input
              type="range"
              min={timelineMin}
              max={timelineMax}
              step={0.1}
              value={Math.min(timelineMax, Math.max(timelineMin, time))}
              onChange={(e) => {
                const next = Number(e.target.value);
                setTime(next);
                if (videoRef.current) videoRef.current.currentTime = next;
              }}
            />
            <div className="row" style={{ justifyContent: "space-between" }}>
              <span className="muted">{fmt(time)} s</span>
              <span className="muted">
                {clipMode && selectedClip
                  ? `Clip ${fmt(selectedClip.start)}–${fmt(selectedClip.end)} s`
                  : `Duración ${fmt(project.durationSec || 0)} s`}
              </span>
            </div>
          </div>

          <div className="card" style={{ marginTop: 16, boxShadow: "none" }}>
            <h2>Lienzo</h2>
            <p className="note">Elige la proporción del lienzo. Después, el video y los subtítulos se siguen ajustando arrastrando. Arrastrar el video no cambia el lienzo.</p>
            <label className="field">
              Tamaño del lienzo
              <select
                value={canvasPresetValue}
                onChange={(e) => {
                  const preset = e.target.value as CanvasPresetId;
                  if (preset === "custom") {
                    const next = parseEditorSettings({ ...currentSettings(), canvasPreset: "custom" });
                    settingsRef.current = next;
                    setSettings(next);
                    setCustomWidth(canvasWidth);
                    setCustomHeight(canvasHeight);
                    return;
                  }
                  const chosen = CANVAS_PRESETS.find((item) => item.id === preset);
                  if (chosen) void applyCanvas(chosen.width, chosen.height, chosen.id);
                }}
              >
                {CANVAS_PRESETS.map((preset) => (
                  <option key={preset.id} value={preset.id}>{preset.label}</option>
                ))}
                <option value="custom">Personalizado</option>
              </select>
            </label>
            {settings.canvasPreset === "custom" ? (
              <div className="row">
                <label className="field" style={{ flex: 1 }}>
                  Ancho
                  <input
                    type="number"
                    min={240}
                    max={1920}
                    value={customWidth}
                    onChange={(e) => setCustomWidth(Number(e.target.value))}
                  />
                </label>
                <label className="field" style={{ flex: 1 }}>
                  Alto
                  <input
                    type="number"
                    min={240}
                    max={1920}
                    value={customHeight}
                    onChange={(e) => setCustomHeight(Number(e.target.value))}
                  />
                </label>
                <button
                  className="btn secondary"
                  onClick={() => void applyCanvas(customWidth, customHeight, "custom")}
                >
                  Aplicar
                </button>
              </div>
            ) : null}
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
                <button className="btn ghost" disabled={busy !== ""} onClick={() => void clearOverlay()}>
                  Quitar del lienzo
                </button>
              </>
            ) : null}
          </div>

          <div className="card" style={{ marginTop: 16, boxShadow: "none" }}>
            <h2>Clip</h2>
            <div className="row">
              <button className="btn secondary" onClick={() => setStart(roundTime(time))}>Marcar inicio</button>
              <button className="btn secondary" onClick={() => setEnd(roundTime(time))}>Marcar fin</button>
            </div>
            <div className="row">
              <label className="field" style={{ flex: 1 }}>
                Inicio (s)
                <TimeField value={start} label="Inicio del clip" onCommit={setStart} />
              </label>
              <label className="field" style={{ flex: 1 }}>
                Fin (s)
                <TimeField value={end} label="Fin del clip" onCommit={setEnd} />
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
            <div ref={clipListRef} style={{ marginTop: 16 }}>
              <p className="note">Los clips quedan guardados en este proyecto. No se crean al lado del video original del celular o la computadora. Descargar guarda el MP4 en la carpeta de descargas del navegador, con el nombre del archivo.</p>
              {busy === "clip" ? <p className="ok">{clipNotice || "Exportando el clip…"}</p> : null}
              {clipError ? <p className="error">{clipError}</p> : null}
              {clipNotice && busy !== "clip" ? <p className="ok">{clipNotice}</p> : null}
              {clipMode ? null : (
                <>
                  {clips.length === 0 ? <p className="muted">Todavía no exportaste clips.</p> : null}
                  {clips.map((clip) => (
                    <div className="clip-item" key={clip.id}>
                      <div>
                        <div className="clip-title-row">
                          <strong>{clip.title}</strong>
                          {clip.status === "ready" ? <ClipDownload clipId={clip.id} title={clip.title} /> : null}
                        </div>
                        <div className="muted">
                          {fmt(clip.start)}–{fmt(clip.end)} s {clip.burnSubtitles ? "· con subtítulos" : ""} ·{" "}
                          {clipStatusLabel(clip.status)}
                        </div>
                        {clip.status === "ready" ? <div className="muted">{clipLocationText(clip.title)}</div> : null}
                        {clip.error ? <div className="error">{clip.error}</div> : null}
                      </div>
                    </div>
                  ))}
                </>
              )}
            </div>
          </div>
        </section>

        <section className="card">
          <div className="row" style={{ justifyContent: "space-between" }}>
            <h2>Subtítulos</h2>
            <button className="btn ghost" onClick={() => insertCue(cues.length)}>
              Insertar subtítulo
            </button>
          </div>
          <label className="field">
            Fuente
            <select
              value={settings.subtitleFont}
              onChange={(e) => {
                const subtitleFont = e.target.value as EditorSettings["subtitleFont"];
                patchSettings({ subtitleFont });
                void saveLayout(parseEditorSettings({ ...currentSettings(), subtitleFont }));
              }}
            >
              {SUBTITLE_FONTS.map((item) => (
                <option key={item.id} value={item.id}>{item.label}</option>
              ))}
            </select>
          </label>
          <div className="subtitle-style">
            <label className="field">
              Tamaño
              <input
                type="range"
                min={14}
                max={96}
                value={settings.subtitleSize}
                onChange={(e) => patchSettings({ subtitleSize: Number(e.target.value) })}
                onPointerUp={() => void saveLayout(currentSettings())}
                onBlur={() => void saveLayout(currentSettings())}
              />
              <input
                type="number"
                min={14}
                max={120}
                aria-label="Tamaño de la fuente"
                value={settings.subtitleSize}
                onChange={(e) => patchSettings({ subtitleSize: Number(e.target.value) })}
                onBlur={() => void saveLayout(currentSettings())}
              />
            </label>
            <label className="field">
              Color
              <input
                type="color"
                aria-label="Color de la fuente"
                value={settings.subtitleColor}
                onChange={(e) => {
                  const subtitleColor = e.target.value;
                  patchSettings({ subtitleColor });
                  void saveLayout(parseEditorSettings({ ...currentSettings(), subtitleColor }));
                }}
              />
            </label>
          </div>
          <label className="row">
            <input
              type="checkbox"
              checked={settings.subtitleBold}
              onChange={(e) => {
                const subtitleBold = e.target.checked;
                patchSettings({ subtitleBold });
                void saveLayout(parseEditorSettings({ ...currentSettings(), subtitleBold }));
              }}
            />
            Negrita
          </label>
          <p className="note">Cada subtítulo va en una sola línea: inicio, fin, texto e icono para quitar. La lista queda ordenada por el inicio. Puedes insertar uno nuevo arriba o entre dos líneas. Pulsa Guardar para que queden al recargar.</p>
          <div className="cue-list">
            {cues.length === 0 ? <p className="muted">Transcribe el video o inserta un subtítulo a mano.</p> : null}
            {cues.map((cue, index) => (
              <div key={cue.id ?? `${cue.start}-${cue.end}-${index}`}>
                {index === 0 ? (
                  <button className="cue-insert" type="button" onClick={() => insertCue(0)}>
                    Insertar aquí
                  </button>
                ) : null}
                <div className={`cue ${activeCue === cue ? "active" : ""}`}>
                  <TimeField
                    className="cue-time"
                    value={cue.start}
                    label="Inicio del subtítulo"
                    onCommit={(next) => updateCue(index, { start: next })}
                  />
                  <TimeField
                    className="cue-time"
                    value={cue.end}
                    label="Fin del subtítulo"
                    onCommit={(next) => updateCue(index, { end: next })}
                  />
                  <CueText
                    value={cue.text}
                    onChange={(text) => updateCue(index, { text })}
                    onFocus={() => {
                      if (videoRef.current) videoRef.current.currentTime = cue.start;
                      setTime(cue.start);
                    }}
                  />
                  <button
                    className="cue-remove"
                    type="button"
                    aria-label="Quitar subtítulo"
                    title="Quitar"
                    onClick={() => setCues((current) => current.filter((_, i) => i !== index))}
                  >
                    ×
                  </button>
                </div>
                <button className="cue-insert" type="button" onClick={() => insertCue(index + 1)}>
                  Insertar aquí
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
      </div>
    </main>
  );
}
