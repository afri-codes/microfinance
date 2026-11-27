-- MVP process controls (BP-01, BP-02, BP-04, BP-07, BP-41).
-- tenant_status_requests.action gains TERMINATE: EnumCheckConstraints widens the enum CHECK constraint at start-up.

create table api_usage_daily (
        id uuid DEFAULT gen_random_uuid() not null,
        calls bigint not null,
        tenant_id uuid not null,
        usage_date date not null,
        primary key (id),
        constraint uk_api_usage_daily unique (tenant_id, usage_date)
    );

create table audit_daily_reviews (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        escalated boolean not null,
        findings varchar(2000),
        items_reviewed integer not null,
        review_date date not null,
        reviewed_by uuid not null,
        tenant_id uuid,
        primary key (id),
        constraint uk_audit_daily_review unique (tenant_id, review_date)
    );

alter table billing_usage add column if not exists api_calls bigint;

create table integration_connection_tests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        error varchar(500),
        http_status integer,
        integration varchar(40) not null,
        latency_ms bigint,
        ok boolean not null,
        tenant_id uuid,
        url varchar(500) not null,
        primary key (id)
    );

create table password_history (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        password_hash varchar(200) not null,
        user_id uuid not null,
        primary key (id)
    );

create table step_up_grants (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        expires_at timestamp(6) not null,
        method varchar(20),
        token_hash varchar(100) not null,
        user_id uuid not null,
        primary key (id),
        constraint ix_step_up_token unique (token_hash)
    );

alter table subscription_invoices add column if not exists base_amount numeric(19,4);

alter table subscription_invoices add column if not exists overage_amount numeric(19,4);

alter table subscription_invoices add column if not exists overage_detail varchar(2000);

alter table subscription_plans add column if not exists overage_per_1000_api_calls numeric(19,4);

alter table subscription_plans add column if not exists overage_per_client numeric(19,4);

alter table subscription_plans add column if not exists overage_per_loan numeric(19,4);

alter table subscription_plans add column if not exists overage_per_mb numeric(19,4);

alter table subscription_plans add column if not exists overage_per_sms numeric(19,4);

alter table tenant_billing add column if not exists pending_plan_code varchar(30);

alter table tenant_billing add column if not exists pending_plan_from date;

alter table tenant_branding add column if not exists domain_verification_token varchar(64);

alter table tenant_branding add column if not exists domain_verified_at timestamp(6);

create table tenant_exits (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        certificate_sha256 varchar(64),
        export_error varchar(1000),
        export_file varchar(500),
        export_sha256 varchar(64),
        exported_rows bigint,
        purge_after date not null,
        purge_certificate text,
        purged_at timestamp(6),
        purged_rows bigint,
        status varchar(20) not null check ((status in ('EXPORTED','EXPORT_FAILED','PURGED'))),
        tenant_code varchar(50) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_tenant_exit unique (tenant_id)
    );

create table usage_alerts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        level integer not null,
        limit_value bigint not null,
        period varchar(7) not null,
        resource varchar(30) not null,
        tenant_id uuid not null,
        used bigint not null,
        primary key (id),
        constraint uk_usage_alert unique (tenant_id, period, resource, level)
    );

alter table users add column if not exists allowed_ips varchar(500);

alter table users add column if not exists locale varchar(10);

alter table users add column if not exists login_hours varchar(20);

create index ix_conn_test on integration_connection_tests (tenant_id, integration, created_at);

create index ix_password_history_user on password_history (user_id, created_at);

