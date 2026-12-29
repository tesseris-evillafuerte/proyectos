alter table projects add column if not exists generate_subtitles boolean not null default false;
alter table projects add column if not exists generate_clips boolean not null default false;
alter table projects add column if not exists auto_job_status text not null default 'idle';
alter table projects add column if not exists auto_job_note text;
