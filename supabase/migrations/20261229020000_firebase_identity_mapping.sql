-- STAGED MIGRATION — DO NOT APPLY LIVE UNTIL PREREQUISITES ARE COMPLETED.
--
-- Purpose: Safe, non-destructive Firebase Third-Party Auth integration with Dande Music's
-- existing UUID-based Supabase social schema (profiles, friendships, direct_messages,
-- music_statuses, friend_taste_snapshots, friendship_together_hours,
-- together_listening_segments, room_memberships).
--
-- Existing production data preserved (checked 2026-12-29):
--   profiles (3), friendships (1), music_statuses (1).
--   All existing UUID foreign keys and records stay intact — zero UUID rewrites.
--
-- REQUIRED DASHBOARD PREREQUISITES BEFORE RUNNING THIS MIGRATION:
--   1. Supabase Dashboard -> Authentication -> Sign In / Providers -> Third-Party Auth:
--      Add Firebase Auth integration for project ID: `dande-music` (191292565721).
--   2. Firebase project `dande-music`:
--      Ensure every Firebase user carries custom claim `{ "role": "authenticated" }`.
--      - Spark / Free Tier (default): Deploy the `assign-firebase-role` Supabase Edge Function
--        (with `FIREBASE_SERVICE_ACCOUNT_JSON` secret scoped to `roles/firebaseauth.admin`) and
--        backfill any pre-existing users with `functions/backfill_role_claim.js`.
--      - Blaze / Identity Platform (optional alternative): Deploy `beforeUserCreated` /
--        `beforeUserSignedIn` or async `onCreate` Cloud Functions.
--      Without this claim, Supabase assigns the `anon` Postgres role.
--   3. Firebase OAuth setup:
--      Configure Web + Android OAuth client IDs (debug + release SHA-1 / SHA-256) and pass
--      `GOOGLE_WEB_CLIENT_ID` into Gradle / GitHub Actions.
--   4. Decide `profiles_id_fkey`:
--      `public.profiles.id` currently references `auth.users(id)`. For newly created Firebase-only
--      profiles (which do not have a row in `auth.users`), you must explicitly approve dropping
--      `profiles_id_fkey` below (existing rows in `profiles` remain intact and protected by RLS).

-- ============================================================================
-- 1. Identity mapping table (Firebase UID -> existing/new Supabase UUID)
-- ============================================================================
create table if not exists public.user_identities (
  profile_id uuid primary key references public.profiles(id) on delete cascade,
  firebase_uid text not null,
  firebase_issuer text not null default 'https://securetoken.google.com/dande-music',
  created_at timestamptz not null default now(),
  linked_at timestamptz not null default now(),
  constraint ui_unique_issuer_uid unique (firebase_issuer, firebase_uid),
  constraint ui_firebase_uid_format check (firebase_uid ~ '^[A-Za-z0-9_-]{6,128}$'),
  constraint ui_firebase_issuer_valid check (
    firebase_issuer = 'https://securetoken.google.com/dande-music'
  )
);

create index if not exists idx_user_identities_firebase_uid
  on public.user_identities (firebase_uid);

revoke all on table public.user_identities from public, anon, authenticated;
grant select on table public.user_identities to authenticated;

alter table public.user_identities enable row level security;

-- Owner can read only their own mapping (verified strictly via JWT iss + sub).
-- Zero client INSERT / UPDATE / DELETE policies; mappings are created ONLY via trusted RPC/server.
drop policy if exists "ui_select_own_firebase_identity" on public.user_identities;
create policy "ui_select_own_firebase_identity"
  on public.user_identities for select
  to authenticated
  using (
    (auth.jwt() ->> 'iss') = firebase_issuer
    and (auth.jwt() ->> 'aud') = 'dande-music'
    and (auth.jwt() ->> 'sub') = firebase_uid
  );

-- ============================================================================
-- 2. Non-exposed dual-auth identity resolver (Firebase JWT OR legacy Supabase Auth)
-- ============================================================================
create schema if not exists private;

