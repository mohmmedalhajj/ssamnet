-- Sam Net - Migration 0004: Least-Privilege PostgreSQL Schema & Table Grants
-- Additive only (no DROP/DELETE, does not re-create tables or re-seed data).
-- Fixes PostgreSQL 42501 "permission denied for table ..." when accessing via sb_publishable_ while preserving full RLS enforcement.

grant usage on schema public to anon, authenticated;

-- Public storefront read (RLS restricts non-staff to active networks/packages only)
grant select on public.networks, public.card_packages, public.app_settings to anon, authenticated;

-- Authenticated customer & staff tables (every row strictly enforced by RLS policies from 0002)
grant select, insert, update on public.profiles to authenticated;
grant select, update on public.orders to authenticated;
grant select on public.order_status_history, public.payments, public.inventory_cards, public.roles, public.staff_assignments, public.audit_logs to authenticated;
grant select, update on public.notifications to authenticated;

-- Staff-writable tables (RLS policies block non-staff inserts/updates via has_permission)
grant insert, update on public.networks, public.card_packages, public.app_settings to authenticated;

-- RPC execution permissions
grant execute on function public.has_permission(uuid, text, text, uuid) to authenticated;
grant execute on function public.create_order_atomic(uuid, uuid, int, text) to authenticated;
