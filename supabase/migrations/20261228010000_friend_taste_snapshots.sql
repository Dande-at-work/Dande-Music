-- Phase 3A: Compact aggregate-only taste snapshots for Music Soulmates (mutual opt-in).
-- Never stores raw listening events or timestamps.
-- NOTE: Do NOT execute automatically; review and run manually in Supabase SQL Editor.

-- Non-exposed private schema (NOT listed in PostgREST db_schemas / RPC surface).
create schema if not exists private;
revoke all on schema private from public;
revoke all on schema private from anon;

create table if not exists public.friend_taste_snapshots (
  user_id uuid primary key references public.profiles(id) on delete cascade,
  opted_in boolean not null default false,
  window_days integer not null default 30 check (window_days = 30),
  total_plays integer not null default 0 check (total_plays >= 0),
  artist_weights jsonb not null default '{}'::jsonb,
  genre_weights jsonb not null default '{}'::jsonb,
  track_weights jsonb not null default '{}'::jsonb,
  top_tracks jsonb not null default '[]'::jsonb,
  updated_at timestamptz not null default now(),
  constraint fts_json_types_valid check (
    jsonb_typeof(artist_weights) = 'object'
    and jsonb_typeof(genre_weights) = 'object'
    and jsonb_typeof(track_weights) = 'object'
    and jsonb_typeof(top_tracks) = 'array'
  ),
  constraint fts_top_tracks_capped check (jsonb_array_length(top_tracks) <= 30),
  -- Hard total JSON payload size cap (~32 KB) to prevent storage/bandwidth abuse.
  constraint fts_payload_size_limit check (
    pg_column_size(artist_weights)
    + pg_column_size(genre_weights)
    + pg_column_size(track_weights)
    + pg_column_size(top_tracks) <= 32768
  )
);

-- Server-side validation trigger for entry counts, finite non-negative weights,
-- and top_tracks item field integrity.
create or replace function public.validate_and_touch_fts()
returns trigger
language plpgsql
security invoker
as $$
declare
  k text;
  v jsonb;
  num_val double precision;
  item jsonb;
  item_id text;
  item_title text;
begin
  new.updated_at := now();

  -- Enforce max entry counts per weight map
  if (select count(*) from jsonb_object_keys(new.artist_weights)) > 50 then
    raise exception 'artist_weights cannot exceed 50 entries' using errcode = '22023';
  end if;
  if (select count(*) from jsonb_object_keys(new.genre_weights)) > 40 then
    raise exception 'genre_weights cannot exceed 40 entries' using errcode = '22023';
  end if;
  if (select count(*) from jsonb_object_keys(new.track_weights)) > 50 then
    raise exception 'track_weights cannot exceed 50 entries' using errcode = '22023';
  end if;

  -- Validate every weight map value is a finite non-negative JSON number
  for k, v in
    select key, value from jsonb_each(new.artist_weights)
    union all
    select key, value from jsonb_each(new.genre_weights)
    union all
    select key, value from jsonb_each(new.track_weights)
  loop
    if jsonb_typeof(v) <> 'number' then
      raise exception 'weight for key "%" must be a number', k using errcode = '22023';
    end if;
    num_val := (v::text)::double precision;
    if num_val < 0 or num_val > 1000000 or num_val = 'NaN'::double precision or num_val = 'Infinity'::double precision then
      raise exception 'weight for key "%" must be finite and between 0 and 1000000', k using errcode = '22023';
    end if;
  end loop;

  -- Validate every top_tracks entry is an object with non-blank id and title within safe limits
  for item in select value from jsonb_array_elements(new.top_tracks) loop
    if jsonb_typeof(item) <> 'object' then
      raise exception 'top_tracks entries must be JSON objects' using errcode = '22023';
    end if;
    item_id := item ->> 'id';
    item_title := item ->> 'title';
    if item_id is null or char_length(btrim(item_id)) not between 1 and 64 then
      raise exception 'top_tracks item id must be 1..64 characters' using errcode = '22023';
    end if;
    if item_title is null or char_length(btrim(item_title)) not between 1 and 200 then
      raise exception 'top_tracks item title must be 1..200 characters' using errcode = '22023';
    end if;
  end loop;

  return new;
end;
$$;

drop trigger if exists trg_fts_updated_at on public.friend_taste_snapshots;
drop trigger if exists trg_fts_validate_and_touch on public.friend_taste_snapshots;
create trigger trg_fts_validate_and_touch
  before insert or update on public.friend_taste_snapshots
  for each row
  execute function public.validate_and_touch_fts();

-- Zero-argument private SECURITY DEFINER helper: ONLY checks auth.uid(), never accepts
-- arbitrary target_uid, and lives in the non-exposed `private` schema (not callable via PostgREST RPC).
create or replace function private.is_current_user_taste_opted_in()
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select coalesce(
    (select s.opted_in from public.friend_taste_snapshots s where s.user_id = auth.uid()),
    false
  );
$$;

-- Permissions: authenticated needs USAGE on private + EXECUTE on the zero-arg helper
-- strictly so PostgreSQL can evaluate the RLS policy expression. PostgREST does not expose `private`.
revoke all on function private.is_current_user_taste_opted_in() from public;
revoke all on function private.is_current_user_taste_opted_in() from anon;
grant usage on schema private to authenticated;
grant execute on function private.is_current_user_taste_opted_in() to authenticated;

-- Explicit least-privilege table grants alongside RLS
revoke all on table public.friend_taste_snapshots from anon;
revoke all on table public.friend_taste_snapshots from authenticated;
grant select, insert, update, delete on table public.friend_taste_snapshots to authenticated;

alter table public.friend_taste_snapshots enable row level security;

-- SELECT: Owner reads own row; accepted friends (both directions) read ONLY when BOTH opted in.
drop policy if exists "fts_select_owner_or_mutual_friend" on public.friend_taste_snapshots;
create policy "fts_select_owner_or_mutual_friend"
  on public.friend_taste_snapshots for select
  to authenticated
  using (
    auth.uid() = user_id
    or (
      opted_in = true
      and private.is_current_user_taste_opted_in() = true
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = auth.uid() and f.addressee_id = friend_taste_snapshots.user_id)
            or (f.addressee_id = auth.uid() and f.requester_id = friend_taste_snapshots.user_id)
          )
      )
    )
  );

-- INSERT / UPDATE / DELETE: Owner only
drop policy if exists "fts_insert_own" on public.friend_taste_snapshots;
create policy "fts_insert_own"
  on public.friend_taste_snapshots for insert
  to authenticated
  with check (auth.uid() = user_id);

drop policy if exists "fts_update_own" on public.friend_taste_snapshots;
create policy "fts_update_own"
  on public.friend_taste_snapshots for update
  to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "fts_delete_own" on public.friend_taste_snapshots;
create policy "fts_delete_own"
  on public.friend_taste_snapshots for delete
  to authenticated
  using (auth.uid() = user_id);
