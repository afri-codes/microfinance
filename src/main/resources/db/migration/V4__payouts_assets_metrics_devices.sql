-- MVP process gaps, part two (BP-08, BP-14, BP-22, BP-34, BP-35, BP-42, BP-44).
-- New enum values (EOD steps DEPRECIATION and REPORT_SNAPSHOT, savings PENDING_PAYOUT, KYC check OCR): EnumCheckConstraints
-- widens the CHECK constraints at start-up.

create table customer_devices (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        customer_id uuid not null,
        last_seen_at timestamp(6),
        model varchar(100),
        platform varchar(20),
        push_token varchar(500) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_customer_device_token unique (push_token)
    );

create table daily_metrics (
        id uuid DEFAULT gen_random_uuid() not null,
        branch_id uuid,
        business_date date not null,
        metric varchar(40) not null,
        tenant_id uuid not null,
        value numeric(21,4) not null,
        primary key (id),
        constraint uk_daily_metric unique (tenant_id, business_date, branch_id, metric)
    );

create table fixed_assets (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accumulated_account varchar(20) not null,
        accumulated_depreciation numeric(19,2) not null,
        acquired_on date not null,
        asset_account varchar(20) not null,
        asset_no varchar(30) not null,
        branch_id uuid,
        cost numeric(19,2) not null,
        currency varchar(3) not null,
        depreciated_to varchar(7),
        disposed_on date,
        expense_account varchar(20) not null,
        name varchar(200) not null,
        residual_value numeric(19,2) not null,
        status varchar(20) not null check ((status in ('ACTIVE','FULLY_DEPRECIATED','DISPOSED'))),
        tenant_id uuid not null,
        useful_life_months integer not null,
        primary key (id),
        constraint uk_fixed_asset_no unique (tenant_id, asset_no)
    );

create table mobile_payouts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        attempts integer not null,
        branch_id uuid,
        completed_at timestamp(6),
        currency varchar(3) not null,
        decided_by uuid,
        decision_note varchar(300),
        kind varchar(30) not null check ((kind in ('LOAN_DISBURSEMENT','SAVINGS_WITHDRAWAL','COLLECTION_REFUND'))),
        last_error varchar(500),
        manual_account_code varchar(20),
        next_attempt_at timestamp(6),
        phone_enc varchar(300) not null,
        provider_reference varchar(100),
        recipient_name varchar(200),
        reference varchar(60) not null,
        status varchar(20) not null check ((status in ('REQUESTED','SENT','SUCCESS','FAILED','DEAD_LETTER','SETTLED_MANUALLY','CANCELLED'))),
        target_id uuid not null,
        target_no varchar(40),
        tenant_id uuid not null,
        primary key (id),
        constraint uk_mobile_payout_reference unique (reference)
    );

create index ix_customer_device on customer_devices (tenant_id, customer_id, active);

create index ix_daily_metric_date on daily_metrics (tenant_id, metric, business_date);

create index ix_mobile_payout_status on mobile_payouts (status, next_attempt_at);

create index ix_mobile_payout_target on mobile_payouts (tenant_id, kind, target_id);

