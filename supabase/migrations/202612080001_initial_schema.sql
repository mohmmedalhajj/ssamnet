-- Sam Net (شبكة سام نت اللاسلكية) - Initial PostgreSQL Schema
-- Staging / Production-ready Migration 0001
-- All card numbers are strictly stored as TEXT to preserve leading zeros and long digits.

create extension if not exists "pgcrypto";

-- 1. Profiles (Customers & Staff)
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  full_name text not null check (char_length(trim(full_name)) >= 2),
  phone text,
  email text,
  account_status text not null default 'active' check (account_status in ('active', 'suspended', 'deleted_requested')),
  biometric_enrolled_hint boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- 2. Roles & Granular Permissions
create table if not exists public.roles (
  id uuid primary key default gen_random_uuid(),
  code text unique not null,
  name_ar text not null,
  is_owner boolean not null default false,
  created_at timestamptz not null default now()
);

create table if not exists public.permissions (
  id uuid primary key default gen_random_uuid(),
  section text not null check (section in (
    'dashboard', 'networks', 'packages', 'inventory',
    'orders', 'customers', 'team', 'reports', 'settings', 'audit'
  )),
  action text not null check (action in (
    'view', 'create', 'edit', 'delete', 'import', 'export', 'manage_prices'
  )),
  unique(section, action)
);

create table if not exists public.role_permissions (
  role_id uuid not null references public.roles(id) on delete cascade,
  permission_id uuid not null references public.permissions(id) on delete cascade,
  primary key (role_id, permission_id)
);