create or replace function private.current_profile_id()
returns uuid
language plpgsql
stable
security definer
set search_path = public, pg_temp
as $$
declare
  v_claims jsonb := auth.jwt();
  v_iss text := v_claims ->> 'iss';
  v_aud text := v_claims ->> 'aud';
  v_sub text := v_claims ->> 'sub';
  v_profile_id uuid;
begin
  if v_claims is null or v_sub is null or v_sub = '' then
    return null;
  end if;

  -- Firebase Third-Party Auth token: verify issuer AND audience, then resolve UUID strictly from mapping table.
  -- Never trusts a client-supplied Firebase UID.
  if v_iss = 'https://securetoken.google.com/dande-music' and v_aud = 'dande-music' then
    select ui.profile_id into v_profile_id
    from public.user_identities ui
    where ui.firebase_issuer = v_iss
      and ui.firebase_uid = v_sub
    limit 1;
    return v_profile_id;
  end if;

  -- Explicit issuer allowlist prevents cross-issuer `sub` collisions if other OIDC providers are added later.
  if v_iss = 'https://jrshskcdfajokdhhubap.supabase.co/auth/v1' or v_iss = 'supabase' then
    return auth.uid();
  end if;

  return null;
end;
$$;

revoke all on function private.current_profile_id() from public, anon;
grant execute on function private.current_profile_id() to authenticated;

-- ============================================================================
-- 3. Authenticated mapping lookup/provision RPC (no auto-linking by email/phone!)
-- ============================================================================
-- Approved for Firebase-only profile creation (all child-table FKs to public.profiles(id) preserved).
alter table public.profiles drop constraint if exists profiles_id_fkey;

create or replace function public.resolve_or_create_firebase_profile()
returns uuid
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_claims jsonb := auth.jwt();
  v_iss text := v_claims ->> 'iss';
  v_aud text := v_claims ->> 'aud';
  v_sub text := v_claims ->> 'sub';
  v_role text := v_claims ->> 'role';
  v_profile_id uuid;
  v_base_handle text;
  v_default_handle text;
  v_display_name text;
  v_attempt integer := 0;
  v_constraint text;
begin
  if v_claims is null or v_role is distinct from 'authenticated' then
    raise exception 'Authenticated role claim required' using errcode = '42501';
  end if;

  if v_iss is distinct from 'https://securetoken.google.com/dande-music'
     or v_aud is distinct from 'dande-music'
     or v_sub is null
     or v_sub = '' then
    raise exception 'Valid Firebase ID token (iss+aud) for dande-music required' using errcode = '42501';
  end if;

  -- Serialize concurrent first-time requests for the same Firebase UID.
  perform pg_advisory_xact_lock(hashtext(v_iss || ':' || v_sub));

  select ui.profile_id into v_profile_id
  from public.user_identities ui
  where ui.firebase_issuer = v_iss
    and ui.firebase_uid = v_sub
  limit 1;

  if v_profile_id is not null then
    return v_profile_id;
  end if;

  -- Never auto-link to an existing Supabase profile by email or phone number.
  -- Create a fresh UUID identity for this verified Firebase user.
  v_profile_id := gen_random_uuid();
  v_base_handle := 'u_' || substring(md5(v_sub) from 1 for 12);
  v_default_handle := v_base_handle;
  v_display_name := left(coalesce(nullif(btrim(v_claims ->> 'name'), ''), 'Dande Listener'), 80);

  loop
    while exists (
      select 1 from public.profiles p where lower(p.username) = lower(v_default_handle)
    ) loop
      v_attempt := v_attempt + 1;
      if v_attempt >= 8 then
        raise exception 'Could not allocate unique username for Firebase profile' using errcode = '23505';
      end if;
      v_default_handle :=
        v_base_handle || '_' || substring(md5(gen_random_uuid()::text) from 1 for 4);
    end loop;

    begin
      insert into public.profiles (id, username, display_name, last_seen)
      values (v_profile_id, v_default_handle, v_display_name, now());
      exit;
    exception when unique_violation then
      get stacked diagnostics v_constraint = constraint_name;
      if v_constraint is not null and v_constraint not like '%username%' then
        raise;
      end if;
      v_attempt := v_attempt + 1;
      if v_attempt >= 8 then
        raise;
      end if;
      v_default_handle :=
        v_base_handle || '_' || substring(md5(gen_random_uuid()::text) from 1 for 4);
    end;
  end loop;

  insert into public.user_identities (profile_id, firebase_uid, firebase_issuer)
  values (v_profile_id, v_sub, v_iss);

  return v_profile_id;
