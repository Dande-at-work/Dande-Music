-- Phase 3C (Upgrade): Friendship-specific cumulative Together Hours for Dande Music.
-- Strictly separate from playback history (profiles.current_track / friend_taste_snapshots).
-- Prevents forged totals, duplicate segments, non-friend writes, and overlapping sessions.
-- NOTE: Do NOT execute automatically; review and run manually in Supabase SQL Editor.

create table if not exists public.friendship_together_hours (
  user_low uuid not null references public.profiles(id) on delete cascade,
  user_high uuid not null references public.profiles(id) on delete cascade,
  total_ms bigint not null default 0 check (total_ms >= 0),
  session_count integer not null default 0 check (session_count >= 0),
  updated_at timestamptz not null default now(),
  primary key (user_low, user_high),
  constraint fth_pair_ordered check (user_low < user_high)
);

create table if not exists public.together_listening_segments (
  segment_id uuid primary key,
  user_low uuid not null references public.profiles(id) on delete cascade,
  user_high uuid not null references public.profiles(id) on delete cascade,
  room_code text not null check (char_length(btrim(room_code)) between 1 and 32),
  reported_by uuid not null references public.profiles(id) on delete cascade,
  started_at timestamptz not null,
  ended_at timestamptz not null,
  duration_ms bigint not null check (duration_ms > 0 and duration_ms <= 600000),
  created_at timestamptz not null default now(),
  constraint tls_pair_ordered check (user_low < user_high),
  constraint tls_window_valid check (
    ended_at > started_at
    and ended_at <= started_at + interval '10 minutes'
  )
);

create index if not exists idx_tls_pair_range
  on public.together_listening_segments (user_low, user_high, started_at, ended_at);

-- Strict least-privilege grants: clients can ONLY read their own friendship totals.
-- Direct INSERT / UPDATE / DELETE on both tables are revoked so forged client totals are impossible.
revoke all on table public.friendship_together_hours from public, anon, authenticated;
grant select on table public.friendship_together_hours to authenticated;

revoke all on table public.together_listening_segments from public, anon, authenticated;

alter table public.friendship_together_hours enable row level security;
alter table public.together_listening_segments enable row level security;

drop policy if exists "fth_select_accepted_friend" on public.friendship_together_hours;
create policy "fth_select_accepted_friend"
  on public.friendship_together_hours for select
  to authenticated
  using (
    (auth.uid() = user_low or auth.uid() = user_high)
    and exists (
      select 1 from public.friendships f
      where f.status = 'accepted'
        and (
          (f.requester_id = user_low and f.addressee_id = user_high)
          or (f.addressee_id = user_low and f.requester_id = user_high)
        )
    )
  );

-- No client SELECT/INSERT/UPDATE/DELETE policies on together_listening_segments (RPC-only).

-- Server-authoritative RPC for recording an idempotent, non-overlapping shared listening segment.
-- NOTE: Cryptographic proof of simultaneous audio playback requires Listen Together server
-- attestation; this RPC prevents direct total tampering, duplicates, overlaps, future dates,
-- non-friend writes, and oversized single-segment claims.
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
  v_caller uuid := auth.uid();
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

  -- Verify accepted friendship in either direction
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

  -- Serialize concurrent writes from both friends' devices for this friendship pair
  perform pg_advisory_xact_lock(hashtext(v_low::text || ':' || v_high::text));

  -- 1. Idempotent deduplication by segment_id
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

  -- 2. Overlap prevention across both friends and across rooms for the same pair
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

  -- 3. Record segment and atomically increment authoritative total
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

do $$
begin
  if not exists (
    select 1 from pg_publication_tables
    where pubname = 'supabase_realtime'
      and schemaname = 'public'
      and tablename = 'friendship_together_hours'
  ) then
    alter publication supabase_realtime add table public.friendship_together_hours;
  end if;
end $$;
