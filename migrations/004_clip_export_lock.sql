alter table clips add column if not exists export_lock text;
alter table clips add column if not exists export_lock_until timestamptz;
alter table clips add column if not exists export_parts_done integer not null default 0;
alter table clips add column if not exists export_parts_total integer not null default 0;

create table if not exists clip_export_parts (
  clip_id uuid not null references clips(id) on delete cascade,
  idx integer not null,
  object_id uuid not null,
  start_sec double precision not null,
  end_sec double precision not null,
  primary key (clip_id, idx)
);
