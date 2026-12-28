alter table projects add column if not exists editor_settings text not null default '{}';
alter table projects add column if not exists overlay_object_id uuid;
alter table projects add column if not exists overlay_kind text;
alter table projects add column if not exists overlay_mime text;
alter table projects add column if not exists overlay_name text;