-- 3. Networks (Multi-tenant Network Isolation)
create table if not exists public.networks (
  id uuid primary key default gen_random_uuid(),
  name text not null check (char_length(trim(name)) >= 2),
  description text not null default '',
  status text not null default 'active' check (status in ('active', 'inactive', 'archived')),
  logo_storage_path text,
  primary_color_hex text not null default '#0B63F6',
  accent_color_hex text not null default '#E2A93B',
  login_portal_url text,
  play_store_url text,
  support_phone text,
  support_whatsapp text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.staff_assignments (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  role_id uuid not null references public.roles(id) on delete restrict,
  network_id uuid references public.networks(id) on delete cascade, -- NULL means global across all networks
  is_active boolean not null default true,
  assigned_by uuid references public.profiles(id),
  created_at timestamptz not null default now(),
  unique(user_id, role_id, network_id)
);

-- 4. Card Packages (Fئات الكروت)
create table if not exists public.card_packages (
  id uuid primary key default gen_random_uuid(),
  network_id uuid not null references public.networks(id) on delete restrict,
  name text not null check (char_length(trim(name)) >= 2),
  description text not null default '',
  price numeric(12,2) not null check (price > 0),
  currency text not null default 'YER',
  data_quota_label text not null default '',
  validity_label text not null default '',
  status text not null default 'active' check (status in ('active', 'inactive', 'archived')),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

-- 5. Orders & Payments
create table if not exists public.orders (
  id uuid primary key default gen_random_uuid(),
  order_number text unique not null,
  customer_id uuid not null references public.profiles(id) on delete restrict,
  network_id uuid not null references public.networks(id) on delete restrict,
  package_id uuid not null references public.card_packages(id) on delete restrict,
  quantity int not null default 1 check (quantity between 1 and 10),
  -- Authoritative server-snapshotted price so future package price changes do NOT mutate historical orders
  unit_price numeric(12,2) not null check (unit_price > 0),
  total_amount numeric(12,2) not null check (total_amount > 0),
  currency text not null default 'YER',
  status text not null default 'pending_payment' check (status in (
    'pending_payment', 'paid', 'delivering', 'completed', 'payment_failed', 'cancelled'
  )),
  idempotency_key text unique not null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

create table if not exists public.order_status_history (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references public.orders(id) on delete cascade,
  from_status text,
  to_status text not null,
  note text not null default '',
  actor_id uuid references public.profiles(id),
  created_at timestamptz not null default now()
);

create table if not exists public.payments (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references public.orders(id) on delete restrict,
  provider text not null check (provider in ('kuraimi_sandbox', 'kuraimi_live')),
  merchant_reference text unique not null,
  provider_tx_id text,
  amount numeric(12,2) not null check (amount > 0),
  currency text not null default 'YER',
  status text not null default 'initiated' check (status in ('initiated', 'verified', 'failed', 'cancelled')),
  idempotency_key text unique not null,
  raw_status_code text,
  verified_at timestamptz,
  created_at timestamptz not null default now()
);

-- 6. Inventory Cards & Import Batches
create table if not exists public.import_batches (
  id uuid primary key default gen_random_uuid(),
  network_id uuid not null references public.networks(id) on delete restrict,
  package_id uuid not null references public.card_packages(id) on delete restrict,
  file_name text not null,
  imported_by uuid not null references public.profiles(id),
  total_rows int not null default 0,
  accepted_rows int not null default 0,
  rejected_rows int not null default 0,
  sequence_gaps_count int not null default 0,
  created_at timestamptz not null default now()
);

create table if not exists public.inventory_cards (
  id uuid primary key default gen_random_uuid(),
  network_id uuid not null references public.networks(id) on delete restrict,
  package_id uuid not null references public.card_packages(id) on delete restrict,
  batch_id uuid references public.import_batches(id) on delete set null,
  -- Stored strictly as TEXT to preserve leading zeros and prevent scientific notation
  card_number text not null check (char_length(card_number) >= 4),
  card_pin text,
  serial_number text,
  status text not null default 'available' check (status in ('available', 'reserved', 'sold', 'cancelled')),
  reserved_order_id uuid references public.orders(id) on delete set null,
  sold_order_id uuid references public.orders(id) on delete set null,
  reserved_until timestamptz,
  sold_at timestamptz,
  created_at timestamptz not null default now(),
  unique(network_id, card_number)
);

-- 7. Notifications, Settings, and Immutable Audit Log
create table if not exists public.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references public.profiles(id) on delete cascade,
  title text not null,
  body text not null, -- Never store full card numbers or secrets here
  category text not null default 'order',
  is_read boolean not null default false,
  created_at timestamptz not null default now()
);

create table if not exists public.app_settings (
  key text primary key,
  value_json jsonb not null,
  updated_by uuid references public.profiles(id),
  updated_at timestamptz not null default now()
);

create table if not exists public.audit_logs (
  id uuid primary key default gen_random_uuid(),
  actor_id uuid references public.profiles(id),
  actor_role text not null,
  network_id uuid references public.networks(id),
  section text not null,
  action text not null,
  target_type text not null,
  target_id text not null,
  result text not null check (result in ('success', 'denied', 'failed')),
  details_json jsonb not null default '{}'::jsonb, -- Never store passwords, tokens, or full card numbers
  created_at timestamptz not null default now()
);

create index if not exists idx_inventory_available on public.inventory_cards(network_id, package_id, status) where status = 'available';
create index if not exists idx_orders_customer on public.orders(customer_id, created_at desc);
create index if not exists idx_orders_network on public.orders(network_id, created_at desc);
create index if not exists idx_audit_created on public.audit_logs(created_at desc);

-- 8. Permission Check Helper (Security Definer)
create or replace function public.has_permission(
  p_user_id uuid,
  p_section text,
  p_action text,
  p_network_id uuid default null
) returns boolean
language sql
stable
security definer
set search_path = public
as $$
  select exists (
    select 1
    from public.staff_assignments sa
    join public.roles r on r.id = sa.role_id
    left join public.role_permissions rp on rp.role_id = r.id
    left join public.permissions perm on perm.id = rp.permission_id
    where sa.user_id = p_user_id
      and sa.is_active = true
      and (sa.network_id is null or p_network_id is null or sa.network_id = p_network_id)
      and (
        r.is_owner = true
        or (perm.section = p_section and perm.action = p_action)
      )
  );
$$;

-- 9. Atomic Order Creation & Stock Reservation RPC (prevents double-selling under concurrency)
create or replace function public.create_order_atomic(
  p_network_id uuid,
  p_package_id uuid,
  p_quantity int,
  p_idempotency_key text
) returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  v_customer_id uuid := auth.uid();
  v_existing_order_id uuid;
  v_pkg record;
  v_net_status text;
  v_order_id uuid;
  v_order_num text;
  v_reserved_count int;
begin
  if v_customer_id is null then
    raise exception 'UNAUTHORIZED';
  end if;

  if p_quantity is null or p_quantity < 1 or p_quantity > 10 then
    raise exception 'INVALID_QUANTITY';
  end if;

  -- Idempotency check
  select id into v_existing_order_id
  from public.orders
  where idempotency_key = p_idempotency_key and customer_id = v_customer_id;

  if v_existing_order_id is not null then
    return v_existing_order_id;
  end if;

  -- Verify customer account active
  if not exists (
    select 1 from public.profiles where id = v_customer_id and account_status = 'active'
  ) then
    raise exception 'ACCOUNT_SUSPENDED';
  end if;

  -- Verify active network
  select status into v_net_status from public.networks where id = p_network_id;
  if v_net_status is distinct from 'active' then
    raise exception 'NETWORK_UNAVAILABLE';
  end if;

  -- Verify active package belonging strictly to the selected network
  select id, price, currency, status into v_pkg
  from public.card_packages
  where id = p_package_id and network_id = p_network_id;

  if v_pkg.id is null or v_pkg.status <> 'active' then
    raise exception 'PACKAGE_UNAVAILABLE';
  end if;

  -- Release expired reservations first
  update public.inventory_cards
  set status = 'available', reserved_order_id = null, reserved_until = null
  where status = 'reserved' and reserved_until < now();

  v_order_id := gen_random_uuid();
  v_order_num := 'SAM-' || to_char(now(), 'YYMMDD') || '-' || upper(substr(replace(v_order_id::text, '-', ''), 1, 6));

  insert into public.orders (
    id, order_number, customer_id, network_id, package_id,
    quantity, unit_price, total_amount, currency, status, idempotency_key
  ) values (
    v_order_id, v_order_num, v_customer_id, p_network_id, p_package_id,
    p_quantity, v_pkg.price, v_pkg.price * p_quantity, v_pkg.currency, 'pending_payment', p_idempotency_key
  );

  -- Lock exact quantity of available cards with FOR UPDATE SKIP LOCKED
  with picked as (
    select id
    from public.inventory_cards
    where network_id = p_network_id
      and package_id = p_package_id
      and status = 'available'
    order by created_at asc
    limit p_quantity
    for update skip locked
  )
  update public.inventory_cards ic
  set status = 'reserved',
      reserved_order_id = v_order_id,
      reserved_until = now() + interval '15 minutes'
  from picked
  where ic.id = picked.id;

  get diagnostics v_reserved_count = row_count;

  if v_reserved_count < p_quantity then
    raise exception 'OUT_OF_STOCK';
  end if;

  insert into public.order_status_history (order_id, from_status, to_status, note, actor_id)
  values (v_order_id, null, 'pending_payment', 'تم حجز المخزون بانتظار تأكيد الدفع', v_customer_id);

  return v_order_id;
end;
$$;
