import { sql } from "./db";
import { STORE_CHUNK_BYTES } from "./limits";
import { newId } from "./ids";

export type MediaObject = {
  id: string;
  owner: string;
  project_id: string | null;
  kind: string;
  mime: string;
  size_bytes: string | number;
  chunk_count: number;
};

function asBuffer(data: unknown): Buffer {
  if (Buffer.isBuffer(data)) return data;
  if (data instanceof Uint8Array) return Buffer.from(data);
  if (typeof data === "string") return Buffer.from(data, "binary");
  throw new Error("chunk inválido");
}

export async function createMediaObject(input: {
  owner: string;
  projectId: string | null;
  kind: string;
  mime: string;
}): Promise<string> {
  const id = newId();
  await sql(
    `insert into media_objects (id, owner, project_id, kind, mime, size_bytes, chunk_count)
     values ($1, $2, $3, $4, $5, 0, 0)`,
    [id, input.owner, input.projectId, input.kind, input.mime],
  );
  return id;
}

export async function appendMediaBytes(objectId: string, owner: string, bytes: Buffer): Promise<number> {
  const rows = await sql<MediaObject>(
    "select * from media_objects where id = $1 and owner = $2",
    [objectId, owner],
  );
  const object = rows[0];
  if (!object) throw new Error("archivo no encontrado");

  let offset = 0;
  let chunkCount = Number(object.chunk_count);
  let size = Number(object.size_bytes);

  if (chunkCount > 0) {
    const last = await sql<{ data: unknown }>(
      "select data from media_chunks where object_id = $1 and idx = $2",
      [objectId, chunkCount - 1],
    );
    const lastBuf = last[0] ? asBuffer(last[0].data) : Buffer.alloc(0);
    if (lastBuf.length < STORE_CHUNK_BYTES) {
      const space = STORE_CHUNK_BYTES - lastBuf.length;
      const take = bytes.subarray(0, Math.min(space, bytes.length));
      const merged = Buffer.concat([lastBuf, take]);
      await sql("update media_chunks set data = $1 where object_id = $2 and idx = $3", [
        merged,
        objectId,
        chunkCount - 1,
      ]);
      size += take.length;
      offset = take.length;
    }
  }

  const pending: Array<{ idx: number; data: Buffer }> = [];
  const flush = async () => {
    if (pending.length === 0) return;
    const values: unknown[] = [];
    const placeholders = pending.map((chunk, index) => {
      const base = index * 3;
      values.push(objectId, chunk.idx, chunk.data);
      return `($${base + 1}, $${base + 2}, $${base + 3})`;
    });
    await sql(`insert into media_chunks (object_id, idx, data) values ${placeholders.join(", ")}`, values);
    pending.length = 0;
  };

  while (offset < bytes.length) {
    const slice = bytes.subarray(offset, offset + STORE_CHUNK_BYTES);
    pending.push({ idx: chunkCount, data: Buffer.from(slice) });
    chunkCount += 1;
    size += slice.length;
    offset += slice.length;
    if (pending.length >= 8) await flush();
  }
  await flush();

  await sql("update media_objects set size_bytes = $1, chunk_count = $2 where id = $3 and owner = $4", [
    size,
    chunkCount,
    objectId,
    owner,
  ]);
  return size;
}

export async function readMediaObject(objectId: string, owner: string): Promise<Buffer> {
  const rows = await sql<MediaObject>(
    "select * from media_objects where id = $1 and owner = $2",
    [objectId, owner],
  );
  if (!rows[0]) throw new Error("archivo no encontrado");
  const chunks = await sql<{ data: unknown }>(
    "select data from media_chunks where object_id = $1 order by idx asc",
    [objectId],
  );
  return Buffer.concat(chunks.map((c) => asBuffer(c.data)));
}

export async function readMediaRange(
  objectId: string,
  owner: string,
  start: number,
  end: number,
): Promise<{ buffer: Buffer; size: number; mime: string }> {
  const rows = await sql<MediaObject>(
    "select * from media_objects where id = $1 and owner = $2",
    [objectId, owner],
  );
  const object = rows[0];
  if (!object) throw new Error("archivo no encontrado");
  const size = Number(object.size_bytes);
  const from = Math.max(0, start);
  const to = Math.min(size - 1, end);
  if (size === 0 || from > to) {
    return { buffer: Buffer.alloc(0), size, mime: object.mime };
  }
  const firstIdx = Math.floor(from / STORE_CHUNK_BYTES);
  const lastIdx = Math.floor(to / STORE_CHUNK_BYTES);
  const chunks = await sql<{ idx: number; data: unknown }>(
    "select idx, data from media_chunks where object_id = $1 and idx >= $2 and idx <= $3 order by idx asc",
    [objectId, firstIdx, lastIdx],
  );
  const joined = Buffer.concat(chunks.map((c) => asBuffer(c.data)));
  const sliceStart = from - firstIdx * STORE_CHUNK_BYTES;
  return {
    buffer: joined.subarray(sliceStart, sliceStart + (to - from + 1)),
    size,
    mime: object.mime,
  };
}

export async function deleteMediaObject(objectId: string, owner: string): Promise<void> {
  await sql("delete from media_objects where id = $1 and owner = $2", [objectId, owner]);
}

export async function replaceMediaBytes(input: {
  owner: string;
  projectId: string | null;
  kind: string;
  mime: string;
  bytes: Buffer;
  existingId?: string | null;
}): Promise<string> {
  if (input.existingId) {
    await deleteMediaObject(input.existingId, input.owner);
  }
  const id = await createMediaObject({
    owner: input.owner,
    projectId: input.projectId,
    kind: input.kind,
    mime: input.mime,
  });
  await appendMediaBytes(id, input.owner, input.bytes);
  return id;
}
