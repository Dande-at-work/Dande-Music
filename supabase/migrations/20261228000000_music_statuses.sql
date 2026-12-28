-- Phase 2A: Dedicated friends-only Music Status table for Dande Music.
-- Leaves public.profiles and its existing RLS policies completely untouched.
-- No restrictive DB enums: new client-side presets never require schema migrations.
-- NOTE: Do NOT run automatically; review and execute manually in Supabase SQL Editor.

create table if not exists public.music_statuses (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  status_text text not null,
  category text,
  emoji text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  expires_at timestamptz not null default (now() + interval '24 hours'),
  -- Explicit whitespace policy: no leading/trailing ASCII whitespace, no control whitespace
  -- (tab/LF/CR/VT/FF using chr()), and no consecutive ASCII spaces.
  constraint music_statuses_text_normalized
    check (
      status_text = btrim(status_text, ' ' || chr(9) || chr(10) || chr(13) || chr(11) || chr(12))
      and status_text !~ ('[' || chr(9) || chr(10) || chr(13) || chr(11) || chr(12) || ']')
      and position('  ' in status_text) = 0
    ),
  -- char_length() counts Unicode code points; matches Kotlin codePointCount(0, length).
  constraint music_statuses_text_len
    check (char_length(status_text) between 1 and 60),
  -- Enforces (updated_at, updated_at + 24h] as both default and hard maximum.
  constraint music_statuses_expiry_bounds
    check (expires_at > updated_at and expires_at <= updated_at + interval '24 hours')
);

-- Authoritative updated_at & expiry validation trigger.
-- Passing expires_at = NULL (or omitting on INSERT) assigns a fresh 24-hour expiry.
-- Explicitly supplied invalid expires_at values (<= now or > now + 24h) are rejected with 22023.
create or replace function public.set_music_statuses_updated_at()
returns trigger
language plpgsql
security invoker
as $$
begin
  new.updated_at := now();

  if tg_op = 'INSERT' then
    new.created_at := new.updated_at;
  end if;

  if new.expires_at is null then
    new.expires_at := new.updated_at + interval '24 hours';
  elsif new.expires_at <= new.updated_at then
    raise exception 'expires_at must be after current time'
      using errcode = '22023';
  elsif new.expires_at > (new.updated_at + interval '24 hours') then
    raise exception 'expires_at cannot exceed 24 hours from now'
      using errcode = '22023';
  end if;

  return new;
end;
$$;

drop trigger if exists trg_music_statuses_updated_at on public.music_statuses;
create trigger trg_music_statuses_updated_at
  before insert or update on public.music_statuses
  for each row
  execute function public.set_music_statuses_updated_at();

-- Index for expiry checks
create index if not exists idx_music_statuses_expires_at
  on public.music_statuses (expires_at);

-- Explicit role grants alongside RLS (deny anon; grant least required privileges to authenticated).
revoke all on table public.music_statuses from anon;
revoke all on table public.music_statuses from authenticated;
grant select, insert, update, delete on table public.music_statuses to authenticated;

-- Strict Row-Level Security
alter table public.music_statuses enable row level security;

-- SELECT: Owner always reads own row (including expired, for replace/clear).
-- Accepted friends (both friendship directions) read ONLY non-expired rows.
-- Non-friends, pending requests (incoming or outgoing), and anon callers are denied.
drop policy if exists "music_statuses_select_owner_or_friends" on public.music_statuses;
create policy "music_statuses_select_owner_or_friends"
  on public.music_statuses for select
  to authenticated
  using (
    auth.uid() = user_id
    or (
      expires_at > now()
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = auth.uid() and f.addressee_id = music_statuses.user_id)
            or (f.addressee_id = auth.uid() and f.requester_id = music_statuses.user_id)
          )
      )
    )
  );

-- INSERT / UPDATE / DELETE: Owner only
drop policy if exists "music_statuses_insert_own" on public.music_statuses;
create policy "music_statuses_insert_own"
  on public.music_statuses for insert
  to authenticated
  with check (auth.uid() = user_id);

drop policy if exists "music_statuses_update_own" on public.music_statuses;
create policy "music_statuses_update_own"
  on public.music_statuses for update
  to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "music_statuses_delete_own" on public.music_statuses;
create policy "music_statuses_delete_own"
  on public.music_statuses for delete
  to authenticated
  using (auth.uid() = user_id);

-- Realtime publication (client subscribes to INSERT and UPDATE ONLY; never DELETE).
do $$
begin
  if not exists (
    select 1
    from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'music_statuses'
  ) then
    alter publication supabase_realtime add table public.music_statuses;
  end if;
end $$;
