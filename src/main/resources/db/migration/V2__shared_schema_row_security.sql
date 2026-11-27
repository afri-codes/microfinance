-- Tenant isolation (blocker 10). Every plan shares one schema; Growth and Enterprise no longer claim a separate schema
-- or database, which were never provisioned.
update subscription_plans set tenancy_model = 'SHARED_SCHEMA' where tenancy_model <> 'SHARED_SCHEMA';

-- Row-level security on tenant_id. A session that has set app.tenant_id (a tenant user's request, see
-- TenantRowSecurity) sees and writes only its tenant's rows and shared rows (tenant_id null). A session that has not
-- set it (platform staff, schedulers, end of day, public callbacks) is not limited here. FORCE makes the policy apply
-- to the table owner, which is the application's own database user.
create or replace function mf_apply_tenant_policies() returns integer language plpgsql as $$
declare
    t record;
    n integer := 0;
begin
    for t in
        select c.table_name
        from information_schema.columns c
        join information_schema.tables tb on tb.table_schema = c.table_schema and tb.table_name = c.table_name
        where c.table_schema = current_schema() and c.column_name = 'tenant_id' and c.data_type = 'uuid'
          and tb.table_type = 'BASE TABLE'
    loop
        execute format('alter table %I enable row level security', t.table_name);
        execute format('alter table %I force row level security', t.table_name);
        if not exists (select 1 from pg_policies where schemaname = current_schema() and tablename = t.table_name
                       and policyname = 'tenant_isolation') then
            execute format($p$create policy tenant_isolation on %I
                using (nullif(current_setting('app.tenant_id', true), '') is null or tenant_id is null
                       or tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)
                with check (nullif(current_setting('app.tenant_id', true), '') is null or tenant_id is null
                       or tenant_id = nullif(current_setting('app.tenant_id', true), '')::uuid)$p$, t.table_name);
        end if;
        n := n + 1;
    end loop;
    return n;
end
$$;

select mf_apply_tenant_policies();
