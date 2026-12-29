"use client";

import { useEffect, useMemo, useState } from "react";
import { useRouter } from "next/navigation";

type Project = {
  id: string;
  title: string;
  status: string;
  durationSec: number | null;
  transcriptStatus: string;
  updatedAt: string;
};

const CHUNK = 1024 * 1024;

function formatDuration(seconds: number | null) {
  if (!seconds) return "—";
  const m = Math.floor(seconds / 60);
  const s = Math.round(seconds % 60);
  return `${m}:${String(s).padStart(2, "0")}`;
}

export function HomeClient() {
  const router = useRouter();
  const [projects, setProjects] = useState<Project[]>([]);
  const [name, setName] = useState("Tú");
  const [busy, setBusy] = useState(false);
  const [progress, setProgress] = useState(0);
  const [status, setStatus] = useState("");
  const [error, setError] = useState("");
  const [drag, setDrag] = useState(false);
  const [loaded, setLoaded] = useState(false);
  const [pendingFile, setPendingFile] = useState<File | null>(null);
  const [generateSubtitles, setGenerateSubtitles] = useState(true);
  const [generateClips, setGenerateClips] = useState(true);

  async function refresh() {
    const [me, list] = await Promise.all([
      fetch("/api/me").then((r) => r.json()),
      fetch("/api/projects").then((r) => r.json()),
    ]);
    if (me?.name) setName(me.name);
    setProjects(list.projects ?? []);
    setLoaded(true);
  }

  useEffect(() => {
    refresh().catch(() => {
      setError("No pude cargar tus proyectos.");
      setLoaded(true);
    });
  }, []);

  const hint = useMemo(
    () =>
      "La transcripción usa Whisper local, sin claves ni servicios de pago. El recorte y los subtítulos quemados usan ffmpeg.",
    [],
  );

  function chooseFile(file: File) {
    setError("");
    setPendingFile(file);
    setGenerateSubtitles(true);
    setGenerateClips(true);
  }

  async function uploadFile(file: File) {
    setError("");
    setBusy(true);
    setProgress(0);
    setStatus("Subiendo el video…");
    try {
      const created = await fetch("/api/projects", {
        method: "POST",
        headers: { "content-type": "application/json" },
        body: JSON.stringify({
          fileName: file.name,
          mime: file.type,
          sizeBytes: file.size,
          title: file.name.replace(/\.[^.]+$/, ""),
          language: "es",
          generateSubtitles,
          generateClips,
        }),
      }).then(async (r) => {
        const data = await r.json();
        if (!r.ok) throw new Error(data.error || "No pude crear el proyecto.");
        return data as { id: string };
      });

      let offset = 0;
      while (offset < file.size) {
        const chunk = file.slice(offset, offset + CHUNK);
        const response = await fetch(`/api/projects/${created.id}/upload`, {
          method: "PUT",
          headers: { "content-type": "application/octet-stream" },
          body: chunk,
        });
        const data = await response.json();
        if (!response.ok) throw new Error(data.error || "Falló la subida.");
        offset += chunk.size;
        setProgress(Math.round((offset / file.size) * 100));
      }

      setStatus("Leyendo el video…");
      const done = await fetch(`/api/projects/${created.id}/upload`, { method: "POST" });
      const doneData = await done.json();
      if (!done.ok) throw new Error(doneData.error || "No pude leer el video.");
      setStatus(
        generateSubtitles || generateClips
          ? "Video listo. Voy a generar lo que marcaste…"
          : "Video listo.",
      );
      router.push(`/proyecto/${created.id}`);
    } catch (err) {
      setError(err instanceof Error ? err.message : "No pude subir el video.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <main className="shell">
      <div className="topbar">
        <div className="brand">
          <h1>Editor de video</h1>
          <p>Sube un video, revisa los subtítulos y exporta clips cortos. Uso personal.</p>
        </div>
        <div className="pill">Hola, {name}</div>
      </div>

      <div className="grid">
        <section className="card">
          <h2>Nuevo video</h2>
          <div
            className="drop"
            onDragOver={(e) => {
              e.preventDefault();
              setDrag(true);
            }}
            onDragLeave={() => setDrag(false)}
            onDrop={(e) => {
              e.preventDefault();
              setDrag(false);
              const file = e.dataTransfer.files[0];
              if (file) chooseFile(file);
            }}
            style={drag ? { borderColor: "#f0a35e" } : undefined}
          >
            <strong>Suelta aquí un MP4, WebM o MOV</strong>
            <p className="muted">Hasta 15 minutos o 200 MB. El proyecto queda guardado al recargar.</p>
            <div className="row" style={{ justifyContent: "center", marginTop: 14 }}>
              <label className="btn">
                Elegir video
                <input
                  type="file"
                  accept="video/mp4,video/webm,video/quicktime,video/x-matroska,.mp4,.webm,.mov,.mkv"
                  hidden
                  disabled={busy}
                  onChange={(e) => {
                    const file = e.target.files?.[0];
                    if (file) chooseFile(file);
                    e.currentTarget.value = "";
                  }}
                />
              </label>
            </div>
            {pendingFile ? (
              <div className="upload-options">
                <p className="muted">Archivo: {pendingFile.name}</p>
                <label className="row">
                  <input
                    type="checkbox"
                    checked={generateSubtitles}
                    disabled={busy}
                    onChange={(e) => setGenerateSubtitles(e.target.checked)}
                  />
                  Generar subtítulos
                </label>
                <label className="row">
                  <input
                    type="checkbox"
                    checked={generateClips}
                    disabled={busy}
                    onChange={(e) => setGenerateClips(e.target.checked)}
                  />
                  Generar clips
                </label>
                <p className="note">
                  Los subtítulos quedan para editarlos. Los clips se cortan en los silencios de la voz, de máximo 30 segundos, sin partir una frase.
                </p>
                <button className="btn" disabled={busy} onClick={() => void uploadFile(pendingFile)}>
                  Subir video
                </button>
              </div>
            ) : null}
            {busy ? (
              <>
                <div className="progress"><span style={{ width: `${progress}%` }} /></div>
                <p className="muted">{status || "Subiendo…"} {progress}%</p>
              </>
            ) : null}
            {error ? <p className="error">{error}</p> : null}
          </div>
          <p className="note" style={{ marginTop: 14 }}>{hint}</p>
        </section>

        <section className="card">
          <h2>Tus proyectos</h2>
          {!loaded ? (
            <p className="muted">Cargando proyectos…</p>
          ) : projects.length === 0 ? (
            <p className="muted">Todavía no hay videos. Cuando subas uno, aparece aquí.</p>
          ) : (
            <div className="project-list">
              {projects.map((project) => (
                <a className="project-item" key={project.id} href={`/proyecto/${project.id}`}>
                  <div>
                    <strong>{project.title}</strong>
                    <div className="muted">{formatDuration(project.durationSec)} · {project.status === "ready" ? "listo" : project.status}</div>
                  </div>
                  <span className="status">
                    {project.transcriptStatus === "ready" ? "con subtítulos" : "sin transcribir"}
                  </span>
                </a>
              ))}
            </div>
          )}
        </section>
      </div>
    </main>
  );
}
