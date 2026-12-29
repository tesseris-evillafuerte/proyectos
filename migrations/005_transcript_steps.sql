alter table projects add column if not exists transcript_engine text;
alter table projects add column if not exists transcript_lock text;
alter table projects add column if not exists transcript_lock_until timestamptz;
alter table projects add column if not exists transcript_audio_object_id uuid;
alter table projects add column if not exists transcript_next_sec double precision not null default 0;
alter table projects add column if not exists transcript_duration_sec double precision;
alter table projects add column if not exists transcript_words text;
