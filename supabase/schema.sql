-- ============================================================================
-- 家庭儿童时间表 (KidsTimetableApp) - Supabase 数据库结构、RLS 权限与实时同步配置
-- 在 Supabase SQL Editor 中一次性复制并点击 Run 执行（支持重复安全执行）
-- ============================================================================

create extension if not exists pgcrypto;

-- 1. 家庭表 (families)
create table if not exists public.families (
    id uuid primary key default gen_random_uuid(),
    name text not null check (char_length(trim(name)) > 0),
    parent_invite_code text not null unique,
    created_by uuid references auth.users(id) on delete set null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 2. 孩子档案表 (children)
create table if not exists public.children (
    id uuid primary key default gen_random_uuid(),
    family_id uuid not null references public.families(id) on delete cascade,
    nickname text not null check (char_length(trim(nickname)) > 0),
    color_hex text not null default '#2563EB',
    child_invite_code text not null unique,
    sort_order integer not null default 0,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- 3. 家庭成员与角色绑定表 (family_members)
create table if not exists public.family_members (
    id uuid primary key default gen_random_uuid(),
    family_id uuid not null references public.families(id) on delete cascade,
    user_id uuid not null references auth.users(id) on delete cascade,
    role text not null check (role in ('parent', 'child')),
    display_name text not null default '',
    bound_child_id uuid references public.children(id) on delete cascade,
    created_at timestamptz not null default now(),
    unique (family_id, user_id),
    constraint family_members_child_binding_chk check (
        (role = 'parent' and bound_child_id is null)
        or (role = 'child' and bound_child_id is not null)
    )
);

-- 4. 日程任务表 (schedule_tasks)
-- days_of_week: 1=周一 ... 7=周日；start_time/end_time 使用 24 小时制 HH:mm 存储
create table if not exists public.schedule_tasks (
    id uuid primary key default gen_random_uuid(),
    family_id uuid not null references public.families(id) on delete cascade,
    title text not null check (char_length(trim(title)) > 0),
    child_ids uuid[] not null default '{}',
    start_time text not null check (start_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
    end_time text not null check (end_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
    schedule_type text not null check (schedule_type in ('WEEKLY', 'SINGLE_DATE')),
    days_of_week integer[] not null default '{}',
    day_time_overrides jsonb not null default '{}'::jsonb,
    single_date date,
    start_date date,
    end_date date,
    responsible_person text not null default '',
    category text not null default '学习',
    color_hex text not null default '#2563EB',
    notes text not null default '',
    alert_minutes_before integer,
    voice_readout_enabled boolean not null default false,
    updated_by uuid references auth.users(id) on delete set null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- v1.2.0 增量字段幂等升级（兼容已初始化旧版数据库）
alter table public.schedule_tasks add column if not exists day_time_overrides jsonb not null default '{}'::jsonb;
alter table public.schedule_tasks add column if not exists alert_minutes_before integer;
alter table public.schedule_tasks add column if not exists voice_readout_enabled boolean not null default false;

-- 5. 单日单孩例外表 (task_exceptions)
-- 按 (task_id, child_id, exception_date) 唯一标识，只影响指定孩子指定日期，不影响兄弟姐妹与其他重复周
create table if not exists public.task_exceptions (
    id uuid primary key default gen_random_uuid(),
    family_id uuid not null references public.families(id) on delete cascade,
    task_id uuid not null references public.schedule_tasks(id) on delete cascade,
    child_id uuid not null references public.children(id) on delete cascade,
    exception_date date not null,
    exception_type text not null check (exception_type in ('SKIP', 'OVERRIDE')),
    override_start_time text check (
        override_start_time is null or override_start_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
    ),
    override_end_time text check (
        override_end_time is null or override_end_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'
    ),
    override_responsible_person text,
    override_notes text,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now(),
    unique (task_id, child_id, exception_date)
);

create index if not exists idx_children_family_id on public.children(family_id);
create index if not exists idx_family_members_user_id on public.family_members(user_id);
create index if not exists idx_schedule_tasks_family_id on public.schedule_tasks(family_id);
create index if not exists idx_task_exceptions_family_date on public.task_exceptions(family_id, exception_date);

-- ============================================================================
-- 辅助权限判断函数（SECURITY DEFINER 避免 RLS 自引用递归）
-- ============================================================================

create or replace function public.generate_invite_code(p_prefix text)
returns text
language plpgsql
security definer
set search_path = public
as $$
declare
    v_chars constant text := 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
    v_code text := upper(coalesce(p_prefix, 'FM')) || '-';
    v_i integer;
begin
    for v_i in 1..6 loop
        v_code := v_code || substr(v_chars, 1 + floor(random() * length(v_chars))::integer, 1);
    end loop;
    return v_code;
end;
$$;

create or replace function public.is_family_member(target_family_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.family_members fm
        where fm.family_id = target_family_id
          and fm.user_id = auth.uid()
    );
$$;

create or replace function public.is_family_parent(target_family_id uuid)
returns boolean
language sql
stable
security definer
set search_path = public
as $$
    select exists (
        select 1
        from public.family_members fm
        where fm.family_id = target_family_id
          and fm.user_id = auth.uid()
          and fm.role = 'parent'
    );
$$;

-- ============================================================================
-- 邀请码创建家庭与加入家庭 RPC（双家长共享编辑 + 儿童独立账号只读绑定）
-- ============================================================================

create or replace function public.create_family_with_parent(
    p_family_name text,
    p_display_name text default '家长'
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_family public.families%rowtype;
    v_invite text;
begin
    if v_uid is null then
        raise exception '请先登录家长账号';
    end if;

    loop
        v_invite := public.generate_invite_code('PR');
        exit when not exists (select 1 from public.families where parent_invite_code = v_invite);
    end loop;

    insert into public.families (name, parent_invite_code, created_by)
    values (coalesce(nullif(trim(p_family_name), ''), '温馨之家'), v_invite, v_uid)
    returning * into v_family;

    insert into public.family_members (family_id, user_id, role, display_name, bound_child_id)
    values (
        v_family.id,
        v_uid,
        'parent',
        coalesce(nullif(trim(p_display_name), ''), '家长'),
        null
    );

    return jsonb_build_object(
        'family_id', v_family.id,
        'family_name', v_family.name,
        'parent_invite_code', v_family.parent_invite_code,
        'role', 'parent',
        'bound_child_id', null
    );
end;
$$;

create or replace function public.join_family_by_invite_code(
    p_invite_code text,
    p_display_name text default ''
)
returns jsonb
language plpgsql
security definer
set search_path = public
as $$
declare
    v_uid uuid := auth.uid();
    v_clean_code text := upper(trim(coalesce(p_invite_code, '')));
    v_family public.families%rowtype;
    v_child public.children%rowtype;
    v_existing_role text;
begin
    if v_uid is null then
        raise exception '请先登录账号后再输入邀请码';
    end if;

    if v_clean_code = '' then
        raise exception '邀请码不能为空';
    end if;

    -- 1) 匹配家长邀请码 -> 授予 parent 角色（父母双账号共同编辑）
    select * into v_family
    from public.families
    where upper(parent_invite_code) = v_clean_code
    limit 1;

    if found then
        select role into v_existing_role
        from public.family_members
        where family_id = v_family.id and user_id = v_uid;

        if v_existing_role = 'child' then
            raise exception '儿童账号不可升级为家长权限，请使用独立的家长账号加入';
        end if;

        insert into public.family_members (family_id, user_id, role, display_name, bound_child_id)
        values (
            v_family.id,
            v_uid,
            'parent',
            coalesce(nullif(trim(p_display_name), ''), '家长'),
            null
        )
        on conflict (family_id, user_id) do update
            set display_name = excluded.display_name;

        return jsonb_build_object(
            'family_id', v_family.id,
            'family_name', v_family.name,
            'parent_invite_code', v_family.parent_invite_code,
            'role', 'parent',
            'bound_child_id', null
        );
    end if;

    -- 2) 匹配儿童邀请码 -> 授予 child 只读角色并绑定具体孩子档案
    select * into v_child
    from public.children
    where upper(child_invite_code) = v_clean_code
    limit 1;

    if found then
        select * into v_family
        from public.families
        where id = v_child.family_id;

        select role into v_existing_role
        from public.family_members
        where family_id = v_family.id and user_id = v_uid;

        if v_existing_role = 'parent' then
            raise exception '当前账号已是该家庭的家长账号，请直接在应用内切换儿童模式或为孩子注册独立账号';
        end if;

        insert into public.family_members (family_id, user_id, role, display_name, bound_child_id)
        values (
            v_family.id,
            v_uid,
            'child',
            coalesce(nullif(trim(p_display_name), ''), v_child.nickname),
            v_child.id
        )
        on conflict (family_id, user_id) do update
            set bound_child_id = excluded.bound_child_id,
                display_name = excluded.display_name;

        return jsonb_build_object(
            'family_id', v_family.id,
            'family_name', v_family.name,
            'parent_invite_code', null,
            'role', 'child',
            'bound_child_id', v_child.id
        );
    end if;

    raise exception '邀请码无效，请核对家长邀请码或儿童邀请码';
end;
$$;

grant execute on function public.create_family_with_parent(text, text) to authenticated;
grant execute on function public.join_family_by_invite_code(text, text) to authenticated;

-- ============================================================================
-- 行级安全策略 (RLS)：家长可读写，儿童账号严格仅 SELECT 只读
-- ============================================================================

alter table public.families enable row level security;
alter table public.family_members enable row level security;
alter table public.children enable row level security;
alter table public.schedule_tasks enable row level security;
alter table public.task_exceptions enable row level security;

drop policy if exists families_select_member on public.families;
create policy families_select_member on public.families
    for select to authenticated
    using (public.is_family_member(id));

drop policy if exists families_update_parent on public.families;
create policy families_update_parent on public.families
    for update to authenticated
    using (public.is_family_parent(id))
    with check (public.is_family_parent(id));

drop policy if exists families_delete_parent on public.families;
create policy families_delete_parent on public.families
    for delete to authenticated
    using (public.is_family_parent(id));

drop policy if exists family_members_select_member on public.family_members;
create policy family_members_select_member on public.family_members
    for select to authenticated
    using (public.is_family_member(family_id));

drop policy if exists family_members_update_parent on public.family_members;
create policy family_members_update_parent on public.family_members
    for update to authenticated
    using (public.is_family_parent(family_id))
    with check (public.is_family_parent(family_id));

drop policy if exists family_members_delete_parent on public.family_members;
create policy family_members_delete_parent on public.family_members
    for delete to authenticated
    using (public.is_family_parent(family_id));

drop policy if exists children_select_member on public.children;
create policy children_select_member on public.children
    for select to authenticated
    using (public.is_family_member(family_id));

drop policy if exists children_insert_parent on public.children;
create policy children_insert_parent on public.children
    for insert to authenticated
    with check (public.is_family_parent(family_id));

drop policy if exists children_update_parent on public.children;
create policy children_update_parent on public.children
    for update to authenticated
    using (public.is_family_parent(family_id))
    with check (public.is_family_parent(family_id));

drop policy if exists children_delete_parent on public.children;
create policy children_delete_parent on public.children
    for delete to authenticated
    using (public.is_family_parent(family_id));

drop policy if exists schedule_tasks_select_member on public.schedule_tasks;
create policy schedule_tasks_select_member on public.schedule_tasks
    for select to authenticated
    using (public.is_family_member(family_id));

drop policy if exists schedule_tasks_insert_parent on public.schedule_tasks;
create policy schedule_tasks_insert_parent on public.schedule_tasks
    for insert to authenticated
    with check (public.is_family_parent(family_id));

drop policy if exists schedule_tasks_update_parent on public.schedule_tasks;
create policy schedule_tasks_update_parent on public.schedule_tasks
    for update to authenticated
    using (public.is_family_parent(family_id))
    with check (public.is_family_parent(family_id));

drop policy if exists schedule_tasks_delete_parent on public.schedule_tasks;
create policy schedule_tasks_delete_parent on public.schedule_tasks
    for delete to authenticated
    using (public.is_family_parent(family_id));

drop policy if exists task_exceptions_select_member on public.task_exceptions;
create policy task_exceptions_select_member on public.task_exceptions
    for select to authenticated
    using (public.is_family_member(family_id));

drop policy if exists task_exceptions_insert_parent on public.task_exceptions;
create policy task_exceptions_insert_parent on public.task_exceptions
    for insert to authenticated
    with check (public.is_family_parent(family_id));

drop policy if exists task_exceptions_update_parent on public.task_exceptions;
create policy task_exceptions_update_parent on public.task_exceptions
    for update to authenticated
    using (public.is_family_parent(family_id))
    with check (public.is_family_parent(family_id));

drop policy if exists task_exceptions_delete_parent on public.task_exceptions;
create policy task_exceptions_delete_parent on public.task_exceptions
    for delete to authenticated
    using (public.is_family_parent(family_id));

-- ============================================================================
-- Supabase Realtime WebSocket 实时广播配置
-- ============================================================================

alter table public.families replica identity full;
alter table public.family_members replica identity full;
alter table public.children replica identity full;
alter table public.schedule_tasks replica identity full;
alter table public.task_exceptions replica identity full;

do $$
declare
    v_tbl text;
begin
    foreach v_tbl in array array['families', 'family_members', 'children', 'schedule_tasks', 'task_exceptions']
    loop
        if not exists (
            select 1
            from pg_publication_tables
            where pubname = 'supabase_realtime'
              and schemaname = 'public'
              and tablename = v_tbl
        ) then
            execute format('alter publication supabase_realtime add table public.%I', v_tbl);
        end if;
    end loop;
end;
$$;
