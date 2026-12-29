export function LoadBars({
  read,
  transcript,
  transcriptLabel,
  clipStatus,
  error,
}: {
  read: number;
  transcript: number | null;
  transcriptLabel: string;
  clipStatus: string;
  error?: string;
}) {
  return (
    <div className="load-bars">
      <p className="muted">Lectura del video · {read}%</p>
      <div className="progress" aria-label="Lectura del video">
        <span style={{ width: `${read}%` }} />
      </div>
      <p className="muted">
        Transcripción · {transcript == null ? "No se pidió" : transcriptLabel || `${transcript}%`}
      </p>
      <div className="progress" aria-label="Transcripción">
        <span style={{ width: `${transcript ?? 0}%` }} />
      </div>
      {clipStatus ? <p className="note">{clipStatus}</p> : null}
      {error ? <p className="error">{error}</p> : null}
    </div>
  );
}
