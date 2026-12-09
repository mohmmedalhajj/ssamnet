-- Sam Net - Row Level Security (RLS) & Storage Policies (Migration 0002)
-- Zero-trust isolation between customers, network-scoped staff, and owner.

alter table public.profiles enable row level security;
alter table public.roles enable row level security;
alter table public.permissions enable row level security;
alter table public.role_permissions enable row level security;
alter table public.networks enable row level security;
alter table public.staff_assignments enable row level security;
alter table public.card_packages enable row level security;
alter table public.orders enable row level security;
alter table public.order_status_history enable row level security;
alter table public.payments enable row level security;
alter table public.import_batches enable row level security;
alter table public.inventory_cards enable row level security;
alter table public.notifications enable row level security;
alter table public.app_settings enable row level security;
alter table public.audit_logs enable row level security;

-- PROFILES
create policy "profiles_select_self_or_staff" on public.profiles
  for select using (
    id = auth.uid()
    or public.has_permission(auth.uid(), 'customers', 'view', null)
  );

create policy "profiles_update_self" on public.profiles
  for update using (id = auth.uid())
  with check (id = auth.uid() and account_status = (select p.account_status from public.profiles p where p.id = auth.uid()));

create policy "profiles_staff_manage" on public.profiles
  for update using (public.has_permission(auth.uid(), 'customers', 'edit', null));

-- NETWORKS (Customers see ONLY active networks; staff see authorized networks)
create policy "networks_select_active_or_staff" on public.networks
  for select using (
    status = 'active'
    or public.has_permission(auth.uid(), 'networks', 'view', id)
  );

create policy "networks_staff_insert" on public.networks
  for insert with check (public.has_permission(auth.uid(), 'networks', 'create', null));

create policy "networks_staff_update" on public.networks
  for update using (public.has_permission(auth.uid(), 'networks', 'edit', id));

-- CARD PACKAGES
create policy "packages_select_active_or_staff" on public.card_packages
  for select using (
    (status = 'active' and exists (select 1 from public.networks n where n.id = network_id and n.status = 'active'))
    or public.has_permission(auth.uid(), 'packages', 'view', network_id)
  );

create policy "packages_staff_write" on public.card_packages
  for all using (public.has_permission(auth.uid(), 'packages', 'edit', network_id))
  with check (public.has_permission(auth.uid(), 'packages', 'create', network_id));

-- ORDERS (Strict isolation: customers see ONLY their own orders; staff scoped to assigned network)
create policy "orders_select_customer_or_staff" on public.orders
  for select using (
    customer_id = auth.uid()
    or public.has_permission(auth.uid(), 'orders', 'view', network_id)
  );

-- Direct client INSERT/UPDATE on orders is blocked; must go through create_order_atomic RPC & Edge Functions
create policy "orders_staff_update" on public.orders
  for update using (public.has_permission(auth.uid(), 'orders', 'edit', network_id));

-- ORDER STATUS HISTORY
create policy "order_history_select" on public.order_status_history
  for select using (
    exists (
      select 1 from public.orders o
      where o.id = order_id
        and (o.customer_id = auth.uid() or public.has_permission(auth.uid(), 'orders', 'view', o.network_id))
    )
  );

-- PAYMENTS (Customers read their own order payments; writes strictly via Edge Functions with service_role)
create policy "payments_select_customer_or_staff" on public.payments
  for select using (
    exists (
      select 1 from public.orders o
      where o.id = order_id
        and (o.customer_id = auth.uid() or public.has_permission(auth.uid(), 'orders', 'view', o.network_id))
    )
  );

-- INVENTORY CARDS (Customers can ONLY read cards sold to their COMPLETED orders; never available/reserved cards!)
create policy "inventory_customer_sold_only" on public.inventory_cards
  for select using (
    (
      status = 'sold'
      and sold_order_id is not null
      and exists (
        select 1 from public.orders o
        where o.id = sold_order_id
          and o.customer_id = auth.uid()
          and o.status = 'completed'
      )
    )
    or public.has_permission(auth.uid(), 'inventory', 'view', network_id)
  );

-- NOTIFICATIONS
create policy "notifications_self" on public.notifications
  for select using (user_id = auth.uid());

create policy "notifications_mark_read" on public.notifications
  for update using (user_id = auth.uid())
  with check (user_id = auth.uid());

-- APP SETTINGS (Public non-secret settings readable; edit restricted to settings:edit)
create policy "settings_read" on public.app_settings
  for select using (true);

create policy "settings_write" on public.app_settings
  for all using (public.has_permission(auth.uid(), 'settings', 'edit', null));

-- AUDIT LOGS (Read-only for authorized staff; NO update/delete for anyone via client!)
create policy "audit_select_authorized" on public.audit_logs
  for select using (public.has_permission(auth.uid(), 'audit', 'view', network_id));

-- TEAM & ROLES (Strict isolation; modifications routed through admin-manage-staff Edge Function to block privilege escalation)
create policy "roles_read_staff" on public.roles
  for select using (
    public.has_permission(auth.uid(), 'team', 'view', null)
    or exists (
      select 1 from public.staff_assignments sa
      where sa.user_id = auth.uid()
        and sa.role_id = public.roles.id
        and sa.is_active = true
    )
  );

create policy "staff_assignments_read" on public.staff_assignments
  for select using (
    user_id = auth.uid()
    or public.has_permission(auth.uid(), 'team', 'view', network_id)
  );

-- STORAGE BUCKET FOR NETWORK LOGOS
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('network-logos', 'network-logos', true, 2097152, array['image/png', 'image/jpeg', 'image/webp'])
on conflict (id) do nothing;

create policy "network_logos_public_read" on storage.objects
  for select using (bucket_id = 'network-logos');

create policy "network_logos_staff_upload" on storage.objects
  for insert with check (
    bucket_id = 'network-logos'
    and public.has_permission(auth.uid(), 'networks', 'edit', null)
  );

create policy "network_logos_staff_delete" on storage.objects
  for delete using (
    bucket_id = 'network-logos'
    and public.has_permission(auth.uid(), 'networks', 'delete', null)
  );
