create table if not exists projects (
  id uuid primary key,
  owner text not null,
  title text not null,
  status text not null default 'uploading',
  source_name text,
  mime text,
  size_bytes bigint,
  duration_sec double precision,
  width integer,
  height integer,
  language text not null default 'es',
  transcript_status text not null default 'idle',
  transcript_error text,
  source_object_id uuid,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists cues (
  id uuid primary key,
  project_id uuid not null references projects(id) on delete cascade,
  start_sec double precision not null,
  end_sec double precision not null,
  text text not null,
  sort_order integer not null
);

create table if not exists clips (
  id uuid primary key,
  project_id uuid not null references projects(id) on delete cascade,
  owner text not null,
  title text not null,
  start_sec double precision not null,
  end_sec double precision not null,
  burn_subtitles boolean not null default false,
  status text not null default 'pending',
  error text,
  mime text,
  size_bytes bigint,
  object_id uuid,
  created_at timestamptz not null default now()
);

create table if not exists media_objects (
  id uuid primary key,
  owner text not null,
  project_id uuid,
  kind text not null,
  mime text not null,
  size_bytes bigint not null default 0,
  chunk_count integer not null default 0,
  created_at timestamptz not null default now()
);

create table if not exists media_chunks (
  object_id uuid not null references media_objects(id) on delete cascade,
  idx integer not null,
  data bytea not null,
  primary key (object_id, idx)
);

create index if not exists projects_owner_idx on projects (owner, updated_at desc);
create index if not exists cues_project_idx on cues (project_id, sort_order);
create index if not exists clips_project_idx on clips (project_id, created_at desc);