end;
$$;

revoke all on function public.resolve_or_create_firebase_profile() from public, anon;
grant execute on function public.resolve_or_create_firebase_profile() to authenticated;

-- ============================================================================
-- 4. Dual-compatible RLS policies using private.current_profile_id()
--    (Identical authorization rules — zero weakening of RLS!)
-- ============================================================================

-- profiles
drop policy if exists "profiles_insert_own" on public.profiles;
create policy "profiles_insert_own"
  on public.profiles for insert
  to authenticated
  with check (private.current_profile_id() = id);

drop policy if exists "profiles_update_own" on public.profiles;
create policy "profiles_update_own"
  on public.profiles for update
  to authenticated
  using (private.current_profile_id() = id)
  with check (private.current_profile_id() = id);

drop policy if exists "profiles_delete_own" on public.profiles;
create policy "profiles_delete_own"
  on public.profiles for delete
  to authenticated
  using (private.current_profile_id() = id);

-- friendships
drop policy if exists "friendships_select_involved" on public.friendships;
create policy "friendships_select_involved"
  on public.friendships for select
  to authenticated
  using (private.current_profile_id() = requester_id or private.current_profile_id() = addressee_id);

drop policy if exists "friendships_insert_requester" on public.friendships;
create policy "friendships_insert_requester"
  on public.friendships for insert
  to authenticated
  with check (private.current_profile_id() = requester_id);

drop policy if exists "friendships_update_involved" on public.friendships;
create policy "friendships_update_involved"
  on public.friendships for update
  to authenticated
  using (private.current_profile_id() = requester_id or private.current_profile_id() = addressee_id)
  with check (private.current_profile_id() = requester_id or private.current_profile_id() = addressee_id);

drop policy if exists "friendships_delete_involved" on public.friendships;
create policy "friendships_delete_involved"
  on public.friendships for delete
  to authenticated
  using (private.current_profile_id() = requester_id or private.current_profile_id() = addressee_id);

-- direct_messages
drop policy if exists "direct_messages_select_involved" on public.direct_messages;
create policy "direct_messages_select_involved"
  on public.direct_messages for select
  to authenticated
  using (private.current_profile_id() = sender_id or private.current_profile_id() = receiver_id);

drop policy if exists "direct_messages_insert_sender" on public.direct_messages;
create policy "direct_messages_insert_sender"
  on public.direct_messages for insert
  to authenticated
  with check (private.current_profile_id() = sender_id);

drop policy if exists "direct_messages_update_receiver" on public.direct_messages;
create policy "direct_messages_update_receiver"
  on public.direct_messages for update
  to authenticated
  using (private.current_profile_id() = receiver_id or private.current_profile_id() = sender_id)
  with check (private.current_profile_id() = receiver_id or private.current_profile_id() = sender_id);

-- music_statuses
drop policy if exists "music_statuses_select_self_or_friend" on public.music_statuses;
create policy "music_statuses_select_self_or_friend"
  on public.music_statuses for select
  to authenticated
  using (
    private.current_profile_id() = user_id
    or (
      expires_at > now()
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = private.current_profile_id() and f.addressee_id = music_statuses.user_id)
            or (f.addressee_id = private.current_profile_id() and f.requester_id = music_statuses.user_id)
          )
      )
    )
  );

drop policy if exists "music_statuses_insert_own" on public.music_statuses;
create policy "music_statuses_insert_own"
  on public.music_statuses for insert
  to authenticated
  with check (private.current_profile_id() = user_id);

drop policy if exists "music_statuses_update_own" on public.music_statuses;
create policy "music_statuses_update_own"
  on public.music_statuses for update
  to authenticated
  using (private.current_profile_id() = user_id)
  with check (private.current_profile_id() = user_id);

drop policy if exists "music_statuses_delete_own" on public.music_statuses;
create policy "music_statuses_delete_own"
  on public.music_statuses for delete
  to authenticated
  using (private.current_profile_id() = user_id);

