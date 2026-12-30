-- Phase 1 (Final Completion): Short-lived authenticated room_memberships for raw room-code identity binding.
-- Purpose: Safely bind Listen Together room codes to authenticated Supabase user UUIDs for accepted friends
-- without trusting WebSocket display names. Completely separate from playback history and does NOT weaken
-- public.record_together_segment validation.

create table if not exists public.room_memberships (
  room_code text not null,
  user_id uuid not null references public.profiles(id) on delete cascade,
  expires_at timestamptz not null default (now() + interval '4 hours'),
  updated_at timestamptz not null default now(),
  primary key (room_code, user_id),
  constraint rm_room_code_valid check (
    room_code = upper(btrim(room_code))
    and char_length(room_code) between 1 and 32
  )
);

create index if not exists idx_room_memberships_user_id
  on public.room_memberships (user_id);

create index if not exists idx_room_memberships_expires_at
  on public.room_memberships (expires_at);

create index if not exists idx_room_memberships_room_active
  on public.room_memberships (room_code, expires_at);

-- Normalize room_code, enforce short-lived expiry bounds, update timestamp, and prune caller's own expired rows.
create or replace function public.trg_room_memberships_validate_fn()
returns trigger
language plpgsql
security definer
set search_path = public, pg_temp
as $$
begin
  new.room_code := upper(btrim(coalesce(new.room_code, '')));
  if char_length(new.room_code) not between 1 and 32 then
    raise exception 'room_code must be between 1 and 32 characters' using errcode = '22023';
  end if;

  if new.expires_at is null then
    new.expires_at := now() + interval '4 hours';
  end if;

  if new.expires_at <= now() then
    raise exception 'expires_at must be in the future' using errcode = '22023';
  end if;

  if new.expires_at > (now() + interval '6 hours') then
    raise exception 'room membership TTL cannot exceed 6 hours' using errcode = '22023';
  end if;

  new.updated_at := now();

  -- Opportunistic cleanup scoped strictly to the caller's own expired memberships.
  if tg_op = 'INSERT' then
    delete from public.room_memberships
    where user_id = new.user_id
      and expires_at <= now();
  end if;

  return new;
end;
$$;

drop trigger if exists trg_room_memberships_validate on public.room_memberships;
create trigger trg_room_memberships_validate
  before insert or update on public.room_memberships
  for each row
  execute function public.trg_room_memberships_validate_fn();

-- Optional maintenance helper inside non-exposed private schema for periodic cleanup.
create schema if not exists private;

create or replace function private.cleanup_expired_room_memberships()
returns integer
language plpgsql
security definer
set search_path = public, pg_temp
as $$
declare
  v_deleted integer := 0;
begin
  delete from public.room_memberships where expires_at <= now();
  get diagnostics v_deleted = row_count;
  return v_deleted;
end;
$$;

revoke all on function private.cleanup_expired_room_memberships() from public, anon, authenticated;

-- Strict least-privilege grants: deny anon completely, grant authenticated CRUD bounded by RLS.
revoke all on table public.room_memberships from public, anon, authenticated;
grant select, insert, update, delete on table public.room_memberships to authenticated;

alter table public.room_memberships enable row level security;

-- Read policy: owner can always see own rows; accepted friends (both directions) can see ONLY unexpired rows.
drop policy if exists "rm_select_self_or_accepted_friend" on public.room_memberships;
create policy "rm_select_self_or_accepted_friend"
  on public.room_memberships for select
  to authenticated
  using (
    auth.uid() = user_id
    or (
      expires_at > now()
      and exists (
        select 1 from public.friendships f
        where f.status = 'accepted'
          and (
            (f.requester_id = auth.uid() and f.addressee_id = room_memberships.user_id)
            or (f.addressee_id = auth.uid() and f.requester_id = room_memberships.user_id)
          )
      )
    )
  );

drop policy if exists "rm_insert_own" on public.room_memberships;
create policy "rm_insert_own"
  on public.room_memberships for insert
  to authenticated
  with check (auth.uid() = user_id);

drop policy if exists "rm_update_own" on public.room_memberships;
create policy "rm_update_own"
  on public.room_memberships for update
  to authenticated
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

drop policy if exists "rm_delete_own" on public.room_memberships;
create policy "rm_delete_own"
  on public.room_memberships for delete
  to authenticated
  using (auth.uid() = user_id);
