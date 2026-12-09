-- Sam Net - Migration 0003: Auth Trigger, System Roles/Permissions, and Staging Test Seed
-- NOTE: Contains ONLY clearly labeled staging/test networks & packages.
-- NO real customer records, NO real card numbers, NO live payment secrets.

-- 1. Automatic Profile Creation Trigger on Supabase Auth Signup
create or replace function public.handle_new_user()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.profiles (id, full_name, phone, email, account_status)
  values (
    new.id,
    coalesce(nullif(trim(new.raw_user_meta_data ->> 'full_name'), ''), 'عميل سام نت'),
    nullif(trim(new.raw_user_meta_data ->> 'phone'), ''),
    new.email,
    'active'
  )
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists on_auth_user_created on auth.users;
create trigger on_auth_user_created
  after insert on auth.users
  for each row execute function public.handle_new_user();

-- Allow a newly authenticated user to read/update their own profile (already covered by 0002),
-- and allow RPC/system insert fallback if profile row is created client-side for own uid.
do $$
begin
  if not exists (
    select 1 from pg_policies
    where schemaname = 'public' and tablename = 'profiles' and policyname = 'profiles_insert_self'
  ) then
    create policy "profiles_insert_self" on public.profiles
      for insert with check (id = auth.uid() and account_status = 'active');
  end if;
end $$;

-- 2. Seed Standard Granular Permissions Matrix
insert into public.permissions (section, action)
values
  ('dashboard', 'view'),
  ('networks', 'view'), ('networks', 'create'), ('networks', 'edit'), ('networks', 'delete'),
  ('packages', 'view'), ('packages', 'create'), ('packages', 'edit'), ('packages', 'delete'), ('packages', 'manage_prices'),
  ('inventory', 'view'), ('inventory', 'import'), ('inventory', 'export'),
  ('orders', 'view'), ('orders', 'edit'),
  ('customers', 'view'), ('customers', 'edit'),
  ('team', 'view'), ('team', 'create'), ('team', 'edit'),
  ('reports', 'view'), ('reports', 'export'),
  ('settings', 'view'), ('settings', 'edit'),
  ('audit', 'view')
on conflict (section, action) do nothing;

-- 3. Seed System Roles
insert into public.roles (id, code, name_ar, is_owner)
values
  ('11111111-1111-1111-1111-111111111101', 'owner', 'مالك الشبكة (صلاحيات كاملة)', true),
  ('11111111-1111-1111-1111-111111111102', 'network_supervisor', 'مشرف شبكة', false),
  ('11111111-1111-1111-1111-111111111103', 'support_agent', 'دعم الطلبات والعملاء', false)
on conflict (code) do nothing;

-- Grant owner all permissions
insert into public.role_permissions (role_id, permission_id)
select '11111111-1111-1111-1111-111111111101', p.id from public.permissions p
on conflict do nothing;

-- Grant network_supervisor scoped operational permissions
insert into public.role_permissions (role_id, permission_id)
select '11111111-1111-1111-1111-111111111102', p.id
from public.permissions p
where (p.section, p.action) in (
  ('dashboard', 'view'),
  ('networks', 'view'), ('networks', 'edit'),
  ('packages', 'view'), ('packages', 'create'), ('packages', 'edit'), ('packages', 'manage_prices'),
  ('inventory', 'view'), ('inventory', 'import'),
  ('orders', 'view'),
  ('reports', 'view'), ('reports', 'export')
)
on conflict do nothing;

-- Grant support_agent read-only operational permissions
insert into public.role_permissions (role_id, permission_id)
select '11111111-1111-1111-1111-111111111103', p.id
from public.permissions p
where (p.section, p.action) in (
  ('dashboard', 'view'),
  ('orders', 'view'),
  ('customers', 'view')
)
on conflict do nothing;

-- 4. Default Staging App Settings (Kuraimi strictly set to sandbox)
insert into public.app_settings (key, value_json)
values (
  'system_config',
  jsonb_build_object(
    'currencyCode', 'ر.ي',
    'timezoneId', 'Asia/Aden',
    'kuraimiMode', 'sandbox',
    'allowManualRetryDelivery', false,
    'requireContinuousSequenceOnImport', false
  )
)
on conflict (key) do nothing;

-- 5. Staging Test Networks & Packages ONLY (clearly marked as staging test catalog)
insert into public.networks (id, name, description, status, primary_color_hex, accent_color_hex)
values
  ('22222222-2222-2222-2222-222222222201', 'شبكة سام نت اللاسلكية — المركزية (تجريبي)', 'شبكة اختبارية لبيئة Staging', 'active', '#0B63F6', '#E2A93B'),
  ('22222222-2222-2222-2222-222222222202', 'سام نت — قطاع الشمال (تجريبي)', 'شبكة اختبارية لبيئة Staging', 'active', '#1565C0', '#E2A93B'),
  ('22222222-2222-2222-2222-222222222203', 'سام نت — صيانة (معطلة)', 'شبكة معطلة لا تظهر للعملاء بموجب RLS', 'inactive', '#3949AB', '#E2A93B')
on conflict (id) do nothing;

insert into public.card_packages (id, network_id, name, description, price, currency, data_quota_label, validity_label, status)
values
  ('33333333-3333-3333-3333-333333333301', '22222222-2222-2222-2222-222222222201', 'فئة 500 ميجا (تجريبي)', 'فئة اختبارية لبيئة Staging', 250.00, 'ر.ي', '500 MB', '24 ساعة', 'active'),
  ('33333333-3333-3333-3333-333333333302', '22222222-2222-2222-2222-222222222201', 'فئة 2 جيجا (تجريبي)', 'فئة اختبارية لبيئة Staging', 800.00, 'ر.ي', '2 GB', '7 أيام', 'active'),
  ('33333333-3333-3333-3333-333333333303', '22222222-2222-2222-2222-222222222202', 'فئة الطالب 3 جيجا (تجريبي)', 'فئة اختبارية لبيئة Staging', 1000.00, 'ر.ي', '3 GB', '14 يوم', 'active')
on conflict (id) do nothing;