-- friend_taste_snapshots helper + policies
create or replace function private.is_current_user_taste_opted_in()
returns boolean
language sql
stable
security definer
set search_path = public, pg_temp
as $$
  select coalesce(
    (select s.opted_in from public.friend_taste_snapshots s where s.user_id = private.current_profile_id()),
    false
  );
$$;

revoke all on function private.is_current_user_taste_opted_in() from public, anon;
grant execute on function private.is_current_user_taste_opted_in() to authenticated;

drop policy if exists "fts_select_own_or_mutual_friend" on public.friend_taste_snapshots;
create policy "fts_select_own_or_mutual_friend"
  on public.friend_taste_snapshots for select
  to authenticated
  using (
    private.current_profile_id() = user_id
    or (
      opted_in = true
      and private.is_current_user_taste_opted_in() = true
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = private.current_profile_id() and f.addressee_id = friend_taste_snapshots.user_id)
            or (f.addressee_id = private.current_profile_id() and f.requester_id = friend_taste_snapshots.user_id)
          )
      )
    )
  );

drop policy if exists "fts_insert_own" on public.friend_taste_snapshots;
create policy "fts_insert_own"
  on public.friend_taste_snapshots for insert
  to authenticated
  with check (private.current_profile_id() = user_id);

drop policy if exists "fts_update_own" on public.friend_taste_snapshots;
create policy "fts_update_own"
  on public.friend_taste_snapshots for update
  to authenticated
  using (private.current_profile_id() = user_id)
  with check (private.current_profile_id() = user_id);

drop policy if exists "fts_delete_own" on public.friend_taste_snapshots;
create policy "fts_delete_own"
  on public.friend_taste_snapshots for delete
  to authenticated
  using (private.current_profile_id() = user_id);

-- friendship_together_hours
drop policy if exists "fth_select_accepted_friend" on public.friendship_together_hours;
create policy "fth_select_accepted_friend"
  on public.friendship_together_hours for select
  to authenticated
  using (
    (private.current_profile_id() = user_low or private.current_profile_id() = user_high)
    and exists (
      select 1 from public.friendships f
      where f.status = 'accepted'
        and (
          (f.requester_id = user_low and f.addressee_id = user_high)
          or (f.addressee_id = user_low and f.requester_id = user_high)
        )
    )
  );

-- room_memberships
drop policy if exists "rm_select_self_or_accepted_friend" on public.room_memberships;
create policy "rm_select_self_or_accepted_friend"
  on public.room_memberships for select
  to authenticated
  using (
    private.current_profile_id() = user_id
    or (
      expires_at > now()
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = private.current_profile_id() and f.addressee_id = room_memberships.user_id)
            or (f.addressee_id = private.current_profile_id() and f.requester_id = room_memberships.user_id)
          )
      )
    )
  );

drop policy if exists "rm_insert_own" on public.room_memberships;
create policy "rm_insert_own"
  on public.room_memberships for insert
  to authenticated
  with check (private.current_profile_id() = user_id);

drop policy if exists "rm_update_own" on public.room_memberships;
create policy "rm_update_own"
  on public.room_memberships for update
  to authenticated
  using (private.current_profile_id() = user_id)
  with check (private.current_profile_id() = user_id);

drop policy if exists "rm_delete_own" on public.room_memberships;
create policy "rm_delete_own"
  on public.room_memberships for delete
  to authenticated
  using (private.current_profile_id() = user_id);

-- record_together_segment RPC: only swap auth.uid() -> private.current_profile_id()
-- (ALL duration, overlap, dedup, future-date, and accepted-friend checks preserved verbatim.)
create or replace function public.record_together_segment(
  p_segment_id uuid,
  p_friend_id uuid,
  p_room_code text,
  p_started_at timestamptz,
  p_ended_at timestamptz
)
returns jsonb
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_caller uuid := private.current_profile_id();
  v_low uuid;
  v_high uuid;
  v_clean_room text := btrim(coalesce(p_room_code, ''));
  v_delta_ms bigint;
  v_is_friend boolean;
  v_overlaps boolean;
  v_total_ms bigint;
  v_sessions integer;
begin
  if v_caller is null then
    raise exception 'Authentication required' using errcode = '42501';
  end if;

  if p_segment_id is null or p_friend_id is null or p_friend_id = v_caller then
    raise exception 'Invalid segment parameters' using errcode = '22023';
  end if;

  if char_length(v_clean_room) not between 1 and 32 then
    raise exception 'room_code must be 1..32 characters' using errcode = '22023';
  end if;

  if p_started_at is null or p_ended_at is null or p_ended_at <= p_started_at then
    raise exception 'ended_at must be after started_at' using errcode = '22023';
  end if;

  if p_ended_at > (now() + interval '30 seconds') then
    raise exception 'ended_at cannot be in the future' using errcode = '22023';
  end if;

  v_delta_ms := floor(extract(epoch from (p_ended_at - p_started_at)) * 1000)::bigint;
  if v_delta_ms <= 0 or v_delta_ms > 600000 then
    raise exception 'Segment duration must be between 1 and 600000 ms' using errcode = '22023';
  end if;

  if v_caller::text < p_friend_id::text then
    v_low := v_caller;
    v_high := p_friend_id;
  else
    v_low := p_friend_id;
    v_high := v_caller;
  end if;

  select exists (
    select 1 from public.friendships f
    where f.status = 'accepted'
      and (
        (f.requester_id = v_low and f.addressee_id = v_high)
        or (f.addressee_id = v_low and f.requester_id = v_high)
      )
  ) into v_is_friend;

  if not v_is_friend then
    raise exception 'Accepted friendship required to record Together Hours' using errcode = '42501';
  end if;

  perform pg_advisory_xact_lock(hashtext(v_low::text || ':' || v_high::text));

  if exists (
    select 1 from public.together_listening_segments s
    where s.segment_id = p_segment_id
  ) then
    select coalesce(t.total_ms, 0), coalesce(t.session_count, 0)
      into v_total_ms, v_sessions
    from public.friendship_together_hours t
    where t.user_low = v_low and t.user_high = v_high;

    return jsonb_build_object(
      'status', 'duplicate',
      'added_ms', 0,
      'total_ms', coalesce(v_total_ms, 0),
      'session_count', coalesce(v_sessions, 0)
    );
  end if;

  select exists (
    select 1 from public.together_listening_segments s
    where s.user_low = v_low
      and s.user_high = v_high
      and tstzrange(s.started_at, s.ended_at, '[)') && tstzrange(p_started_at, p_ended_at, '[)')
  ) into v_overlaps;

  if v_overlaps then
    select coalesce(t.total_ms, 0), coalesce(t.session_count, 0)
      into v_total_ms, v_sessions
    from public.friendship_together_hours t
    where t.user_low = v_low and t.user_high = v_high;

    return jsonb_build_object(
      'status', 'overlapped',
      'added_ms', 0,
      'total_ms', coalesce(v_total_ms, 0),
      'session_count', coalesce(v_sessions, 0)
    );
  end if;

  insert into public.together_listening_segments (
    segment_id, user_low, user_high, room_code, reported_by, started_at, ended_at, duration_ms
  ) values (
    p_segment_id, v_low, v_high, v_clean_room, v_caller, p_started_at, p_ended_at, v_delta_ms
  );

  insert into public.friendship_together_hours (
    user_low, user_high, total_ms, session_count, updated_at
  ) values (
    v_low, v_high, v_delta_ms, 1, now()
  )
  on conflict (user_low, user_high) do update
    set total_ms = public.friendship_together_hours.total_ms + excluded.total_ms,
        session_count = public.friendship_together_hours.session_count + 1,
        updated_at = now()
  returning total_ms, session_count into v_total_ms, v_sessions;

  return jsonb_build_object(
    'status', 'recorded',
    'added_ms', v_delta_ms,
    'total_ms', v_total_ms,
    'session_count', v_sessions
  );
end;
$$;

revoke all on function public.record_together_segment(uuid, uuid, text, timestamptz, timestamptz) from public, anon;
grant execute on function public.record_together_segment(uuid, uuid, text, timestamptz, timestamptz) to authenticated;
