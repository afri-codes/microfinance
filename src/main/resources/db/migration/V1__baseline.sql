-- Baseline schema (BP-01 step 3): every table the entities map, as Hibernate created it with ddl-auto=update.
-- A database that already has these tables is adopted at version 1 (spring.flyway.baseline-on-migrate) and this
-- script is not run there. Later changes are new V<n>__*.sql files; see SchemaScriptTool in the tests.

    create table access_change_request_items (
        request_id uuid DEFAULT gen_random_uuid() not null,
        item_id uuid not null,
        primary key (request_id, item_id)
    );

    create table access_change_requests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        change_type varchar(255) not null check ((change_type in ('USER_ROLES','ROLE_PERMISSIONS'))),
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        reason varchar(500),
        status varchar(255) not null check ((status in ('PENDING_APPROVAL','APPROVED','REJECTED'))),
        target_id uuid not null,
        tenant_id uuid,
        primary key (id)
    );

    create table access_review_items (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        access_change_id uuid,
        branch_id uuid,
        comment varchar(500),
        decided_at timestamp(6),
        decided_by uuid,
        decision varchar(20) not null check ((decision in ('PENDING','KEEP','REDUCE','LOCK','LOCKED_UNREVIEWED'))),
        dormant boolean not null,
        email varchar(150),
        last_login timestamp(6),
        locked boolean not null,
        review_id uuid not null,
        roles varchar(2000),
        user_id uuid not null,
        user_name varchar(200),
        primary key (id)
    );

    create table access_reviews (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        closed_at timestamp(6),
        closed_by uuid,
        dormant_days integer not null,
        due_on date not null,
        period varchar(40) not null,
        review_no varchar(30) not null,
        started_by uuid not null,
        status varchar(10) not null check ((status in ('OPEN','CLOSED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uk_access_review_no unique (tenant_id, review_no)
    );

    create table agent_commissions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agent_id uuid not null,
        amount numeric(19,2) not null,
        journal_entry_id uuid,
        month varchar(7) not null,
        tenant_id uuid not null,
        transactions integer not null,
        volume numeric(19,2) not null,
        primary key (id),
        constraint uq_agent_commission_month unique (agent_id, month)
    );

    create table agent_float_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agent_id uuid not null,
        amount numeric(19,2) not null,
        currency varchar(3) not null,
        journal_entry_id uuid,
        kind varchar(20) not null check ((kind in ('TOP_UP','WITHDRAWAL','CASH_IN','CASH_OUT','COMMISSION'))),
        reference varchar(100),
        tenant_id uuid not null,
        primary key (id)
    );

    create table agent_risk_events (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        action varchar(20) not null,
        agent_id uuid not null,
        dedupe_key varchar(200) not null,
        detail varchar(1000) not null,
        kind varchar(25) not null check ((kind in ('SPLIT_TRANSACTIONS','UNUSUAL_HOURS','LOW_FLOAT'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_agent_risk_key unique (tenant_id, dedupe_key)
    );

    create table agent_transactions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_id uuid,
        agent_id uuid not null,
        amount numeric(19,2) not null,
        attempts integer,
        code_hash varchar(64),
        code_sent_at timestamp(6),
        commission numeric(19,2),
        commission_paid_in varchar(7),
        completed_at timestamp(6),
        currency varchar(3) not null,
        customer_id uuid not null,
        failure varchar(500),
        loan_id uuid,
        posted_transaction_id uuid,
        purpose varchar(20) not null check ((purpose in ('SAVINGS_DEPOSIT','LOAN_REPAYMENT','SAVINGS_WITHDRAWAL'))),
        status varchar(25) not null check ((status in ('PENDING_CONFIRMATION','COMPLETED','PENDING_APPROVAL','FAILED','EXPIRED'))),
        tenant_id uuid not null,
        transaction_no varchar(30) not null,
        type varchar(10) not null check ((type in ('CASH_IN','CASH_OUT'))),
        primary key (id),
        constraint uq_agent_txn_no unique (tenant_id, transaction_no)
    );

    create table agents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid not null,
        business_name varchar(200) not null,
        code varchar(20) not null,
        commission_max numeric(19,2) not null,
        commission_min numeric(19,2) not null,
        commission_percent numeric(9,4) not null,
        currency varchar(3) not null,
        daily_limit numeric(19,2) not null,
        kyb_file_id uuid,
        latitude numeric(10,7),
        longitude numeric(10,7),
        low_float_alert numeric(19,2) not null,
        max_float numeric(19,2) not null,
        operator_user_id uuid not null,
        per_transaction_limit numeric(19,2) not null,
        phone varchar(20),
        registration_no varchar(50),
        status varchar(20) not null check ((status in ('PENDING','ACTIVE','SUSPENDED','CLOSED'))),
        status_reason varchar(500),
        tenant_id uuid not null,
        trained_on date,
        version bigint,
        primary key (id),
        constraint uq_agent_code unique (tenant_id, code)
    );

    create table aml_alerts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_ref varchar(40),
        alert_no varchar(30) not null,
        amount numeric(19,2) not null,
        amount_base numeric(19,2) not null,
        assigned_to uuid,
        case_id uuid,
        channel varchar(20) not null,
        counterparty_name varchar(200),
        currency varchar(3) not null,
        customer_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_reason varchar(500),
        due_at timestamp(6),
        evidence varchar(2000) not null,
        hold_state varchar(20) not null check ((hold_state in ('NONE','HELD','RELEASED','BLOCKED'))),
        outbound boolean not null,
        outcome varchar(10) not null check ((outcome in ('ALLOW','ALERT','HOLD','BLOCK'))),
        rule_version integer not null,
        scenario_codes varchar(500) not null,
        score integer not null,
        status varchar(20) not null check ((status in ('OPEN','CLEARED','ESCALATED'))),
        tenant_id uuid not null,
        transaction_ref varchar(200) not null,
        transaction_type varchar(40) not null,
        primary key (id),
        constraint uq_aml_alerts_no unique (tenant_id, alert_no)
    );

    create table aml_cases (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        case_no varchar(30) not null,
        closed_at timestamp(6),
        closed_by uuid,
        closure_reason varchar(1000),
        customer_id uuid not null,
        findings varchar(8000),
        outcome varchar(30) check ((outcome in ('NO_SUSPICION','ENHANCED_MONITORING','STR_FILED','EXIT_RELATIONSHIP'))),
        proposed_at timestamp(6),
        proposed_by uuid,
        status varchar(20) not null check ((status in ('OPEN','CLOSURE_PROPOSED','CLOSED'))),
        str_id uuid,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_aml_cases_no unique (tenant_id, case_no)
    );

    create table aml_events (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        amount_base numeric(19,2) not null,
        channel varchar(20) not null,
        currency varchar(3) not null,
        customer_id uuid not null,
        occurred_at timestamp(6) not null,
        outbound boolean not null,
        outcome varchar(10) not null check ((outcome in ('ALLOW','ALERT','HOLD','BLOCK'))),
        reference varchar(200) not null,
        rule_version integer not null,
        score integer not null,
        tenant_id uuid not null,
        type varchar(40) not null,
        primary key (id)
    );

    create table aml_monitored_customers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        case_id uuid not null,
        customer_id uuid not null,
        tenant_id uuid not null,
        until_date date not null,
        primary key (id)
    );

    create table aml_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        alert_score integer not null,
        block_score integer not null,
        cash_threshold numeric(19,2) not null,
        dormant_days integer not null,
        dormant_minimum numeric(19,2) not null,
        fiu_entity_id varchar(40),
        hold_score integer not null,
        hold_sla_minutes integer not null,
        pending_at timestamp(6),
        pending_by uuid,
        pending_change varchar(4000),
        rapid_minimum numeric(19,2) not null,
        rule_version integer not null,
        structuring_count integer not null,
        structuring_floor_percent integer not null,
        tenant_id uuid not null,
        velocity_count integer not null,
        primary key (id),
        constraint uq_aml_settings_tenant unique (tenant_id)
    );

    create table api_clients (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        client_id varchar(60) not null,
        conformance_passed_at timestamp(6),
        conformance_report varchar(2000),
        environment varchar(12) not null check ((environment in ('SANDBOX','PRODUCTION'))),
        jwks text not null,
        last_token_at timestamp(6),
        name varchar(150) not null,
        partner_id uuid not null,
        redirect_uris varchar(2000) not null,
        scopes varchar(500) not null,
        status varchar(10) not null check ((status in ('ACTIVE','SUSPENDED','REVOKED'))),
        webhook_url varchar(300),
        primary key (id),
        constraint uq_api_client_id unique (client_id)
    );

    create table api_deprecations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        announced_on date not null,
        api varchar(100) not null,
        note varchar(500),
        replacement varchar(100),
        sunset_on date not null,
        version varchar(10) not null,
        primary key (id)
    );

    create table api_partners (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        contact_email varchar(150) not null,
        contract_ref varchar(100),
        country varchar(2),
        due_diligence varchar(2000),
        name varchar(150) not null,
        production_by uuid,
        purpose varchar(1000),
        status varchar(15) not null check ((status in ('APPLIED','SANDBOX','PRODUCTION','SUSPENDED','REJECTED'))),
        status_reason varchar(500),
        website varchar(200),
        primary key (id)
    );

    create table assessments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        affordability_max numeric(19,2),
        affordability_max_instalment numeric(19,2),
        application_id uuid not null,
        application_no varchar(30) not null,
        band varchar(1) not null,
        coverage_ratio numeric(9,2),
        customer_id uuid not null,
        decided_by uuid,
        decision varchar(20) not null check ((decision in ('AUTO_APPROVE','REVIEW','AUTO_REJECT'))),
        decision_rule varchar(300) not null,
        dti numeric(9,2),
        human_decision varchar(20),
        inputs text not null,
        overridden boolean not null,
        override_reason varchar(500),
        reason_codes text not null,
        score integer not null,
        scorecard_version integer not null,
        shadow_scores text,
        tenant_id uuid not null,
        primary key (id)
    );

    create table audit_chains (
        chain_key varchar(40) not null,
        last_hash varchar(64) not null,
        last_index bigint not null,
        primary key (chain_key)
    );

    create table audit_logs (
        id uuid not null,
        action varchar(255),
        details TEXT,
        ip_address varchar(255),
        method varchar(255),
        request_payload TEXT,
        resource varchar(255),
        response_payload TEXT,
        timestamp timestamp(6),
        username varchar(255),
        primary key (id)
    );

    create table audit_records (
        id bigint generated by default as identity,
        action varchar(30) not null,
        actor_id uuid,
        actor_type varchar(20) not null,
        chain_index bigint,
        correlation_id varchar(100),
        device varchar(300),
        entity_id varchar(80),
        entity_type varchar(80) not null,
        hash varchar(64),
        ip varchar(64),
        new_value jsonb,
        occurred_at timestamp(6) not null,
        old_value jsonb,
        operation varchar(120),
        prev_hash varchar(64),
        sealed boolean not null,
        tenant_id uuid,
        primary key (id)
    );

    create table billing_usage (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active_loans bigint not null,
        branches bigint not null,
        clients bigint not null,
        period varchar(7) not null,
        plan_code varchar(40),
        sms_sent bigint not null,
        storage_mb bigint not null,
        tenant_id uuid not null,
        users bigint not null,
        primary key (id),
        constraint uk_billing_usage_month unique (tenant_id, period)
    );

    create table bnpl_checkouts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        code varchar(12) not null,
        currency varchar(3) not null,
        customer_id uuid,
        decided_at timestamp(6),
        decline_reason varchar(500),
        description varchar(500),
        discount_amount numeric(19,2),
        expires_at timestamp(6) not null,
        frequency varchar(20) check ((frequency in ('DAILY','WEEKLY','FORTNIGHTLY','MONTHLY','QUARTERLY'))),
        loan_id uuid,
        loan_no varchar(40),
        merchant_id uuid not null,
        order_ref varchar(100) not null,
        refunded numeric(19,2),
        settlement_id uuid,
        status varchar(20) not null check ((status in ('CREATED','APPROVED','DECLINED','CANCELLED','EXPIRED'))),
        tenant_id uuid not null,
        tenure integer,
        primary key (id),
        constraint uk_bnpl_checkout_code unique (tenant_id, code),
        constraint uk_bnpl_checkout_order unique (merchant_id, order_ref)
    );

    create table bnpl_merchants (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        address varchar(300),
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid not null,
        client_id varchar(60) not null,
        discount_rate numeric(9,4) not null,
        kyb_file_id uuid not null,
        max_basket numeric(19,2) not null,
        merchant_no varchar(30) not null,
        name varchar(200) not null,
        owner_name varchar(200) not null,
        phone varchar(30),
        product_id uuid not null,
        proposed_by uuid not null,
        registration_no varchar(60) not null,
        settlement_account varchar(60) not null,
        settlement_account_name varchar(200) not null,
        settlement_channel varchar(20) not null check ((settlement_channel in ('CASH','MOBILE_MONEY','BANK','SAVINGS_OFFSET','REFINANCE','GROUP_MEETING','FIELD_CASH','AGENT','RAIL','VALUE_CHAIN','ISLAMIC_ASSET','MERCHANT','REMITTANCE'))),
        status varchar(20) not null check ((status in ('PROPOSED','ACTIVE','SUSPENDED','REJECTED'))),
        status_reason varchar(500),
        tenant_id uuid not null,
        tin varchar(30),
        primary key (id),
        constraint uk_bnpl_merchant_no unique (tenant_id, merchant_no)
    );

    create table bnpl_refunds (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        applied_to_plan numeric(19,2) not null,
        checkout_id uuid not null,
        due_to_customer numeric(19,2) not null,
        merchant_id uuid not null,
        merchant_ref varchar(100) not null,
        reason varchar(500),
        settlement_id uuid,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_bnpl_refund_ref unique (checkout_id, merchant_ref)
    );

    create table bnpl_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        checkout_minutes integer not null,
        entry_limit numeric(19,2) not null,
        limit_step numeric(19,2) not null,
        max_limit numeric(19,2) not null,
        max_open_plans integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_bnpl_settings_tenant unique (tenant_id)
    );

    create table bnpl_settlements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bank_reference varchar(100),
        discount numeric(19,2) not null,
        gross numeric(19,2) not null,
        journal_entry_id uuid,
        merchant_id uuid not null,
        net numeric(19,2) not null,
        paid_at timestamp(6),
        paid_by uuid,
        prepared_by uuid not null,
        refunds numeric(19,2) not null,
        sales integer not null,
        settlement_no varchar(30) not null,
        status varchar(20) not null check ((status in ('PREPARED','PAID'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table book_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        local_gaap_basis varchar(20) not null check ((local_gaap_basis in ('ALL','IFRS','REGULATORY','LOCAL_GAAP'))),
        local_gaap_name varchar(100) not null,
        pending_basis varchar(20) check ((pending_basis in ('ALL','IFRS','REGULATORY','LOCAL_GAAP'))),
        pending_name varchar(100),
        pending_reason varchar(500),
        requested_at timestamp(6),
        requested_by uuid,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_book_settings_tenant unique (tenant_id)
    );

    create table bureau_enquiries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accounts text,
        application_id uuid,
        customer_id uuid not null,
        error varchar(500),
        other_lenders integer not null,
        other_monthly numeric(19,2) not null,
        provider varchar(60) not null,
        reference varchar(100),
        status varchar(20) not null check ((status in ('OK','NO_CONSENT','NOT_CONFIGURED','FAILED'))),
        tenant_id uuid not null,
        worst_dpd integer not null,
        primary key (id)
    );

    create table bureau_submissions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accepted integer,
        error varchar(500),
        period varchar(7) not null,
        provider varchar(60),
        records integer not null,
        reference varchar(100),
        rejected text,
        status varchar(20) not null check ((status in ('SENT','FAILED','NOT_CONFIGURED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table business_days (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        last_closed_date date,
        tenant_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_business_days_tenant unique (tenant_id)
    );

    create table card_authorisations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        auth_code varchar(6),
        auth_id varchar(100) not null,
        billed_amount numeric(19,2) not null,
        card_id uuid not null,
        channel varchar(20) not null check ((channel in ('POS','ECOM','ATM','CONTACTLESS'))),
        cleared_amount numeric(19,2),
        cleared_at timestamp(6),
        country varchar(2),
        currency varchar(3) not null,
        decline_reason varchar(200),
        hold_id uuid,
        mcc varchar(4),
        merchant varchar(120),
        settlement_id uuid,
        status varchar(20) not null check ((status in ('APPROVED','DECLINED','CLEARED','REVERSED'))),
        tenant_id uuid not null,
        transaction_id uuid,
        primary key (id),
        constraint uk_card_auth unique (card_id, auth_id)
    );

    create table card_disputes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        authorisation_id uuid not null,
        card_id uuid not null,
        currency varchar(3) not null,
        decided_at timestamp(6),
        decided_by uuid,
        description varchar(1000) not null,
        dispute_no varchar(30) not null,
        evidence_file_id uuid,
        opened_by uuid not null,
        outcomeNote varchar(500),
        processor_case_ref varchar(100),
        provisional_credit_by uuid,
        provisional_credit_tx uuid,
        reason varchar(20) not null check ((reason in ('NOT_RECEIVED','NOT_AS_DESCRIBED','DUPLICATE','NOT_AUTHORISED','CANCELLED','WRONG_AMOUNT'))),
        settlement_id uuid,
        status varchar(12) not null check ((status in ('OPEN','WON','LOST','WITHDRAWN'))),
        tenant_id uuid not null,
        written_off numeric(19,2),
        primary key (id),
        constraint uk_card_dispute_no unique (tenant_id, dispute_no)
    );

    create table card_fees (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        card_id uuid not null,
        note varchar(300),
        reference varchar(120) not null,
        status varchar(10) not null check ((status in ('CHARGED','UNPAID','WAIVED'))),
        tenant_id uuid not null,
        transaction_id uuid,
        type varchar(25) not null check ((type in ('ISSUANCE','ANNUAL','ATM_WITHDRAWAL','FOREIGN_TRANSACTION'))),
        waived_by uuid,
        waiver_requested_by uuid,
        primary key (id),
        constraint uk_card_fee_reference unique (tenant_id, reference)
    );

    create table card_programs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        annual_fee numeric(19,2),
        atm_daily_limit numeric(19,2) not null,
        atm_withdrawal_fee numeric(19,2),
        branch_id uuid not null,
        daily_limit numeric(19,2) not null,
        dispute_window_days integer,
        enabled boolean not null,
        foreign_fee_percent numeric(7,4),
        home_country varchar(2) not null,
        issuance_fee numeric(19,2),
        per_transaction_limit numeric(19,2) not null,
        processor_client_id varchar(60) not null,
        processor_name varchar(100) not null,
        processor_url varchar(300) not null,
        product_name varchar(100) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_card_program_tenant unique (tenant_id)
    );

    create table card_refunds (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        card_id uuid not null,
        currency varchar(3) not null,
        merchant varchar(120),
        original_auth_id varchar(64),
        refund_id varchar(64) not null,
        settlement_id uuid,
        tenant_id uuid not null,
        transaction_id uuid,
        primary key (id),
        constraint uk_card_refund unique (card_id, refund_id)
    );

    create table card_settlements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        bank_reference varchar(100),
        currency varchar(3) not null,
        journal_entry_id uuid,
        paid_at timestamp(6),
        paid_by uuid,
        payments integer not null,
        prepared_by uuid not null,
        settlement_no varchar(30) not null,
        status varchar(20) not null check ((status in ('PREPARED','PAID'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table cards (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        abroad_enabled boolean not null,
        account_id uuid not null,
        annual_fee_from date,
        atm_daily_limit numeric(19,2) not null,
        atm_enabled boolean not null,
        blocked_by_customer boolean not null,
        card_no varchar(30) not null,
        customer_id uuid not null,
        daily_limit numeric(19,2) not null,
        ecom_enabled boolean not null,
        expiry_month integer not null,
        expiry_year integer not null,
        issued_by uuid,
        last4 varchar(4) not null,
        name_on_card varchar(30) not null,
        pos_enabled boolean not null,
        processor_token varchar(100) not null,
        status varchar(20) not null check ((status in ('ACTIVE','BLOCKED','LOST','CLOSED'))),
        status_reason varchar(300),
        tenant_id uuid not null,
        primary key (id),
        constraint uk_card_token unique (tenant_id, processor_token),
        constraint uk_card_no unique (tenant_id, card_no)
    );

    create table cash_count_lines (
        count_id uuid DEFAULT gen_random_uuid() not null,
        denomination numeric(19,2) not null,
        pieces integer not null,
        position integer not null,
        primary key (count_id, position)
    );

    create table cash_counts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        comment varchar(500),
        counted numeric(19,2) not null,
        expected numeric(19,2) not null,
        finding varchar(1000),
        investigation varchar(10),
        resolved_at timestamp(6),
        resolved_by uuid,
        surprise boolean not null,
        tenant_id uuid not null,
        till_session_id uuid,
        variance numeric(19,2) not null,
        vault_id uuid,
        primary key (id)
    );

    create table cash_denominations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        currency varchar(3) not null,
        tenant_id uuid not null,
        denomination_value numeric(19,2) not null,
        primary key (id),
        constraint uq_cash_denomination unique (tenant_id, currency, denomination_value)
    );

    create table cash_movements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        branch_id uuid not null,
        business_date date not null,
        confirmed_at timestamp(6),
        confirmed_by uuid,
        currency varchar(3) not null,
        journal_entry_id uuid,
        movement_no varchar(30) not null,
        narration varchar(300),
        receipt_journal_entry_id uuid,
        reference varchar(100),
        status varchar(255) not null check ((status in ('PENDING','IN_TRANSIT','POSTED','REJECTED','REVERSED'))),
        tenant_id uuid not null,
        till_session_id uuid,
        to_vault_id uuid,
        type varchar(255) not null check ((type in ('FLOAT','RETURN','CUSTOMER_IN','CUSTOMER_OUT','BANK_DEPOSIT','BANK_WITHDRAWAL','TRANSFER','CLOSING_RETURN','SHORTAGE','OVERAGE','OPENING_BALANCE'))),
        vault_id uuid,
        primary key (id),
        constraint uq_cash_movements_no unique (tenant_id, movement_no)
    );

    create table cash_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bank_account_code varchar(40) not null,
        overage_account_code varchar(40) not null,
        shortage_account_code varchar(40) not null,
        tenant_id uuid not null,
        till_account_code varchar(40) not null,
        transit_account_code varchar(40) not null,
        vault_account_code varchar(40) not null,
        vault_custody boolean,
        primary key (id),
        constraint uq_cash_settings_tenant unique (tenant_id)
    );

    create table charity_distributions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        bank_reference varchar(100),
        beneficiary varchar(200) not null,
        branch_id uuid,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        distribution_no varchar(30) not null,
        journal_entry_id uuid,
        proposed_by uuid not null,
        purpose varchar(500) not null,
        status varchar(20) not null check ((status in ('PROPOSED','PAID','REJECTED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table collateral_assets (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        asset_no varchar(30) not null,
        currency varchar(3) not null,
        description varchar(300) not null,
        file_ids varchar(2000),
        forced_sale_value numeric(19,2),
        insurance_expires_on date,
        insurance_policy_no varchar(60),
        insurer varchar(120),
        legal_case_id uuid,
        location varchar(300),
        market_value numeric(19,2),
        owner_customer_id uuid not null,
        reference varchar(100) not null,
        savings_account_id uuid,
        status varchar(20) not null check ((status in ('REGISTERED','PLEDGED','REPOSSESSED','DISPOSED','WITHDRAWN'))),
        tenant_id uuid not null,
        type varchar(30) not null check ((type in ('LAND','VEHICLE','LIVESTOCK','EQUIPMENT','HOUSEHOLD_ASSETS','SAVINGS','OTHER'))),
        valued_on date,
        primary key (id),
        constraint uk_collateral_asset_no unique (tenant_id, asset_no)
    );

    create table collateral_pledges (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        application_id uuid not null,
        application_no varchar(40) not null,
        asset_id uuid not null,
        currency varchar(3) not null,
        end_reason varchar(300),
        lien_file_id uuid,
        lien_reference varchar(100),
        lien_registry varchar(120),
        loan_id uuid,
        loan_no varchar(40),
        owner_consent_file_id uuid,
        perfected_at timestamp(6),
        perfected_by uuid,
        proposed_by uuid not null,
        release_file_id uuid,
        release_requested_by uuid,
        released_at timestamp(6),
        released_by uuid,
        savings_hold_id uuid,
        status varchar(20) not null check ((status in ('PROPOSED','PERFECTED','ACTIVE','RELEASE_DUE','RELEASE_REQUESTED','RELEASED','CANCELLED','ENFORCED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table collateral_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        insurance_notice_days integer not null,
        max_valuation_age_months integer not null,
        min_cover_percent numeric(7,2) not null,
        revaluation_months integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_collateral_settings_tenant unique (tenant_id)
    );

    create table collateral_valuations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        asset_id uuid not null,
        comment varchar(300),
        decided_by uuid,
        forced_sale_value numeric(19,2) not null,
        market_value numeric(19,2) not null,
        recorded_by uuid not null,
        report_file_id uuid,
        status varchar(20) not null check ((status in ('PENDING','APPROVED','REJECTED'))),
        valued_on date not null,
        valuer varchar(150) not null,
        primary key (id)
    );

    create table collection_actions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        actor_id uuid,
        at timestamp(6) not null,
        case_id uuid not null,
        latitude numeric(9,6),
        longitude numeric(9,6),
        notes varchar(4000),
        outcome varchar(20) not null check ((outcome in ('PROMISE','DISPUTE','UNREACHABLE','REFUSED','PAID','NO_ANSWER','SENT','DONE'))),
        tenant_id uuid not null,
        type varchar(20) not null check ((type in ('CALL','VISIT','SMS','LETTER','GUARANTOR_NOTICE','SAVINGS_OFFSET','NOTE'))),
        primary key (id)
    );

    create table collection_bucket_owners (
        settings_id uuid DEFAULT gen_random_uuid() not null,
        user_ids varchar(2000),
        bucket varchar(20) not null check ((bucket in ('B1_30','B31_60','B61_90','B91_180','B180_PLUS'))),
        primary key (settings_id, bucket)
    );

    create table collection_offsets (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        case_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        loan_transaction_id uuid,
        reason varchar(500) not null,
        savings_account_id uuid not null,
        savings_transaction_id uuid,
        status varchar(20) not null check ((status in ('PENDING','POSTED','REJECTED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table collection_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        contact_from_hour integer not null,
        contact_on_sunday boolean not null,
        contact_to_hour integer not null,
        letter_interval_days integer not null,
        max_contacts_per_day integer not null,
        max_contacts_per_week integer not null,
        promise_grace_days integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_collection_settings_tenant unique (tenant_id)
    );

    create table committee_members (
        committee_id uuid DEFAULT gen_random_uuid() not null,
        member_role varchar(255) not null check ((member_role in ('CHAIR','SECRETARY','MEMBER'))),
        user_id uuid not null
    );

    create table committees (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        name varchar(150) not null,
        org_unit_id uuid not null,
        quorum integer not null,
        tenant_id uuid not null,
        type varchar(255) not null check ((type in ('BRANCH_CREDIT','REGIONAL_CREDIT','HEAD_OFFICE_CREDIT','BOARD_CREDIT','OTHER'))),
        primary key (id)
    );

    create table complaint_notes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        complaint_id uuid not null,
        file_ids varchar(1000),
        note varchar(2000) not null,
        primary key (id)
    );

    create table complaint_remedies (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        complaint_id uuid not null,
        decided_by uuid,
        proposed_by uuid not null,
        reason varchar(500) not null,
        status varchar(20) not null check ((status in ('PROPOSED','APPLIED','REJECTED'))),
        target_id uuid not null,
        transaction_id uuid,
        type varchar(20) not null check ((type in ('REFUND','PENALTY_WAIVER'))),
        primary key (id)
    );

    create table cons_eliminations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        close_id uuid not null,
        description varchar(300) not null,
        lines text not null,
        match_id uuid,
        status varchar(20) not null check ((status in ('PROPOSED','APPROVED'))),
        primary key (id)
    );

    create table cons_group_closes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        closed_at timestamp(6),
        closed_by uuid,
        consolidated_at timestamp(6),
        consolidated_by uuid,
        eliminations_approved_by uuid,
        eliminations_proposed_by uuid,
        entities text,
        group_id uuid not null,
        period varchar(7) not null,
        prepared_by uuid not null,
        rates text,
        statements text,
        status varchar(30) not null check ((status in ('PREPARED','MATCHED','ELIMINATIONS_APPROVED','CONSOLIDATED','CLOSED'))),
        primary key (id),
        constraint uq_cons_group_closes unique (group_id, period)
    );

    create table cons_group_entities (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accepted_at timestamp(6),
        accepted_by uuid,
        base_currency varchar(3) not null,
        country_code varchar(2),
        equity_rate numeric(24,10),
        group_id uuid not null,
        legal_name varchar(200) not null,
        ownership_percent numeric(7,4) not null,
        parent boolean not null,
        regulator varchar(100),
        status varchar(20) not null check ((status in ('INVITED','ACTIVE','DECLINED','LEFT'))),
        tenant_code varchar(50) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_cons_group_entities unique (group_id, tenant_id)
    );

    create table cons_groups (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        code varchar(30) not null,
        group_currency varchar(3) not null,
        match_tolerance numeric(19,4) not null,
        name varchar(150) not null,
        parent_tenant_id uuid not null,
        primary key (id),
        constraint uq_cons_groups_code unique (code)
    );

    create table cons_ic_accounts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_code varchar(20) not null,
        counterparty_tenant_id uuid not null,
        group_id uuid not null,
        kind varchar(20) not null check ((kind in ('RECEIVABLE','PAYABLE','INCOME','EXPENSE','INVESTMENT','EQUITY'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_cons_ic_accounts unique (group_id, tenant_id, account_code)
    );

    create table cons_ic_matches (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount_a numeric(19,4) not null,
        amount_b numeric(19,4) not null,
        close_id uuid not null,
        difference numeric(19,4) not null,
        resolution varchar(1000),
        resolved_by uuid,
        status varchar(20) not null check ((status in ('MATCHED','MISMATCH','ACCEPTED'))),
        tenant_a uuid not null,
        tenant_b uuid not null,
        type varchar(20) not null check ((type in ('BALANCE','INCOME_EXPENSE','INVESTMENT_EQUITY'))),
        primary key (id)
    );

    create table consent_purposes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        code varchar(40) not null,
        default_expiry_days integer,
        description varchar(500),
        legal_basis varchar(30) not null check ((legal_basis in ('CONSENT','CONTRACT','LEGAL_OBLIGATION','LEGITIMATE_INTEREST'))),
        name varchar(150) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_consent_purposes_code unique (tenant_id, code)
    );

    create table consent_texts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        effective_from date not null,
        language varchar(5) not null,
        material boolean not null,
        purpose_id uuid not null,
        tenant_id uuid not null,
        text varchar(2000) not null,
        version_no integer not null,
        primary key (id),
        constraint uq_consent_texts_version unique (purpose_id, language, version_no)
    );

    create table consents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        channel varchar(20) not null check ((channel in ('BRANCH','FIELD','MOBILE_APP','USSD','WEB','CALL_CENTRE','SMS'))),
        customer_id uuid not null,
        evidence_ref varchar(200),
        expires_at timestamp(6),
        language varchar(5),
        purpose_code varchar(40) not null,
        purpose_id uuid not null,
        status varchar(20) not null check ((status in ('GRANTED','REFUSED','WITHDRAWN','EXPIRED'))),
        tenant_id uuid not null,
        text_id uuid,
        text_version integer,
        primary key (id)
    );

    create table credit_line_reviews (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        behaviour text,
        decision varchar(20) not null check ((decision in ('INCREASE','DECREASE','KEEP','FREEZE','CLOSE'))),
        line_id uuid not null,
        new_limit numeric(19,2) not null,
        old_limit numeric(19,2) not null,
        reason varchar(1000) not null,
        recommended varchar(20) not null check ((recommended in ('INCREASE','DECREASE','KEEP','FREEZE','CLOSE'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table credit_line_statements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        due_on date not null,
        interest numeric(19,2) not null,
        line_id uuid not null,
        minimum_due numeric(19,2) not null,
        paid numeric(19,2) not null,
        principal numeric(19,2) not null,
        statement_date date not null,
        status varchar(10) not null check ((status in ('OPEN','PAID','MISSED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_credit_line_statements unique (line_id, statement_date)
    );

    create table credit_line_transactions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        balance_after numeric(19,2) not null,
        business_date date not null,
        channel varchar(20),
        interest_part numeric(19,2) not null,
        journal_entry_id uuid,
        line_id uuid not null,
        principal_part numeric(19,2) not null,
        reference varchar(100) not null,
        requested_via varchar(20),
        tenant_id uuid not null,
        type varchar(20) not null check ((type in ('DRAWDOWN','REPAYMENT','INTEREST'))),
        primary key (id),
        constraint uq_credit_line_tx_ref unique (line_id, reference)
    );

    create table credit_lines (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        annual_rate numeric(9,4) not null,
        approved_at timestamp(6),
        approved_by uuid,
        auto_repay_account_id uuid,
        available_until date not null,
        branch_id uuid not null,
        closed_on date,
        credit_limit numeric(19,2) not null,
        currency varchar(3) not null,
        customer_id uuid not null,
        dpd integer not null,
        drawn_principal numeric(19,2) not null,
        interest_carry numeric(19,8) not null,
        interest_due numeric(19,2) not null,
        last_accrued_on date,
        line_no varchar(30) not null,
        min_payment_floor numeric(19,2) not null,
        min_payment_percent numeric(9,4) not null,
        next_review_on date not null,
        officer_id uuid not null,
        payment_days integer not null,
        proposal_reason varchar(1000),
        review_months integer not null,
        statement_day integer not null,
        status varchar(20) not null check ((status in ('PROPOSED','ACTIVE','FROZEN','EXPIRED','CLOSED','REJECTED'))),
        status_reason varchar(300),
        tenant_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_credit_lines_no unique (tenant_id, line_no)
    );

    create table crm_leads (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        acknowledged boolean not null,
        assigned_to uuid,
        branch_id uuid not null,
        campaign varchar(100),
        converted_at timestamp(6),
        customer_id uuid,
        disqualify_reason varchar(300),
        estimated_monthly_income numeric(19,2),
        full_name varchar(200) not null,
        id_number_index varchar(100),
        lead_no varchar(30) not null,
        location varchar(200),
        phone_enc varchar(300),
        phone_index varchar(100),
        phone_plain varchar(30),
        product_interest varchar(100),
        qualification_note varchar(1000),
        referrer_customer_id uuid,
        source varchar(20) not null check ((source in ('CAMPAIGN','REFERRAL','WALK_IN','USSD','WEB','FIELD'))),
        status varchar(20) not null check ((status in ('NEW','CONTACTED','QUALIFIED','DISQUALIFIED','CONVERTED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uk_lead_no unique (tenant_id, lead_no)
    );

    create table customer_addresses (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        city varchar(100),
        country_code varchar(2),
        district varchar(100),
        latitude numeric(10,7),
        address_line varchar(300),
        longitude numeric(10,7),
        address_line_enc varchar(900),
        position_enc varchar(300),
        is_primary boolean not null,
        region varchar(100),
        type varchar(255) not null check ((type in ('RESIDENCE','BUSINESS','POSTAL'))),
        customer_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table customer_branch_transfers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        from_branch_id uuid not null,
        journal_entry_ids varchar(500),
        moved varchar(500),
        new_officer_id uuid,
        reason varchar(500) not null,
        requested_by uuid not null,
        status varchar(20) not null check ((status in ('REQUESTED','COMPLETED','REJECTED'))),
        tenant_id uuid not null,
        to_branch_id uuid not null,
        transfer_no varchar(30) not null,
        primary key (id),
        constraint uk_branch_transfer_no unique (tenant_id, transfer_no)
    );

    create table customer_business_profiles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        business_type varchar(100),
        monthly_expenses numeric(19,4),
        monthly_revenue numeric(19,4),
        registration_no varchar(60),
        years_in_business integer,
        customer_id uuid DEFAULT gen_random_uuid() not null unique,
        primary key (id)
    );

    create table customer_change_requests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        change_type varchar(255) not null check ((change_type in ('SENSITIVE_UPDATE','STATUS_CHANGE','MERGE'))),
        customer_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        new_date_of_birth date,
        new_id_number varchar(60),
        new_phone varchar(20),
        new_business_name varchar(200),
        new_date_of_birth_enc varchar(200),
        new_first_name varchar(100),
        new_id_number_enc varchar(300),
        new_id_type varchar(255) check ((new_id_type in ('NATIONAL_ID','PASSPORT','VOTER_ID','DRIVING_LICENCE','BUSINESS_REGISTRATION'))),
        new_last_name varchar(100),
        new_middle_name varchar(100),
        new_phone_enc varchar(300),
        reason varchar(500) not null,
        requested_status varchar(255) check ((requested_status in ('LEAD','PROSPECT','PENDING_KYC','ACTIVE','DORMANT','BLOCKED','BLACKLISTED','DECEASED','CLOSED'))),
        status varchar(255) not null check ((status in ('PENDING_APPROVAL','APPROVED','REJECTED'))),
        status_expires_at date,
        survivor_id uuid,
        tenant_id uuid not null,
        primary key (id)
    );

    create table customer_complaints (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        assigned_to uuid,
        category varchar(40) not null,
        channel varchar(10) not null,
        complaint_no varchar(30) not null,
        customer_confirmed boolean,
        customer_id uuid not null,
        disputed_amount numeric(19,2),
        disputed_instalment_id uuid,
        due_at timestamp(6) not null,
        escalated_at timestamp(6),
        escalation_reason varchar(1000),
        external_deadline date,
        external_reference varchar(100),
        linked_id uuid,
        linked_type varchar(20),
        proposed_at timestamp(6),
        proposed_resolution varchar(2000),
        resolved_at timestamp(6),
        resolved_by uuid,
        response varchar(2000),
        root_cause varchar(30) check ((root_cause in ('STAFF_CONDUCT','PROCESS_ERROR','SYSTEM_ERROR','PRICING_DISCLOSURE','COLLECTIONS_CONDUCT','FRAUD','THIRD_PARTY','PRODUCT_DESIGN','CUSTOMER_MISUNDERSTANDING','NO_FAULT'))),
        severity varchar(10) check ((severity in ('LOW','MEDIUM','HIGH','CRITICAL'))),
        source varchar(10) check ((source in ('CUSTOMER','REGULATOR','OMBUDSMAN'))),
        status varchar(10) not null check ((status in ('OPEN','ASSIGNED','PROPOSED','ESCALATED','RESOLVED'))),
        team varchar(60),
        tenant_id uuid not null,
        text varchar(2000) not null,
        within_sla boolean,
        primary key (id),
        constraint uq_complaint_no unique (tenant_id, complaint_no)
    );

    create table customer_contacts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        phone varchar(20),
        name varchar(200) not null,
        phone_enc varchar(300),
        relationship varchar(60),
        type varchar(255) not null check ((type in ('NEXT_OF_KIN','REFERENCE'))),
        customer_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table customer_credentials (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        last_channel varchar(10),
        last_sign_in_at timestamp(6),
        locked_at timestamp(6),
        pin_failures integer not null,
        pin_hash varchar(100),
        pin_set_at timestamp(6),
        status varchar(10) not null check ((status in ('ACTIVE','LOCKED'))),
        tenant_id uuid not null,
        user_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_customer_credential unique (tenant_id, customer_id),
        constraint uq_customer_credential_user unique (user_id)
    );

    create table customer_employment (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        employer_name varchar(200),
        monthly_income numeric(19,4),
        occupation varchar(100),
        verified boolean not null,
        customer_id uuid DEFAULT gen_random_uuid() not null unique,
        primary key (id)
    );

    create table customer_groups (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid not null,
        centre_id uuid,
        constitution_file_id uuid,
        currency varchar(3) not null,
        cycle_no integer not null,
        formed_on date,
        group_no varchar(30) not null,
        latitude numeric(10,7),
        longitude numeric(10,7),
        meeting_day varchar(10) check ((meeting_day in ('MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'))),
        meeting_frequency varchar(10) not null check ((meeting_frequency in ('WEEKLY','BIWEEKLY','MONTHLY'))),
        meeting_place varchar(200),
        name varchar(120) not null,
        officer_id uuid not null,
        status varchar(20) not null check ((status in ('FORMING','ACTIVE','SUSPENDED','CLOSED'))),
        tenant_id uuid not null,
        type varchar(20) not null check ((type in ('SOLIDARITY','VILLAGE_BANK','VSLA'))),
        version bigint,
        primary key (id),
        constraint uq_group_no unique (tenant_id, group_no)
    );

    create table customer_joint_holders (
        customer_id uuid DEFAULT gen_random_uuid() not null,
        holder_id uuid DEFAULT gen_random_uuid() not null,
        primary key (customer_id, holder_id)
    );

    create table customer_name_tokens (
        customer_id uuid DEFAULT gen_random_uuid() not null,
        token_bidx varchar(64)
    );

    create table customer_otps (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        attempts integer not null,
        code_hash varchar(64),
        customer_id uuid,
        expires_at timestamp(6) not null,
        phone_masked varchar(20),
        purpose varchar(10) not null check ((purpose in ('SIGN_IN','PIN_RESET'))),
        tenant_id uuid not null,
        used_at timestamp(6),
        primary key (id)
    );

    create table customer_status_history (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        from_status varchar(255) check ((from_status in ('LEAD','PROSPECT','PENDING_KYC','ACTIVE','DORMANT','BLOCKED','BLACKLISTED','DECEASED','CLOSED'))),
        reason varchar(500),
        to_status varchar(255) not null check ((to_status in ('LEAD','PROSPECT','PENDING_KYC','ACTIVE','DORMANT','BLOCKED','BLACKLISTED','DECEASED','CLOSED'))),
        primary key (id)
    );

    create table customers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        activated_at timestamp(6),
        branch_id uuid,
        business_name_enc varchar(600),
        created_channel varchar(255) check ((created_channel in ('BRANCH','FIELD','SELF_SERVICE','MIGRATION'))),
        currency varchar(3),
        customer_no varchar(30) not null,
        date_of_birth_enc varchar(200),
        dependants integer,
        display_name_enc varchar(900),
        duplicate_justification varchar(500),
        email_enc varchar(500),
        email_bidx varchar(64),
        erased_at timestamp(6),
        first_name_enc varchar(400),
        gender varchar(255) check ((gender in ('FEMALE','MALE','OTHER'))),
        id_number_enc varchar(300),
        id_number_bidx varchar(64),
        id_type varchar(255) check ((id_type in ('NATIONAL_ID','PASSPORT','VOTER_ID','DRIVING_LICENCE','BUSINESS_REGISTRATION'))),
        kyc_status varchar(30),
        last_name_enc varchar(400),
        business_name varchar(200),
        date_of_birth date,
        display_name varchar(300),
        email varchar(255),
        first_name varchar(100),
        id_number varchar(60),
        last_name varchar(100),
        middle_name varchar(100),
        phone varchar(20),
        marital_status varchar(255) check ((marital_status in ('SINGLE','MARRIED','DIVORCED','WIDOWED','SEPARATED'))),
        merged_into_id uuid,
        middle_name_enc varchar(400),
        monthly_household_expenses numeric(19,4),
        officer_id uuid,
        phone_enc varchar(300),
        phone_bidx varchar(64),
        preferred_language varchar(10),
        segment varchar(255) check ((segment in ('SALARIED','BUSINESS_OWNER','FARMER','YOUTH','WOMEN','OTHER'))),
        status varchar(255) not null check ((status in ('LEAD','PROSPECT','PENDING_KYC','ACTIVE','DORMANT','BLOCKED','BLACKLISTED','DECEASED','CLOSED'))),
        status_expires_at date,
        status_reason varchar(500),
        tenant_id uuid not null,
        tin varchar(40),
        type varchar(255) not null check ((type in ('INDIVIDUAL','JOINT','BUSINESS'))),
        primary key (id),
        constraint uq_customers_tenant_no unique (tenant_id, customer_no)
    );

    create table data_keys (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        destroyed_at timestamp(6),
        key_version integer not null,
        master_key_id varchar(40),
        purpose varchar(20) not null check ((purpose in ('ENCRYPTION','BLIND_INDEX'))),
        retired_at timestamp(6),
        rotate_by date,
        scope_key varchar(40) not null,
        status varchar(20) not null check ((status in ('ACTIVE','RETIRED','DESTROYED'))),
        tenant_id uuid,
        wrapped_secret varchar(200),
        primary key (id),
        constraint uq_data_keys_version unique (scope_key, purpose, key_version)
    );

    create table data_subject_requests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        channel varchar(20) not null check ((channel in ('BRANCH','FIELD','MOBILE_APP','USSD','WEB','CALL_CENTRE','SMS'))),
        completed_at timestamp(6),
        completed_by uuid,
        customer_id uuid not null,
        details varchar(1000),
        due_date date not null,
        export_sha256 varchar(64),
        outcome varchar(2000),
        request_no varchar(30) not null,
        status varchar(20) not null check ((status in ('RECEIVED','VERIFIED','COMPLETED','PARTIAL','REJECTED'))),
        tenant_id uuid not null,
        type varchar(30) not null check ((type in ('ACCESS','PORTABILITY','CORRECTION','ERASURE','OBJECTION','AUTOMATED_DECISION_REVIEW'))),
        verification_method varchar(100),
        verified_at timestamp(6),
        verified_by uuid,
        primary key (id)
    );

    create table debt_burden_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bureau_max_age_days integer not null,
        bureau_required boolean not null,
        max_concurrent_lenders integer not null,
        max_debt_service_percent numeric(9,4) not null,
        max_other_lender_dpd integer,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_debt_burden_settings_tenant unique (tenant_id)
    );

    create table debt_checks (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid not null,
        customer_id uuid not null,
        debt_service_percent numeric(9,2),
        enquiry_id uuid,
        lenders integer,
        monthly_income numeric(19,2),
        new_monthly numeric(19,2) not null,
        other_debt_source varchar(20) not null,
        other_monthly numeric(19,2) not null,
        own_monthly numeric(19,2) not null,
        reasons varchar(1000),
        stage varchar(20) not null,
        stopped boolean not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table delinquency_cases (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount_overdue numeric(19,2) not null,
        assigned_to uuid,
        branch_id uuid not null,
        broken_promises integer not null,
        bucket varchar(20) not null check ((bucket in ('B1_30','B31_60','B61_90','B91_180','B180_PLUS'))),
        close_reason varchar(200),
        closed_on date,
        currency varchar(3) not null,
        customer_id uuid not null,
        dpd integer not null,
        first_bucket varchar(20) not null check ((first_bucket in ('B1_30','B31_60','B61_90','B91_180','B180_PLUS'))),
        last_action_at timestamp(6),
        last_letter_on date,
        letters_sent integer not null,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        opened_on date not null,
        principal_outstanding numeric(19,2) not null,
        priority_score integer not null,
        status varchar(20) not null check ((status in ('OPEN','CURED','CLOSED'))),
        tenant_id uuid not null,
        worst_bucket varchar(20) not null check ((worst_bucket in ('B1_30','B31_60','B61_90','B91_180','B180_PLUS'))),
        primary key (id)
    );

    create table document_signing_keys (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        certificate_pem text not null,
        key_ref varchar(150) not null,
        private_key_enc varchar(2000),
        status varchar(10) not null check ((status in ('ACTIVE','RETIRED'))),
        tenant_id uuid not null,
        valid_until timestamp(6) not null,
        primary key (id)
    );

    create table ecl_loan_flags (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        clear_reason varchar(500),
        cleared_at timestamp(6),
        cleared_by uuid,
        kind varchar(20) not null check ((kind in ('WATCH_LIST','RESTRUCTURED','LEGAL'))),
        loan_id uuid not null,
        loan_no varchar(30) not null,
        reason varchar(500) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table ecl_overlays (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        branch_id uuid,
        carried_from_id uuid,
        expires_on date not null,
        product_id uuid,
        reason varchar(500) not null,
        run_id uuid not null,
        stage integer,
        tenant_id uuid not null,
        primary key (id)
    );

    create table ecl_parameters (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        lgd_percent numeric(9,4) not null,
        pd_percent numeric(9,4) not null,
        product_id uuid,
        stage integer not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table ecl_results (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        currency varchar(3) not null,
        dpd integer not null,
        ead numeric(19,2) not null,
        ecl numeric(19,2) not null,
        horizon_months integer not null,
        lgd numeric(12,8) not null,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        pd numeric(12,8) not null,
        pd12 numeric(12,8) not null,
        previous_stage integer,
        product_id uuid not null,
        run_id uuid not null,
        stage integer not null,
        stage_reason varchar(200) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table ecl_runs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        as_of date not null,
        base_currency varchar(3) not null,
        ead numeric(19,2) not null,
        journal_entry_id uuid,
        loans integer not null,
        modelled_ecl numeric(19,2) not null,
        overlay_total numeric(19,2) not null,
        parameters_used varchar(4000) not null,
        previous_run_id uuid,
        review_comment varchar(500),
        run_no varchar(30) not null,
        status varchar(20) not null check ((status in ('CALCULATED','APPROVED','REJECTED','SUPERSEDED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ecl_runs_no unique (tenant_id, run_no)
    );

    create table ecl_scenarios (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        lgd_multiplier numeric(9,4) not null,
        name varchar(40) not null,
        pd_multiplier numeric(9,4) not null,
        tenant_id uuid not null,
        weight_percent numeric(9,4) not null,
        primary key (id)
    );

    create table ecl_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        allowance_account varchar(40) not null,
        enabled boolean not null,
        expense_account varchar(40) not null,
        stage2_dpd integer not null,
        stage3_dpd integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ecl_settings_tenant unique (tenant_id)
    );

    create table eod_run_steps (
        run_id uuid DEFAULT gen_random_uuid() not null,
        finished_at timestamp(6),
        message varchar(4000),
        step varchar(255) not null check ((step in ('PRECHECKS','LOANS','SAVINGS','CREDIT_LINES','PAR_CLASSIFICATION','DELINQUENCY','FX_REVALUATION','RECONCILIATION','PROVISIONING','ECL','CLOSE_DAY'))),
        step_status varchar(255) not null check ((step_status in ('PENDING','DONE','SKIPPED','FAILED'))),
        position integer not null,
        primary key (run_id, position)
    );

    create table eod_runs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        attempts integer not null,
        business_date date not null,
        finished_at timestamp(6),
        status varchar(255) not null check ((status in ('RUNNING','BLOCKED','FAILED','COMPLETED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_eod_runs_date unique (tenant_id, business_date)
    );

    create table eod_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        allowance_account varchar(40) not null,
        current_rate numeric(9,4) not null,
        doubtful_rate numeric(9,4) not null,
        especially_mentioned_rate numeric(9,4) not null,
        loss_rate numeric(9,4) not null,
        provision_expense_account varchar(40) not null,
        substandard_rate numeric(9,4) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_eod_settings_tenant unique (tenant_id)
    );

    create table field_alerts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        alert_date date not null,
        closed_at timestamp(6),
        closed_by uuid,
        closing_note varchar(500),
        dedupe_key varchar(200) not null,
        detail varchar(1000) not null,
        kind varchar(20) not null check ((kind in ('CASH_OVER_LIMIT','GPS_CLUSTER','FAR_FROM_CLIENT','MISSED_VISIT'))),
        officer_id uuid not null,
        status varchar(10) not null check ((status in ('OPEN','CLOSED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table field_assignments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        officer_user_id uuid not null,
        org_unit_id uuid not null,
        tenant_id uuid not null,
        valid_from date not null,
        valid_to date,
        primary key (id)
    );

    create table field_cash_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        branch_id uuid,
        currency varchar(3) not null,
        customer_id uuid,
        device_id varchar(100),
        handover_id uuid,
        kind varchar(25) not null check ((kind in ('LOAN_COLLECTION','SAVINGS_COLLECTION','DISPUTED_COLLECTION','HANDOVER','SHORTAGE','REFUND'))),
        latitude numeric(10,7),
        longitude numeric(10,7),
        occurred_at timestamp(6),
        officer_id uuid not null,
        receipt_no varchar(30),
        reference varchar(100),
        tenant_id uuid not null,
        primary key (id)
    );

    create table field_cash_handovers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        channel varchar(20) not null,
        currency varchar(3) not null,
        declared numeric(19,2) not null,
        expected numeric(19,2) not null,
        handover_no varchar(30) not null,
        journal_entry_id uuid,
        officer_id uuid not null,
        received numeric(19,2),
        received_at timestamp(6),
        received_by uuid,
        reference varchar(100),
        review_comment varchar(500),
        reviewed_by uuid,
        status varchar(20) not null check ((status in ('PENDING','RECEIVED','VARIANCE_REVIEW','SHORTAGE_CHARGED','INVESTIGATION','CLOSED'))),
        tenant_id uuid not null,
        variance numeric(19,2),
        primary key (id)
    );

    create table field_devices (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        device_id varchar(100) not null,
        last_receipt_no bigint,
        last_seen_at timestamp(6),
        last_sync_at timestamp(6),
        last_sync_token varchar(40),
        model varchar(100),
        platform varchar(30),
        public_key varchar(2000),
        receipt_prefix varchar(10) not null,
        status varchar(20) not null check ((status in ('PENDING','ACTIVE','REVOKED','WIPE_PENDING','WIPED'))),
        tenant_id uuid not null,
        user_id uuid not null,
        version bigint,
        wipe_reason varchar(300),
        wipe_requested_by uuid,
        primary key (id),
        constraint uq_field_device unique (tenant_id, device_id),
        constraint uq_field_receipt_prefix unique (tenant_id, receipt_prefix)
    );

    create table field_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        cash_in_hand_limit numeric(19,2) not null,
        cluster_collections integer not null,
        cluster_radius_meters integer not null,
        far_from_client_meters integer not null,
        offline_expiry_hours integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_field_settings_tenant unique (tenant_id)
    );

    create table field_visits (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        check_in_at timestamp(6) not null,
        check_out_at timestamp(6),
        client_id varchar(100),
        customer_id uuid,
        device_id varchar(100),
        group_id uuid,
        in_lat numeric(10,7),
        in_lon numeric(10,7),
        notes varchar(2000),
        officer_id uuid not null,
        out_lat numeric(10,7),
        out_lon numeric(10,7),
        outcome varchar(40),
        photo_file_ids varchar(1000),
        tenant_id uuid not null,
        primary key (id)
    );

    create table fiscal_periods (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        close_count integer not null,
        closed_at timestamp(6),
        closed_by uuid,
        period varchar(7) not null,
        reopen_reason varchar(500),
        reopened_at timestamp(6),
        reopened_by uuid,
        status varchar(255) not null check ((status in ('OPEN','CLOSED','REOPENED'))),
        tenant_id uuid not null,
        year_end_entry_id uuid,
        primary key (id),
        constraint uq_fiscal_periods_tenant_period unique (tenant_id, period)
    );

    create table fraud_actions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,4),
        case_id uuid not null,
        kind varchar(30) not null check ((kind in ('FREEZE_DISBURSEMENTS','LIFT_FREEZE','BLOCK_CUSTOMER','REVERSE','RECOVER','HR_LEGAL'))),
        note varchar(1000) not null,
        reference varchar(100),
        subject_id uuid,
        primary key (id)
    );

    create table fraud_alerts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        alert_no varchar(30) not null,
        case_id uuid,
        dedupe_key varchar(200) not null,
        evidence text,
        occurrences integer not null,
        rule_code varchar(40) not null,
        score integer not null,
        status varchar(20) not null check ((status in ('OPEN','DISMISSED','ESCALATED'))),
        subject_id uuid,
        subject_label varchar(200),
        subject_type varchar(30) not null check ((subject_type in ('CUSTOMER','APPLICATION','OFFICER','USER','PAYMENT','GROUP_OF_CUSTOMERS'))),
        summary varchar(1000) not null,
        tenant_id uuid not null,
        triage_reason varchar(1000),
        triaged_at timestamp(6),
        triaged_by uuid,
        type varchar(20) not null check ((type in ('IDENTITY','GHOST_LOAN','COLLECTION','PAYMENT','ADMIN_ABUSE','RING'))),
        primary key (id),
        constraint uq_fraud_alerts_dedupe unique (tenant_id, dedupe_key)
    );

    create table fraud_blacklist (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        case_id uuid,
        kind varchar(20) not null check ((kind in ('ID_NUMBER','PHONE'))),
        label varchar(100) not null,
        reason varchar(500) not null,
        removal_reason varchar(500),
        removed_at timestamp(6),
        removed_by uuid,
        status varchar(20) not null check ((status in ('ACTIVE','REMOVED'))),
        tenant_id uuid not null,
        value_index varchar(200) not null,
        primary key (id)
    );

    create table fraud_cases (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        assigned_to uuid,
        case_no varchar(30) not null,
        closed_at timestamp(6),
        closed_by uuid,
        freeze_disbursements boolean not null,
        opened_by uuid,
        outcome varchar(20) check ((outcome in ('CONFIRMED_FRAUD','NOT_FRAUD','INCONCLUSIVE'))),
        root_cause varchar(1000),
        rule_tuning varchar(1000),
        status varchar(20) not null check ((status in ('OPEN','INVESTIGATING','ACTIONED','CLOSED'))),
        subjects text not null,
        tenant_id uuid not null,
        title varchar(300) not null,
        type varchar(20) not null check ((type in ('IDENTITY','GHOST_LOAN','COLLECTION','PAYMENT','ADMIN_ABUSE','RING'))),
        primary key (id),
        constraint uq_fraud_cases_no unique (tenant_id, case_no)
    );

    create table fraud_evidence (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        case_id uuid not null,
        content text,
        description varchar(300) not null,
        file_id uuid,
        kind varchar(20) not null check ((kind in ('AUDIT_TRAIL','DEVICES_AND_GPS','DOCUMENT','NOTE'))),
        sha256 varchar(64) not null,
        primary key (id)
    );

    create table fraud_scan_state (
        name varchar(40) not null,
        last_id bigint not null,
        primary key (name)
    );

    create table fraud_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        alert_score integer not null,
        export_threshold integer not null,
        far_collections integer not null,
        freeze_score integer not null,
        handover_days integer not null,
        ring_alert_score integer not null,
        ring_min_size integer not null,
        shared_phone_alert integer not null,
        shared_phone_block integer not null,
        tenant_id uuid not null,
        visit_window_days integer not null,
        work_end_hour integer not null,
        work_start_hour integer not null,
        primary key (id),
        constraint uq_fraud_settings_tenant unique (tenant_id)
    );

    create table fx_quotes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        currency varchar(3) not null,
        quote_currency varchar(3) not null,
        rate numeric(19,8) not null,
        rate_date date not null,
        source varchar(20) not null check ((source in ('CENTRAL_BANK','MARKET','MANUAL'))),
        primary key (id)
    );

    create table fx_rates (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        basis varchar(500),
        currency varchar(3) not null,
        quote_currency varchar(3) not null,
        rate numeric(19,8) not null,
        rate_date date not null,
        status varchar(20) not null check ((status in ('PUBLISHED','PENDING_APPROVAL','REJECTED','SUPERSEDED'))),
        submitted_by uuid,
        primary key (id)
    );

    create table fx_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        gain_account varchar(20) not null,
        loss_account varchar(20) not null,
        spread_percent numeric(9,4) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_fx_settings_tenant unique (tenant_id)
    );

    create table gl_accounts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        code varchar(40) not null,
        currency varchar(3),
        description varchar(500),
        header boolean not null,
        name varchar(150) not null,
        parent_id uuid,
        status varchar(255) not null check ((status in ('ACTIVE','INACTIVE'))),
        system_account varchar(255) check ((system_account in ('RETAINED_EARNINGS'))),
        tenant_id uuid not null,
        type varchar(255) not null check ((type in ('ASSET','LIABILITY','EQUITY','INCOME','EXPENSE'))),
        primary key (id),
        constraint uq_gl_accounts_tenant_code unique (tenant_id, code)
    );

    create table group_fund_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        branch_id uuid not null,
        currency varchar(3) not null,
        customer_id uuid,
        fund varchar(20) not null check ((fund in ('GROUP_SAVINGS','SOCIAL'))),
        group_id uuid not null,
        journal_entry_id uuid,
        meeting_id uuid,
        narration varchar(300) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table group_loan_applications (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        cycle_no integer not null,
        disbursed_at timestamp(6),
        endorsement_file_id uuid,
        endorsement_meeting_id uuid,
        group_id uuid not null,
        members text not null,
        product_id uuid not null,
        reference varchar(30) not null,
        status varchar(20) not null check ((status in ('DRAFTED','SUBMITTED','DISBURSED','CANCELLED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table group_meeting_lines (
        meeting_id uuid DEFAULT gen_random_uuid() not null,
        co_member_cover numeric(19,2),
        customer_id uuid not null,
        display_name varchar(200),
        fine numeric(19,2),
        group_fund numeric(19,2),
        group_fund_cover numeric(19,2),
        late boolean not null,
        present boolean not null,
        repaid numeric(19,2),
        repayment_due numeric(19,2),
        saved numeric(19,2),
        savings_due numeric(19,2),
        shares_bought integer,
        social_fund numeric(19,2),
        social_payout numeric(19,2),
        uncovered numeric(19,2),
        vsla_loan_repaid numeric(19,2),
        vsla_loan_taken numeric(19,2),
        position integer not null,
        primary key (meeting_id, position)
    );

    create table group_meetings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        confirm_code_hash varchar(64),
        confirm_code_sent_at timestamp(6),
        confirmed_at timestamp(6),
        confirmed_with varchar(20),
        group_id uuid not null,
        handover_channel varchar(20),
        handover_reference varchar(100),
        handover_total numeric(19,2),
        journal_entry_id uuid,
        kind varchar(10) not null check ((kind in ('REGULAR','TRAINING'))),
        latitude numeric(10,7),
        longitude numeric(10,7),
        meeting_date date not null,
        meeting_no varchar(30) not null,
        member_count integer,
        minutes varchar(4000),
        minutes_file_id uuid,
        posted_at timestamp(6),
        posted_by uuid,
        present_count integer,
        status varchar(10) not null check ((status in ('OPEN','SUBMITTED','CONFIRMED','POSTED'))),
        submitted_at timestamp(6),
        tenant_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_group_meeting unique (group_id, meeting_date, kind)
    );

    create table group_members (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        customer_no varchar(30),
        display_name varchar(200),
        group_id uuid not null,
        guarantee_signed_at timestamp(6),
        joined_on date not null,
        left_on date,
        left_reason varchar(300),
        role varchar(20) not null check ((role in ('MEMBER','CHAIR','TREASURER','SECRETARY'))),
        tenant_id uuid not null,
        term_ends_on date,
        primary key (id)
    );

    create table group_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        absence_fine numeric(19,2) not null,
        attendance_meetings integer not null,
        cover_from_group_fund boolean not null,
        group_fund_per_meeting numeric(19,2) not null,
        late_fine numeric(19,2) not null,
        max_members integer not null,
        min_attendance_percent integer not null,
        min_members integer not null,
        next_cycle_increase_percent integer not null,
        one_borrowing_group boolean not null,
        savings_per_meeting numeric(19,2) not null,
        savings_product_id uuid,
        social_fund_per_meeting numeric(19,2) not null,
        tenant_id uuid not null,
        training_sessions integer not null,
        primary key (id),
        constraint uq_group_settings_tenant unique (tenant_id)
    );

    create table household_members (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        age_band varchar(20),
        monthly_income_contribution numeric(19,4),
        relationship varchar(60) not null,
        customer_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table inbound_credits (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        currency varchar(3) not null,
        debtor_account varchar(40),
        debtor_name varchar(140),
        end_to_end_id varchar(35) not null,
        journal_entry_id uuid,
        note varchar(300),
        remittance varchar(140),
        source varchar(10) not null,
        status varchar(10) not null check ((status in ('APPLIED','SUSPENSE'))),
        target_id uuid,
        target_type varchar(10),
        tenant_id uuid not null,
        transaction_id uuid,
        uetr varchar(36),
        primary key (id),
        constraint uq_inbound_credit_e2e unique (tenant_id, end_to_end_id)
    );

    create table inbound_messages (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        channel varchar(10) not null,
        customer_id uuid,
        handled_at timestamp(6),
        handled_by uuid,
        keyword varchar(10),
        note varchar(500),
        provider_message_id varchar(100) not null,
        sender_last_digits varchar(4),
        status varchar(20) not null check ((status in ('HANDLED','UNHANDLED','UNKNOWN_SENDER','CLOSED'))),
        tenant_id uuid not null,
        text varchar(640) not null,
        primary key (id),
        constraint uk_inbound_provider_id unique (tenant_id, provider_message_id)
    );

    create table insurance_claims (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        applied_to_loan numeric(19,2),
        approved_amount numeric(19,2),
        beneficiary_account_id uuid,
        claim_no varchar(30) not null,
        claim_type varchar(20) not null check ((claim_type in ('DEATH','DISABILITY','ASSET_LOSS','HEALTH'))),
        decided_at timestamp(6),
        decided_by uuid,
        decision_reason varchar(500),
        description varchar(1000) not null,
        event_date date not null,
        file_ids varchar(1000) not null,
        filed_by uuid not null,
        insurer_reference varchar(100),
        paid_by uuid,
        paid_to_beneficiary numeric(19,2),
        payment_reference varchar(100),
        policy_id uuid not null,
        status varchar(20) not null check ((status in ('FILED','APPROVED','REJECTED','PAID'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table insurance_covers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        cover_type varchar(20) not null check ((cover_type in ('CREDIT_LIFE','LOAN_PROTECTION','ASSET','HEALTH'))),
        fee_code varchar(30) not null,
        insurer_id uuid not null,
        product_id uuid not null,
        tenant_id uuid not null,
        term_months integer,
        primary key (id),
        constraint uk_insurance_cover_product unique (tenant_id, product_id, cover_type)
    );

    create table insurance_policies (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        cover_id uuid not null,
        cover_type varchar(20) not null check ((cover_type in ('CREDIT_LIFE','LOAN_PROTECTION','ASSET','HEALTH'))),
        currency varchar(3) not null,
        customer_id uuid not null,
        end_date date not null,
        insurer_id uuid not null,
        insurer_policy_no varchar(60),
        loan_id uuid not null,
        loan_no varchar(40) not null,
        policy_ref varchar(30) not null,
        premium numeric(19,2) not null,
        remittance_id uuid,
        start_date date not null,
        status varchar(25) not null check ((status in ('PENDING_REGISTRATION','ACTIVE','CLAIMED','EXPIRED','LAPSED'))),
        sum_insured numeric(19,2) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_policy_loan_cover unique (loan_id, cover_id)
    );

    create table insurers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        api_url varchar(300),
        branch_id uuid not null,
        claims_contact varchar(200),
        licence_ref varchar(100) not null,
        name varchar(200) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table journal_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        book varchar(20) check ((book in ('ALL','IFRS','REGULATORY','LOCAL_GAAP'))),
        business_date date not null,
        currency varchar(3) not null,
        description varchar(500) not null,
        entry_no varchar(30) not null,
        event_type varchar(60) not null,
        posted_at timestamp(6),
        reason varchar(500),
        reversal_of_id uuid,
        reversed_by_id uuid,
        review_comment varchar(500),
        source varchar(255) not null check ((source in ('SYSTEM','MANUAL','REVERSAL','YEAR_END'))),
        source_event_id varchar(120),
        status varchar(255) not null check ((status in ('PENDING_APPROVAL','POSTED','REJECTED'))),
        supporting_document_id uuid,
        tenant_id uuid not null,
        value_date date,
        primary key (id),
        constraint uq_journal_entries_no unique (tenant_id, entry_no),
        constraint uq_journal_entries_event unique (tenant_id, source_event_id)
    );

    create table journal_lines (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        base_credit numeric(19,2),
        base_debit numeric(19,2),
        business_date date not null,
        credit numeric(19,2) not null,
        currency varchar(3) not null,
        customer_id uuid,
        debit numeric(19,2) not null,
        entry_id uuid not null,
        fx_rate numeric(19,8),
        gl_account_id uuid not null,
        line_no integer not null,
        narration varchar(300),
        org_unit_id uuid not null,
        product_id uuid,
        tax_base numeric(19,4),
        tenant_id uuid not null,
        primary key (id)
    );

    create table key_facts_deliveries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        audio_file_id uuid,
        channel varchar(20) not null check ((channel in ('PRINTED','SMS','READ_ALOUD','AUDIO_RECORDING','APP'))),
        language varchar(5) not null,
        note varchar(500),
        offer_id uuid not null,
        script_sha256 varchar(64),
        tenant_id uuid not null,
        primary key (id)
    );

    create table key_operations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        action varchar(20) not null check ((action in ('ROTATE','DESTROY'))),
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        reason varchar(500) not null,
        scope_key varchar(40) not null,
        status varchar(20) not null check ((status in ('PENDING','APPROVED','REJECTED'))),
        primary key (id)
    );

    create table kyc_checks (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        check_type varchar(255) not null check ((check_type in ('NATIONAL_ID','FACE_MATCH','LIVENESS','ADDRESS'))),
        checked_at timestamp(6) not null,
        note varchar(500),
        provider varchar(60) not null,
        result varchar(255) not null check ((result in ('PASSED','FAILED','UNAVAILABLE'))),
        score numeric(5,4),
        kyc_profile_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table kyc_documents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        doc_type varchar(255) not null check ((doc_type in ('NATIONAL_ID_OR_PASSPORT','PROOF_OF_ADDRESS','PASSPORT_PHOTO','CUSTOMER_SIGNATURE','INCOME_PROOF','CERTIFICATE_OF_INCORPORATION','BUSINESS_LICENSE','TAX_IDENTIFICATION_CERTIFICATE','VAT_REGISTRATION_CERTIFICATE','MEMORANDUM_AND_ARTICLES_OF_ASSOCIATION','POWER_OF_ATTORNEY','BANK_REFERENCE_LETTER','REGULATORY_CERTIFICATE','LOAN_AGREEMENT','COLLATERAL_DOCUMENT','GUARANTOR_DOCUMENT','GROUP_CONSTITUTION','MEETING_MINUTES','REGULATORY_RETURN','SOCIAL_PERFORMANCE_REPORT','TENANT_LOGO','PORTAL_DOCUMENTS','OTHER'))),
        document_number_enc varchar(300),
        expiry_date date,
        file_id uuid not null,
        issue_date date,
        document_number varchar(60),
        review_note varchar(500),
        status varchar(255) not null check ((status in ('PENDING','ACCEPTED','REJECTED'))),
        kyc_profile_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table kyc_profiles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        customer_id uuid not null,
        decision_reason varchar(500),
        first_approved_at timestamp(6),
        first_approved_by uuid,
        next_review_date date,
        pep boolean not null,
        risk_level varchar(255) check ((risk_level in ('LOW','MEDIUM','HIGH'))),
        source_of_funds varchar(1000),
        status varchar(255) not null check ((status in ('NOT_STARTED','SUBMITTED','UNDER_REVIEW','RETURNED','APPROVED','REJECTED','REVIEW_DUE','EXPIRED'))),
        submitted_at timestamp(6),
        submitted_by uuid,
        tenant_id uuid not null,
        tier varchar(255) check ((tier in ('BASIC','STANDARD','ENHANCED'))),
        primary key (id),
        constraint uq_kyc_profiles_tenant_customer unique (tenant_id, customer_id)
    );

    create table kyc_tier_limits (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        currency varchar(3) not null,
        max_balance numeric(19,2),
        max_daily_debits numeric(19,2),
        max_monthly_credits numeric(19,2),
        tenant_id uuid not null,
        tier varchar(20) not null check ((tier in ('BASIC','STANDARD','ENHANCED'))),
        primary key (id),
        constraint uk_kyc_tier_limit unique (tenant_id, tier, currency)
    );

    create table legal_cases (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        applied_to_loan numeric(19,2),
        asset_description varchar(500),
        assignee varchar(20) check ((assignee in ('INTERNAL_LEGAL','ADVOCATE','AUCTION_HOUSE'))),
        assignee_name varchar(200),
        branch_id uuid not null,
        buyer varchar(200),
        case_no varchar(30) not null,
        costs_recovered numeric(19,2),
        currency varchar(3) not null,
        customer_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        dpd_at_recommendation integer not null,
        loan_id uuid not null,
        loan_no varchar(40) not null,
        outstanding_at_recommendation numeric(19,2) not null,
        reason varchar(1000) not null,
        recommended_by uuid not null,
        repossessed_on date,
        sale_proceeds numeric(19,2),
        sale_recorded_by uuid,
        sale_reference varchar(100),
        shortfall numeric(19,2),
        shortfall_action varchar(300),
        sold_on date,
        status varchar(20) not null check ((status in ('RECOMMENDED','APPROVED','REJECTED','IN_PROGRESS','SALE_PENDING','SOLD','CLOSED'))),
        surplus_refunded numeric(19,2),
        tenant_id uuid not null,
        valuation numeric(19,2),
        primary key (id),
        constraint uk_legal_case_no unique (tenant_id, case_no)
    );

    create table legal_costs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        approved_by uuid,
        bank_reference varchar(100),
        case_id uuid not null,
        description varchar(300) not null,
        invoice_file_id uuid,
        recorded_by uuid not null,
        status varchar(20) not null check ((status in ('RECORDED','PAID','REJECTED'))),
        primary key (id)
    );

    create table legal_holds (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        reason varchar(500) not null,
        release_reason varchar(500),
        released_at timestamp(6),
        released_by uuid,
        review_by date not null,
        scope_id uuid,
        scope_type varchar(20) not null check ((scope_type in ('CUSTOMER','TENANT'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table legal_steps (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        case_id uuid not null,
        file_ids varchar(1000),
        note varchar(1000) not null,
        step_date date not null,
        type varchar(40) not null check ((type in ('DEMAND_NOTICE','REPOSSESSION_NOTICE_SERVED','FILED_IN_COURT','HEARING','JUDGMENT','REPOSSESSED','VALUED','AUCTION_ADVERTISED','OTHER'))),
        primary key (id)
    );

    create table lending_rules (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        cooling_off_days integer not null,
        cure_on_time_payments integer not null,
        max_restructures integer not null,
        tenant_id uuid not null,
        top_up_max_late_days integer not null,
        top_up_min_repaid_percent numeric(9,2) not null,
        primary key (id),
        constraint uq_lending_rules_tenant unique (tenant_id)
    );

    create table loan_allocations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        fee numeric(19,2) not null,
        fee_waived numeric(19,2) not null,
        instalment_id uuid not null,
        interest numeric(19,2) not null,
        interest_before_due numeric(19,2) not null,
        interest_from_suspense numeric(19,2),
        interest_waived numeric(19,2) not null,
        penalty numeric(19,2) not null,
        principal numeric(19,2) not null,
        transaction_id uuid not null,
        primary key (id)
    );

    create table loan_application_collateral (
        application_id uuid DEFAULT gen_random_uuid() not null,
        description varchar(300) not null,
        forced_sale_value numeric(19,2),
        market_value numeric(19,2),
        reference varchar(100),
        collateral_type varchar(255) not null check ((collateral_type in ('LAND','VEHICLE','LIVESTOCK','EQUIPMENT','HOUSEHOLD_ASSETS','SAVINGS','OTHER'))),
        position integer not null,
        primary key (application_id, position)
    );

    create table loan_application_documents (
        application_id uuid DEFAULT gen_random_uuid() not null,
        document_type varchar(255) not null check ((document_type in ('NATIONAL_ID_OR_PASSPORT','PROOF_OF_ADDRESS','PASSPORT_PHOTO','CUSTOMER_SIGNATURE','INCOME_PROOF','CERTIFICATE_OF_INCORPORATION','BUSINESS_LICENSE','TAX_IDENTIFICATION_CERTIFICATE','VAT_REGISTRATION_CERTIFICATE','MEMORANDUM_AND_ARTICLES_OF_ASSOCIATION','POWER_OF_ATTORNEY','BANK_REFERENCE_LETTER','REGULATORY_CERTIFICATE','LOAN_AGREEMENT','COLLATERAL_DOCUMENT','GUARANTOR_DOCUMENT','GROUP_CONSTITUTION','MEETING_MINUTES','REGULATORY_RETURN','SOCIAL_PERFORMANCE_REPORT','TENANT_LOGO','PORTAL_DOCUMENTS','OTHER'))),
        upload_id uuid not null,
        position integer not null,
        primary key (application_id, position)
    );

    create table loan_application_guarantors (
        application_id uuid DEFAULT gen_random_uuid() not null,
        accepted boolean,
        customer_id uuid,
        guaranteed_amount numeric(19,2),
        id_number_enc varchar(300),
        id_number varchar(40),
        phone varchar(30),
        name varchar(150) not null,
        phone_enc varchar(300),
        relationship varchar(50),
        position integer not null,
        primary key (application_id, position)
    );

    create table loan_application_votes (
        application_id uuid DEFAULT gen_random_uuid() not null,
        approve boolean not null,
        comment varchar(500),
        user_id uuid not null,
        voted_at timestamp(6) not null,
        position integer not null,
        primary key (application_id, position)
    );

    create table loan_applications (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accepted_at timestamp(6),
        amount numeric(19,2) not null,
        application_no varchar(30) not null,
        approval_level varchar(30),
        apr numeric(9,2),
        branch_id uuid not null,
        channel varchar(20),
        committee_id uuid,
        credit_memo varchar(2000),
        currency varchar(3) not null,
        customer_id uuid not null,
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(1000),
        decision_due_at timestamp(6),
        disbursement_channel varchar(255) check ((disbursement_channel in ('CASH','MOBILE_MONEY','BANK','SAVINGS_OFFSET','REFINANCE','GROUP_MEETING','FIELD_CASH','AGENT','RAIL','VALUE_CHAIN','ISLAMIC_ASSET','MERCHANT','REMITTANCE'))),
        disbursement_reference varchar(100),
        disbursement_requested_by uuid,
        escalated_at timestamp(6),
        field_verification varchar(20),
        first_tranche_amount numeric(19,2),
        frequency varchar(255) not null check ((frequency in ('DAILY','WEEKLY','FORTNIGHTLY','MONTHLY','QUARTERLY'))),
        group_application_id uuid,
        group_id uuid,
        instalment_amount numeric(19,2),
        loan_id uuid,
        monthly_expenses numeric(19,2),
        monthly_income numeric(19,2),
        offer_expires_on date,
        officer_id uuid,
        other_debt_instalments numeric(19,2),
        partner_client_id varchar(60),
        partner_reference varchar(100),
        product_id uuid not null,
        product_version_id uuid not null,
        purpose varchar(500),
        rate numeric(9,4) not null,
        recommended boolean,
        recommended_at timestamp(6),
        recommended_by uuid,
        refinances_loan_id uuid,
        status varchar(255) not null check ((status in ('DRAFT','SUBMITTED','RECOMMENDED','APPROVED','ACCEPTED','DISBURSEMENT_PENDING','DISBURSED','REJECTED','CANCELLED','EXPIRED'))),
        submitted_at timestamp(6),
        tenant_id uuid not null,
        tenure integer not null,
        total_payable numeric(19,2),
        primary key (id),
        constraint uq_loan_applications_no unique (tenant_id, application_no)
    );

    create table loan_approval_bands (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        from_amount numeric(19,2) not null,
        level varchar(30) not null,
        sla_hours integer not null,
        tenant_id uuid not null,
        to_amount numeric(19,2),
        primary key (id)
    );

    create table loan_field_verifications (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid not null,
        assets_confirmed boolean not null,
        business_position_enc varchar(300),
        file_ids varchar(2000) not null,
        findings varchar(2000) not null,
        home_position_enc varchar(300),
        outcome varchar(20) not null check ((outcome in ('VERIFIED','FAILED'))),
        references_confirmed boolean not null,
        tenant_id uuid not null,
        visited_by uuid not null,
        visited_on date not null,
        primary key (id)
    );

    create table loan_instalments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        due_date date not null,
        fee_amortisation numeric(19,2),
        fee_amortised numeric(19,2),
        fee_due numeric(19,2) not null,
        fee_paid numeric(19,2) not null,
        interest_due numeric(19,2) not null,
        interest_paid numeric(19,2) not null,
        interest_recognised numeric(19,2) not null,
        interest_suspended numeric(19,2),
        last_penalty_on date,
        loan_id uuid not null,
        number integer not null,
        paid_on date,
        penalty_due numeric(19,2) not null,
        penalty_paid numeric(19,2) not null,
        penalty_paused boolean,
        principal_due numeric(19,2) not null,
        principal_paid numeric(19,2) not null,
        status varchar(255) not null check ((status in ('PENDING','PARTIALLY_PAID','PAID','WAIVED'))),
        primary key (id),
        constraint uq_loan_instalments_no unique (loan_id, number)
    );

    create table loan_offers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        acknowledged boolean not null,
        application_id uuid not null,
        application_no varchar(40) not null,
        customer_id uuid not null,
        decline_reason varchar(500),
        expires_on date not null,
        key_facts jsonb not null,
        language varchar(5) not null,
        offer_file_id uuid not null,
        offer_no varchar(40) not null,
        offer_sha256 varchar(64) not null,
        otp_attempts integer not null,
        otp_hash varchar(64),
        otp_phone_masked varchar(30),
        otp_sends integer not null,
        otp_sent_at timestamp(6),
        signature_method varchar(20) check ((signature_method in ('OTP','WET_SIGNATURE'))),
        signed_at timestamp(6),
        signed_file_id uuid,
        signed_sha256 varchar(64),
        signed_with uuid,
        signer_ip varchar(64),
        status varchar(20) not null check ((status in ('ISSUED','SIGNED','DECLINED','EXPIRED','SUPERSEDED'))),
        tenant_id uuid not null,
        version bigint,
        primary key (id)
    );

    create table loan_restructures (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accepted_at timestamp(6),
        accepted_with varchar(20),
        addendum_sha256 varchar(64),
        applied_on date,
        approved_at timestamp(6),
        approved_by uuid,
        batch_id uuid,
        capitalise_arrears boolean not null,
        decision_comment varchar(500),
        evidence_file_id uuid,
        journal_entry_id uuid,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        moratorium_periods integer not null,
        new_rate numeric(9,4) not null,
        new_tenure integer not null,
        new_total_payable numeric(19,2),
        new_version integer,
        old_total_payable numeric(19,2),
        old_version integer,
        otp_attempts integer not null,
        otp_hash varchar(64),
        otp_sent_at timestamp(6),
        reason varchar(1000) not null,
        regulatory_relief boolean,
        signed_file_id uuid,
        simulation text not null,
        status varchar(20) not null check ((status in ('PENDING_ACCEPTANCE','PENDING_APPROVAL','APPLIED','REJECTED','CANCELLED'))),
        tenant_id uuid not null,
        type varchar(30) not null check ((type in ('TENURE_EXTENSION','INSTALMENT_REDUCTION','MORATORIUM_PRINCIPAL','MORATORIUM_FULL','RATE_CHANGE'))),
        waive_penalties boolean not null,
        primary key (id)
    );

    create table loan_schedule_versions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        loan_id uuid not null,
        reason varchar(20) not null,
        rows text not null,
        version_no integer not null,
        primary key (id),
        constraint uq_loan_schedule_versions unique (loan_id, version_no)
    );

    create table loan_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bank_account_code varchar(40) not null,
        cash_account_code varchar(40) not null,
        eir_prepayment varchar(20) check ((eir_prepayment in ('PROPORTIONAL','RELEASE'))),
        max_instalment_to_income numeric(9,4) not null,
        mobile_money_account_code varchar(40) not null,
        offer_validity_days integer not null,
        single_approver_limit numeric(19,2),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_loan_settings_tenant unique (tenant_id)
    );

    create table loan_tranches (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        channel varchar(20) not null check ((channel in ('CASH','MOBILE_MONEY','BANK','SAVINGS_OFFSET','REFINANCE','GROUP_MEETING','FIELD_CASH','AGENT','RAIL','VALUE_CHAIN','ISLAMIC_ASSET','MERCHANT','REMITTANCE'))),
        comment varchar(300),
        condition_met varchar(500) not null,
        decided_by uuid,
        disbursed_on date,
        evidence_file_id uuid,
        loan_id uuid not null,
        number integer not null,
        reference varchar(100),
        requested_by uuid not null,
        status varchar(20) not null check ((status in ('REQUESTED','DISBURSED','REJECTED'))),
        tenant_id uuid not null,
        transaction_id uuid,
        primary key (id)
    );

    create table loan_transactions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        business_date date not null,
        channel varchar(255) check ((channel in ('CASH','MOBILE_MONEY','BANK','SAVINGS_OFFSET','REFINANCE','GROUP_MEETING','FIELD_CASH','AGENT','RAIL','VALUE_CHAIN','ISLAMIC_ASSET','MERCHANT','REMITTANCE'))),
        external_ref varchar(100),
        fee_part numeric(19,2) not null,
        idempotency_key varchar(150),
        interest_part numeric(19,2) not null,
        journal_entry_id uuid,
        loan_id uuid not null,
        narration varchar(300),
        penalty_part numeric(19,2) not null,
        principal_part numeric(19,2) not null,
        reversal_of_id uuid,
        reversal_reason varchar(500),
        reversal_requested_by uuid,
        reversed_at timestamp(6),
        reversed_by uuid,
        status varchar(255) not null check ((status in ('POSTED','REVERSAL_PENDING','REVERSED'))),
        tenant_id uuid not null,
        transaction_no varchar(30) not null,
        type varchar(255) not null check ((type in ('DISBURSEMENT','REPAYMENT','EARLY_SETTLEMENT','PENALTY','REVERSAL','MIGRATED_BALANCE','WRITE_OFF','RECOVERY','COOLING_OFF_CANCELLATION','CAPITALISATION'))),
        primary key (id),
        constraint uq_loan_transactions_idempotency unique (tenant_id, idempotency_key)
    );

    create table loan_writeoff_approvals (
        writeoff_id uuid DEFAULT gen_random_uuid() not null,
        approver_id uuid,
        position integer not null,
        primary key (writeoff_id, position)
    );

    create table loan_writeoffs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount_interest numeric(19,2) not null,
        amount_penalties numeric(19,2) not null,
        amount_principal numeric(19,2) not null,
        approvals_required integer not null,
        decided_at timestamp(6),
        decision_comment varchar(1000),
        dpd integer not null,
        interest_suspended numeric(19,2) not null,
        journal_entry_id uuid,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        reason varchar(1000) not null,
        recovered_amount numeric(19,2) not null,
        recovery_history varchar(2000),
        status varchar(20) not null check ((status in ('PENDING','WRITTEN_OFF','REJECTED'))),
        tenant_id uuid not null,
        written_off_on date,
        primary key (id)
    );

    create table loans (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid not null,
        apr numeric(9,2),
        branch_id uuid not null,
        classification_floor_dpd integer,
        close_reason varchar(255) check ((close_reason in ('PAID_OFF','EARLY_SETTLED','REFINANCED','CANCELLED_COOLING_OFF'))),
        closed_on date,
        cooling_off_until date,
        currency varchar(3) not null,
        customer_id uuid not null,
        deferred_fees numeric(19,2),
        deferred_profit numeric(19,2),
        deferred_released numeric(19,2),
        disbursed_on date not null,
        dpd integer not null,
        eir_rate numeric(19,12),
        frequency varchar(255) not null check ((frequency in ('DAILY','WEEKLY','FORTNIGHTLY','MONTHLY','QUARTERLY'))),
        group_id uuid,
        ifrs9_stage integer,
        interest_method varchar(255) not null check ((interest_method in ('FLAT','DECLINING_EQUAL_INSTALMENT','DECLINING_EQUAL_PRINCIPAL','DAILY_ACCRUAL','BALLOON'))),
        last_processed_date date,
        loan_cycle integer not null,
        loan_no varchar(30) not null,
        maturity_date date not null,
        officer_id uuid not null,
        on_time_since_restructure integer,
        principal numeric(19,2) not null,
        product_id uuid not null,
        product_version_id uuid not null,
        rate numeric(9,4) not null,
        restructure_count integer,
        restructured boolean,
        restructured_on date,
        schedule_version integer,
        status varchar(255) not null check ((status in ('ACTIVE','CLOSED','WRITTEN_OFF'))),
        tenant_id uuid not null,
        tenure integer not null,
        version bigint,
        primary key (id),
        constraint uq_loans_no unique (tenant_id, loan_no)
    );

    create table loc_customer_accessibility (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        needs varchar(100) not null,
        recorded_with_consent boolean not null,
        support varchar(300),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_loc_customer_accessibility unique (tenant_id, customer_id)
    );

    create table loc_holidays (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        holiday_date date not null,
        name varchar(100) not null,
        source varchar(20) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_loc_holidays unique (tenant_id, holiday_date)
    );

    create table loc_translations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        message_key varchar(120) not null,
        locale varchar(10) not null,
        tenant_id uuid not null,
        text varchar(1000) not null,
        primary key (id),
        constraint uq_loc_translations unique (tenant_id, locale, message_key)
    );

    create table login_attempts (
        id uuid not null,
        attempts integer,
        created_at timestamp(6),
        ip TEXT,
        lockout_until timestamp(6),
        round integer,
        updated_at timestamp(6),
        user_name varchar(255),
        primary key (id)
    );

    create table mfa_challenges (
        id uuid not null,
        attempts integer not null,
        enroll_secret_enc varchar(300),
        expires_at timestamp(6) not null,
        ip varchar(64),
        method varchar(20) not null check ((method in ('TOTP','SMS','RECOVERY_CODE','ENROLL'))),
        sms_code_hash varchar(64),
        sms_sends integer not null,
        sms_sent_at timestamp(6),
        token_hash varchar(64) not null,
        used_at timestamp(6),
        user_id uuid not null,
        primary key (id),
        constraint ix_mfa_challenges_token unique (token_hash)
    );

    create table migration_batches (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approval_comment varchar(500),
        approved_at timestamp(6),
        approved_by uuid,
        checked_at timestamp(6),
        checked_by uuid,
        completed_at timestamp(6),
        completed_by uuid,
        cut_over_date date not null,
        journal_entry_id uuid,
        last_error varchar(2000),
        name varchar(150) not null,
        report jsonb,
        status varchar(20) not null check ((status in ('DRAFT','CHECKED','APPROVED','COMPLETED','CANCELLED'))),
        tenant_id uuid not null,
        version bigint,
        primary key (id)
    );

    create table migration_rows (
        id uuid not null,
        batch_id uuid not null,
        data jsonb not null,
        error varchar(1000),
        kind varchar(20) not null check ((kind in ('CUSTOMER','SAVINGS_ACCOUNT','LOAN','LOAN_SCHEDULE','GL_BALANCE'))),
        legacy_ref varchar(100),
        record_id uuid,
        record_no varchar(40),
        row_no integer not null,
        status varchar(20) not null check ((status in ('PENDING','VALID','INVALID','LOADED'))),
        primary key (id)
    );

    create table model_gov_metrics (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approval_rate_by_group text,
        breaches varchar(1000),
        fairness_min_ratio numeric(6,4),
        gini numeric(6,4),
        gini_sample integer not null,
        metric_date date not null,
        model_id uuid not null,
        override_rate numeric(6,2),
        psi numeric(8,4),
        psi_sample integer not null,
        status varchar(20) not null check ((status in ('OK','WARN','BREACH','INSUFFICIENT_DATA'))),
        tenant_id uuid not null,
        version_id uuid not null,
        primary key (id),
        constraint uq_model_gov_metrics unique (version_id, metric_date)
    );

    create table model_gov_models (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        auto_rollback boolean not null,
        code varchar(40) not null,
        data_sources varchar(1000) not null,
        fairness_floor numeric(6,4) not null,
        features varchar(1000) not null,
        gini_floor numeric(6,4) not null,
        governing boolean not null,
        intended_population varchar(500) not null,
        min_sample integer not null,
        min_shadow_days integer not null,
        name varchar(150) not null,
        owner_id uuid not null,
        protected_attributes varchar(200) not null,
        psi_breach numeric(6,4) not null,
        psi_warn numeric(6,4) not null,
        purpose varchar(1000) not null,
        retire_reason varchar(500),
        retired_at timestamp(6),
        risk_tier varchar(10) not null check ((risk_tier in ('HIGH','MEDIUM','LOW'))),
        rule_based boolean not null,
        status varchar(10) not null check ((status in ('ACTIVE','RETIRED'))),
        tenant_id uuid not null,
        type varchar(20) not null check ((type in ('CREDIT_SCORECARD','PD','LGD','FRAUD','AML','OTHER'))),
        primary key (id),
        constraint uq_model_gov_models_code unique (tenant_id, code)
    );

    create table model_gov_tasks (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        closed_at timestamp(6),
        closed_by uuid,
        due_on date not null,
        model_id uuid not null,
        owner_id uuid not null,
        problem varchar(1000) not null,
        resolution varchar(1000),
        tenant_id uuid not null,
        version_id uuid,
        primary key (id)
    );

    create table model_gov_validation_reports (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        auc numeric(6,4),
        back_test text,
        defaults integer not null,
        explanation_quality varchar(1000),
        fairness text,
        fairness_min_ratio numeric(6,4),
        findings text not null,
        gini numeric(6,4),
        outcome varchar(20) not null check ((outcome in ('PASS','PASS_WITH_FINDINGS','FAIL'))),
        outcome_sample integer not null,
        psi numeric(8,4),
        sample_size integer not null,
        summary varchar(2000) not null,
        tenant_id uuid not null,
        validator_id uuid not null,
        version_id uuid not null,
        primary key (id)
    );

    create table model_gov_versions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        artefact_uri varchar(500) not null,
        baseline text,
        change_summary varchar(1000) not null,
        committee_minute varchar(200),
        conditions varchar(1000),
        data_lineage varchar(1000) not null,
        decided_by uuid,
        decision varchar(30) check ((decision in ('APPROVE','APPROVE_WITH_CONDITIONS','REJECT'))),
        decision_reason varchar(1000),
        deployed_at timestamp(6),
        deployed_by uuid,
        model_id uuid not null,
        retired_at timestamp(6),
        rollback_reason varchar(1000),
        rolled_back_at timestamp(6),
        scorecard_version integer,
        shadow_since timestamp(6),
        status varchar(20) not null check ((status in ('DEVELOPED','VALIDATED','VALIDATION_FAILED','APPROVED','REJECTED','SHADOW','CHALLENGER','CHAMPION','SUPERSEDED','ROLLED_BACK','RETIRED'))),
        tenant_id uuid not null,
        validation_report_id uuid,
        version integer not null,
        primary key (id),
        constraint uq_model_gov_versions unique (model_id, version)
    );

    create table moratorium_batches (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        batch_no varchar(30) not null,
        branch_ids varchar(2000),
        decided_at timestamp(6),
        decided_by uuid,
        decision_comment varchar(500),
        evidence_file_id uuid,
        loans_applied integer,
        loans_skipped integer,
        max_dpd integer not null,
        periods integer not null,
        product_id uuid,
        reason varchar(500) not null,
        regulatory_relief boolean not null,
        skipped text,
        status varchar(20) not null check ((status in ('PROPOSED','APPLIED','REJECTED'))),
        tenant_id uuid not null,
        type varchar(30) not null check ((type in ('TENURE_EXTENSION','INSTALMENT_REDUCTION','MORATORIUM_PRINCIPAL','MORATORIUM_FULL','RATE_CHANGE'))),
        primary key (id),
        constraint uq_moratorium_batch_no unique (tenant_id, batch_no)
    );

    create table murabaha_contracts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid not null,
        application_no varchar(40),
        asset_description varchar(500) not null,
        branch_id uuid,
        cancel_reason varchar(500),
        closed_on date,
        contract_no varchar(30) not null,
        cost_price numeric(19,2) not null,
        currency varchar(3) not null,
        customer_id uuid not null,
        instalments integer not null,
        loan_id uuid,
        loan_no varchar(40),
        owner varchar(20) not null check ((owner in ('SUPPLIER','INSTITUTION','CUSTOMER'))),
        possession varchar(20) check ((possession in ('ACTUAL','CONSTRUCTIVE'))),
        profit_amount numeric(19,2) not null,
        promise_file_id uuid,
        promise_signed_on date,
        purchase_approved_by uuid,
        purchase_bank_ref varchar(100),
        purchase_file_id uuid,
        purchase_invoice_ref varchar(100),
        purchase_journal_id uuid,
        purchase_recorded_by uuid,
        purchased_on date,
        quotation_file_id uuid not null,
        quotation_ref varchar(100) not null,
        sale_price numeric(19,2) not null,
        sold_on date,
        status varchar(20) not null check ((status in ('QUOTED','PROMISED','PURCHASE_PENDING','ASSET_OWNED','SOLD','CLOSED','CANCELLED'))),
        supplier_account varchar(100),
        supplier_name varchar(200) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_murabaha_contract_no unique (tenant_id, contract_no)
    );

    create table notification_messages (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        body_enc varchar(1200),
        channel varchar(10) not null,
        customer_id uuid not null,
        event varchar(255) not null check ((event in ('SAVINGS_ACCOUNT_OPENED','SAVINGS_DEPOSITED','SAVINGS_WITHDRAWN','ACCOUNT_DORMANT','LOAN_APPROVED','LOAN_DECLINED','LOAN_OFFER_ISSUED','LOAN_DISBURSED','REPAYMENT_POSTED','LOAN_CLOSED','REPAYMENT_DUE','LOAN_OVERDUE','COLLECTION_NOTICE_30','COLLECTION_NOTICE_60','COLLECTION_NOTICE_90','PROMOTION','TOP_UP_OFFER','CLIENT_SURVEY','CREDIT_LINE_STATEMENT','BALANCE_REPLY','PREFERENCE_CONFIRMED'))),
        event_key varchar(150) not null,
        language varchar(5) not null,
        body varchar(480),
        recipient varchar(30),
        queued_at timestamp(6),
        reason varchar(300),
        recipient_enc varchar(300),
        send_after timestamp(6),
        status varchar(255) not null check ((status in ('QUEUED','SKIPPED','FAILED','DEFERRED'))),
        template_id uuid,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_notification_messages_key unique (tenant_id, event_key)
    );

    create table notification_preferences (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        channel varchar(10),
        customer_id uuid not null,
        language varchar(5),
        reminders boolean not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_notification_preferences_customer unique (tenant_id, customer_id)
    );

    create table notification_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        quiet_from time(0),
        quiet_to time(0),
        tenant_id uuid not null,
        whatsapp_enabled boolean not null,
        primary key (id),
        constraint uk_notification_settings_tenant unique (tenant_id)
    );

    create table notification_templates (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        body varchar(480) not null,
        event varchar(255) not null check ((event in ('SAVINGS_ACCOUNT_OPENED','SAVINGS_DEPOSITED','SAVINGS_WITHDRAWN','ACCOUNT_DORMANT','LOAN_APPROVED','LOAN_DECLINED','LOAN_OFFER_ISSUED','LOAN_DISBURSED','REPAYMENT_POSTED','LOAN_CLOSED','REPAYMENT_DUE','LOAN_OVERDUE','COLLECTION_NOTICE_30','COLLECTION_NOTICE_60','COLLECTION_NOTICE_90','PROMOTION','TOP_UP_OFFER','CLIENT_SURVEY','CREDIT_LINE_STATEMENT','BALANCE_REPLY','PREFERENCE_CONFIRMED'))),
        language varchar(5) not null,
        status varchar(255) not null check ((status in ('DRAFT','ACTIVE','INACTIVE'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table ob_access_log (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        client_id varchar(60),
        consent_id uuid,
        error varchar(200),
        method varchar(8) not null,
        path varchar(200) not null,
        status integer not null,
        tenant_id uuid,
        primary key (id)
    );

    create table ob_auth_requests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        client_id varchar(60) not null,
        code_challenge varchar(100) not null,
        code_expires_at timestamp(6),
        code_hash varchar(64),
        consent_id uuid,
        customer_id uuid,
        duration_days integer not null,
        expires_at timestamp(6) not null,
        redirect_uri varchar(300) not null,
        request_uri varchar(100) not null,
        scopes varchar(500) not null,
        state varchar(200),
        status varchar(10) not null check ((status in ('PENDING','APPROVED','DECLINED','EXPIRED','USED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ob_request_uri unique (request_uri)
    );

    create table ob_consents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        client_id varchar(60) not null,
        consent_no varchar(30) not null,
        customer_id uuid not null,
        expires_at timestamp(6) not null,
        last_used_at timestamp(6),
        resource_ids varchar(2000) not null,
        revoked_at timestamp(6),
        revoked_by varchar(20),
        scopes varchar(500) not null,
        status varchar(10) not null check ((status in ('ACTIVE','REVOKED','EXPIRED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ob_consent_no unique (consent_no)
    );

    create table ob_tokens (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        client_id varchar(60) not null,
        consent_id uuid,
        expires_at timestamp(6) not null,
        jkt varchar(64) not null,
        revoked_at timestamp(6),
        scopes varchar(200),
        token_hash varchar(64) not null,
        type varchar(10) not null check ((type in ('ACCESS','REFRESH'))),
        primary key (id),
        constraint uq_ob_token_hash unique (token_hash)
    );

    create table ob_used_jti (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        expires_at timestamp(6) not null,
        jti_key varchar(200) not null,
        primary key (id),
        constraint uq_ob_jti unique (jti_key)
    );

    create table officer_days (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        check_in_device varchar(100),
        checked_in_at timestamp(6),
        latitude numeric(10,7),
        longitude numeric(10,7),
        officer_id uuid not null,
        plan_date date not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_officer_day unique (tenant_id, officer_id, plan_date)
    );

    create table ops_control_tasks (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        closed_at timestamp(6),
        closed_by_evidence uuid,
        control_id uuid not null,
        due_on date not null,
        evidence_id uuid not null,
        owner uuid,
        problem varchar(1000) not null,
        primary key (id)
    );

    create table ops_controls (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        code varchar(40) not null,
        collector varchar(40),
        description varchar(2000),
        fix_sla_days integer not null,
        frameworks varchar(500) not null,
        frequency_days integer not null,
        last_evidence_at timestamp(6),
        owner uuid,
        status varchar(20) not null check ((status in ('PASSING','FAILING','NO_EVIDENCE','STALE'))),
        title varchar(200) not null,
        primary key (id),
        constraint uq_ops_controls_code unique (code)
    );

    create table ops_evidence (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        collected_at timestamp(6) not null,
        control_id uuid not null,
        details text,
        file_id uuid,
        passed boolean not null,
        sha256 varchar(64) not null,
        source varchar(20) not null check ((source in ('AUTOMATIC','MANUAL','INTERNAL_AUDIT'))),
        summary varchar(1000) not null,
        primary key (id)
    );

    create table ops_incident_events (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        at timestamp(6) not null,
        incident_id uuid not null,
        kind varchar(30) not null,
        text varchar(2000) not null,
        primary key (id)
    );

    create table ops_incident_tasks (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        done_at timestamp(6),
        done_by uuid,
        due_on date,
        incident_id uuid not null,
        kind varchar(20) not null check ((kind in ('RECOVERY','ACTION'))),
        outcome varchar(1000),
        owner uuid,
        title varchar(500) not null,
        primary key (id)
    );

    create table ops_incident_tenants (
        incident_id uuid DEFAULT gen_random_uuid() not null,
        tenant_id uuid
    );

    create table ops_incidents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        automatic boolean not null,
        category varchar(30) not null check ((category in ('AVAILABILITY','SECURITY','DATA_INTEGRITY','PAYMENT','THIRD_PARTY'))),
        classification_reason varchar(1000),
        closed_at timestamp(6),
        component varchar(30) not null check ((component in ('LEDGER','PAYMENTS','IDENTITY','SAVINGS','LOANS','ORIGINATION','COLLECTIONS','NOTIFICATIONS','COMPLIANCE','REPORTING','ANALYTICS'))),
        customers_affected integer not null,
        data_lost boolean not null,
        description varchar(4000),
        detected_at timestamp(6) not null,
        incident_manager uuid,
        incident_no varchar(30) not null,
        major boolean not null,
        major_declared_at timestamp(6),
        money_at_risk numeric(19,2) not null,
        public_message varchar(1000),
        reputational_impact varchar(10) not null,
        resolved_at timestamp(6),
        review_due date,
        reviewed_at timestamp(6),
        reviewed_by uuid,
        root_cause varchar(4000),
        severity integer not null,
        started_at timestamp(6) not null,
        status varchar(20) not null check ((status in ('OPEN','MITIGATED','RESOLVED','CLOSED'))),
        title varchar(200) not null,
        primary key (id),
        constraint uq_ops_incidents_no unique (incident_no)
    );

    create table ops_regulatory_reports (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        content text not null,
        deadline timestamp(6) not null,
        incident_id uuid not null,
        regulator_reference varchar(100),
        stage varchar(20) not null check ((stage in ('INITIAL','INTERMEDIATE','FINAL'))),
        submitted_at timestamp(6),
        submitted_by uuid,
        template varchar(30) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table ops_releases (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        author varchar(120) not null,
        commit_sha varchar(64) not null,
        container_critical integer not null,
        contract_tests_passed boolean not null,
        dependency_critical integer not null,
        deployed_at timestamp(6),
        deprecations varchar(2000),
        image_digest varchar(100),
        image_signed boolean not null,
        notes_published boolean not null,
        release_notes varchar(8000),
        reviewers varchar(300) not null,
        sast_critical integer not null,
        sbom_sha256 varchar(64),
        secret_scan_clean boolean not null,
        senior_reviewer varchar(120),
        sensitive boolean not null,
        staging_regression_passed boolean not null,
        status varchar(20) not null check ((status in ('REGISTERED','APPROVED','REJECTED','DEPLOYED','ROLLED_BACK'))),
        unit_tests_passed boolean not null,
        version varchar(40) not null,
        waiver varchar(1000),
        primary key (id),
        constraint uq_ops_releases_version unique (version)
    );

    create table ops_resilience_tests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        checksums_match boolean,
        component varchar(30) not null check ((component in ('LEDGER','PAYMENTS','IDENTITY','SAVINGS','LOANS','ORIGINATION','COLLECTIONS','NOTIFICATIONS','COMPLIANCE','REPORTING','ANALYTICS'))),
        critical_findings integer,
        integrity_ok boolean,
        lessons varchar(2000),
        measured_rpo_minutes integer,
        measured_rto_minutes integer,
        passed boolean not null,
        performed_at timestamp(6) not null,
        report_file_id uuid,
        result_reason varchar(1000),
        tenant_id uuid,
        type varchar(30) not null check ((type in ('BACKUP_RESTORE','REGIONAL_FAILOVER','CHAOS_EXPERIMENT','SCENARIO_EXERCISE','PENETRATION_TEST'))),
        primary key (id)
    );

    create table ops_supplier_assessments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        certificates text,
        conditions varchar(1000),
        data_location_confirmed boolean not null,
        exit_options varchar(1000),
        financial_health varchar(500),
        findings varchar(2000),
        kind varchar(20) not null check ((kind in ('DUE_DILIGENCE','ANNUAL_REVIEW'))),
        outcome varchar(30) not null check ((outcome in ('APPROVED','APPROVED_WITH_CONDITIONS','REJECTED'))),
        pen_test_file_id uuid,
        sub_processors_reviewed boolean not null,
        supplier_id uuid not null,
        primary key (id)
    );

    create table ops_supplier_contracts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        clauses varchar(300) not null,
        ends_on date,
        file_id uuid,
        incident_notification_hours integer,
        reference varchar(100) not null,
        service_level varchar(300),
        starts_on date not null,
        supplier_id uuid not null,
        primary key (id)
    );

    create table ops_supplier_exit_tests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        calls_on_secondary bigint,
        ended_at timestamp(6),
        failed_calls_before bigint,
        failures_during bigint,
        lessons varchar(2000),
        minutes bigint,
        route_id uuid,
        scenario varchar(500) not null,
        secondary_calls_before bigint,
        started_at timestamp(6) not null,
        status varchar(10) not null check ((status in ('RUNNING','PASSED','FAILED'))),
        supplier_id uuid not null,
        primary key (id)
    );

    create table ops_suppliers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        category varchar(30) not null check ((category in ('CLOUD','PAYMENT_PROVIDER','PAYMENT_SCHEME','SMS_GATEWAY','CREDIT_BUREAU','KYC_VENDOR','TAX_AUTHORITY_GATEWAY','SOFTWARE','OTHER'))),
        contact varchar(300),
        criticality varchar(20) not null check ((criticality in ('CRITICAL','IMPORTANT','STANDARD'))),
        data_accessed varchar(500) not null,
        data_location varchar(200) not null,
        exit_plan varchar(2000),
        exit_tested_on date,
        integration_key varchar(40),
        last_review_on date,
        name varchar(150) not null,
        next_review_on date,
        secondary_supplier_id uuid,
        services varchar(1000) not null,
        status varchar(20) not null check ((status in ('PROPOSED','APPROVED','ACTIVE','EXITING','TERMINATED','REJECTED'))),
        sub_processors varchar(1000),
        tenant_scope varchar(2000) not null,
        primary key (id),
        constraint uq_ops_suppliers_name unique (name)
    );

    create table ops_trust_documents (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        file_id uuid not null,
        published boolean not null,
        title varchar(200) not null,
        type varchar(30) not null check ((type in ('ISO27001_CERTIFICATE','SOC2_REPORT','PCI_DSS_AOC','PEN_TEST_SUMMARY','SUBPROCESSOR_LIST','POLICY'))),
        valid_from date,
        valid_until date,
        primary key (id)
    );

    create table org_unit_working_days (
        org_unit_id uuid DEFAULT gen_random_uuid() not null,
        day_of_week varchar(255) not null check ((day_of_week in ('MONDAY','TUESDAY','WEDNESDAY','THURSDAY','FRIDAY','SATURDAY','SUNDAY'))),
        primary key (org_unit_id, day_of_week)
    );

    create table org_units (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        address_line varchar(300),
        cash_limit numeric(19,4),
        cash_limit_reason varchar(500),
        cash_limit_requested_at timestamp(6),
        cash_limit_requested_by uuid,
        city varchar(100),
        close_reason varchar(500),
        closed_at timestamp(6),
        closed_by uuid,
        code varchar(30) not null,
        country_code varchar(2),
        currency varchar(3),
        email varchar(255),
        gl_segment varchar(30) not null,
        latitude numeric(10,7),
        longitude numeric(10,7),
        name varchar(150) not null,
        opening_date date,
        parent_id uuid,
        path varchar(1000) not null,
        pending_cash_limit numeric(19,4),
        phone varchar(30),
        region varchar(100),
        status varchar(255) not null check ((status in ('ACTIVE','CLOSED'))),
        tenant_id uuid not null,
        type varchar(255) not null check ((type in ('HEAD_OFFICE','REGION','BRANCH','SERVICE_CENTRE','CENTRE'))),
        primary key (id),
        constraint uq_org_units_tenant_code unique (tenant_id, code)
    );

    create table par_snapshots (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        dpd integer not null,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        outstanding_principal numeric(19,2) not null,
        par_class varchar(255) not null check ((par_class in ('CURRENT','ESPECIALLY_MENTIONED','SUBSTANDARD','DOUBTFUL','LOSS'))),
        product_id uuid not null,
        provision_rate numeric(9,4) not null,
        provision_required numeric(19,2) not null,
        snapshot_date date not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_par_snapshots_loan_date unique (loan_id, snapshot_date)
    );

    create table password_reset_tokens (
        id uuid not null,
        expire_at timestamp(6) not null,
        token_hash varchar(64) not null unique,
        user_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table payment_collections (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        attempt integer,
        channel varchar(40),
        control_number varchar(40),
        currency varchar(3) not null,
        customer_id uuid not null,
        phone varchar(30),
        message varchar(500),
        method varchar(20) not null,
        paid_amount numeric(19,2),
        paid_at timestamp(6),
        payment_reference varchar(40),
        payment_url varchar(500),
        phone_enc varchar(300),
        posting_id uuid,
        provider varchar(20) not null,
        purpose varchar(255) not null check ((purpose in ('LOAN_REPAYMENT','SAVINGS_DEPOSIT'))),
        reference varchar(40) not null,
        remote_status varchar(20),
        resolved_at timestamp(6),
        resolved_by uuid,
        status varchar(255) not null check ((status in ('PENDING','POSTED','NEEDS_ATTENTION','RESOLVED','FAILED','CANCELLED','REFUNDED'))),
        suspense_journal_id uuid,
        target_id uuid not null,
        target_ref varchar(40) not null,
        target_type varchar(255) not null check ((target_type in ('LOAN','SAVINGS'))),
        tenant_id uuid not null,
        transaction_id varchar(100),
        version bigint,
        primary key (id),
        constraint uq_payment_collections_reference unique (reference)
    );

    create table payment_orders (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2),
        application_id uuid,
        branch_id uuid,
        checked_at timestamp(6),
        currency varchar(3),
        customer_id uuid not null,
        end_to_end_id varchar(35),
        expected_name varchar(140) not null,
        loan_id uuid,
        loan_no varchar(30),
        match_result varchar(15) check ((match_result in ('MATCH','CLOSE_MATCH','NO_MATCH','UNAVAILABLE'))),
        match_score numeric(4,3),
        msg_id varchar(35),
        order_no varchar(30) not null,
        override_approved_by uuid,
        override_by uuid,
        override_reason varchar(500),
        pacs002 text,
        pacs008 text,
        payee_account varchar(40) not null,
        payee_agent varchar(20) not null,
        payee_country varchar(2),
        payee_town varchar(35),
        purpose varchar(30) not null,
        released_by uuid,
        returned_name varchar(140),
        sent_at timestamp(6),
        settled_at timestamp(6),
        settlement_journal_id uuid,
        status varchar(25) not null check ((status in ('PAYEE_MISMATCH','HELD_FOR_CONFIRMATION','OVERRIDE_PENDING','READY','SENT','SEND_FAILED','SETTLED','REJECTED','CANCELLED'))),
        status_detail varchar(300),
        status_reason varchar(10),
        tenant_id uuid not null,
        uetr varchar(36),
        version bigint,
        primary key (id),
        constraint uq_payment_order_no unique (tenant_id, order_no),
        constraint uq_payment_order_e2e unique (tenant_id, end_to_end_id)
    );

    create table payment_rail_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        close_match_threshold numeric(4,3) not null,
        endpoint_url varchar(300) not null,
        match_threshold numeric(4,3) not null,
        our_account varchar(40) not null,
        our_bic varchar(11) not null,
        our_country varchar(2) not null,
        our_name varchar(140) not null,
        our_town varchar(35) not null,
        scheme varchar(20) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_payment_rail_tenant unique (tenant_id)
    );

    create table payroll_deduction_lines (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        employee_id uuid not null,
        expected numeric(19,2) not null,
        loan_id uuid not null,
        loan_no varchar(40) not null,
        note varchar(300),
        received numeric(19,2),
        schedule_id uuid not null,
        staff_no varchar(40) not null,
        status varchar(20) not null check ((status in ('PENDING','PAID','SHORT','UNPAID'))),
        primary key (id)
    );

    create table payroll_deduction_schedules (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        employer_id uuid not null,
        expected numeric(19,2) not null,
        payroll_date date not null,
        period varchar(7) not null,
        received numeric(19,2),
        remittance_reference varchar(100),
        remitted_at timestamp(6),
        sent_at timestamp(6),
        status varchar(20) not null check ((status in ('GENERATED','SENT','REMITTED','PARTIAL'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uk_payroll_schedule_period unique (employer_id, period)
    );

    create table payroll_employees (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        employer_id uuid not null,
        exit_reason varchar(300),
        exited_on date,
        net_salary numeric(19,2) not null,
        salary_verified_on date not null,
        staff_no varchar(40) not null,
        status varchar(20) not null check ((status in ('ACTIVE','EXITED'))),
        tenant_id uuid not null,
        verification_source varchar(30) not null check ((verification_source in ('PAYROLL_FILE','EMPLOYER_CONFIRMATION'))),
        primary key (id),
        constraint uk_payroll_staff_no unique (employer_id, staff_no)
    );

    create table payroll_employers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agreement_file_id uuid not null,
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid not null,
        deduction_cap_percent numeric(9,4) not null,
        employees integer not null,
        employer_guarantee boolean not null,
        employer_no varchar(30) not null,
        hr_contact_email varchar(200),
        hr_contact_name varchar(200) not null,
        hr_contact_phone varchar(30),
        name varchar(200) not null,
        payroll_day integer not null,
        proposed_by uuid not null,
        registration_no varchar(60) not null,
        sector varchar(60),
        status varchar(20) not null check ((status in ('PROPOSED','ACTIVE','SUSPENDED'))),
        tenant_id uuid not null,
        years_in_operation integer not null,
        primary key (id)
    );

    create table permission_endpoints (
        id uuid not null,
        code varchar(255) unique,
        created_at timestamp(6),
        description varchar(255),
        exempted boolean,
        method varchar(255),
        name varchar(255),
        service_name varchar(255),
        system_roles text,
        updated_at timestamp(6),
        url varchar(255),
        primary key (id),
        unique (url, method)
    );

    create table permissions (
        id uuid DEFAULT gen_random_uuid() not null,
        code varchar(255) not null unique,
        created_at timestamp(6),
        description varchar(255),
        http_method varchar(10),
        name varchar(255),
        scope varchar(255) not null check ((scope in ('PLATFORM','TENANT'))),
        service_name varchar(255),
        updated_at timestamp(6),
        url varchar(255),
        primary key (id)
    );

    create table premium_remittances (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        bank_reference varchar(100),
        currency varchar(3) not null,
        insurer_id uuid not null,
        journal_entry_id uuid,
        paid_at timestamp(6),
        paid_by uuid,
        policies integer not null,
        prepared_by uuid not null,
        remittance_no varchar(30) not null,
        status varchar(20) not null check ((status in ('PREPARED','PAID'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table processed_payment_events (
        event_id varchar(64) not null,
        processed_at timestamp(6) not null,
        primary key (event_id)
    );

    create table product_availability (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        org_unit_id uuid not null,
        primary key (product_version_id, org_unit_id)
    );

    create table product_changes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        action varchar(255) not null check ((action in ('CREATED','VERSION_CREATED','EDITED','SUBMITTED','REJECTED','PUBLISHED','RETIRED'))),
        after_json text,
        before_json text,
        comment varchar(1000),
        product_id uuid not null,
        tenant_id uuid not null,
        version_no integer,
        primary key (id)
    );

    create table product_eligible_customer_types (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        customer_type varchar(255) not null check ((customer_type in ('INDIVIDUAL','JOINT','BUSINESS'))),
        primary key (product_version_id, customer_type)
    );

    create table product_eligible_segments (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        segment varchar(255) not null check ((segment in ('SALARIED','BUSINESS_OWNER','FARMER','YOUTH','WOMEN','OTHER'))),
        primary key (product_version_id, segment)
    );

    create table product_fees (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        basis varchar(255) not null check ((basis in ('FLAT','PERCENT'))),
        channels varchar(200),
        charge_time varchar(255) not null check ((charge_time in ('UPFRONT','DEDUCTED_AT_DISBURSEMENT','SPREAD_OVER_INSTALMENTS','ON_EVENT','MONTHLY'))),
        code varchar(30) not null,
        eir_included boolean,
        tax_rate numeric(9,4),
        fee_type varchar(255) not null check ((fee_type in ('APPLICATION','PROCESSING','DISBURSEMENT','INSURANCE','EARLY_SETTLEMENT','ACCOUNT_OPENING','MAINTENANCE','WITHDRAWAL','CLOSURE','OTHER'))),
        fee_value numeric(19,4) not null,
        position integer not null,
        primary key (product_version_id, position)
    );

    create table product_gl_mappings (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        gl_account_code varchar(40) not null,
        gl_role varchar(255) not null check ((gl_role in ('LOAN_PORTFOLIO','INTEREST_RECEIVABLE','INTEREST_INCOME','FEE_INCOME','PENALTY_INCOME','INTEREST_SUSPENSE','LOAN_LOSS_PROVISION','WRITE_OFF_EXPENSE','DEFERRED_FEE_INCOME','SAVINGS_CONTROL','INTEREST_EXPENSE','INTEREST_PAYABLE','WITHHOLDING_TAX_PAYABLE','TAX_PAYABLE','DEFERRED_PROFIT','CHARITY_FUND'))),
        primary key (product_version_id, gl_role)
    );

    create table product_penalties (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        basis varchar(255) not null check ((basis in ('FLAT','PERCENT_OF_OVERDUE','PERCENT_PER_DAY'))),
        cap numeric(19,2),
        frequency varchar(255) not null check ((frequency in ('ONCE','DAILY','WEEKLY','MONTHLY'))),
        grace_days integer,
        trigger_dpd integer not null,
        penalty_value numeric(19,4) not null,
        position integer not null,
        primary key (product_version_id, position)
    );

    create table product_policies (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        max_apr numeric(9,4),
        max_loan_rate numeric(9,4),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_product_policies_tenant unique (tenant_id)
    );

    create table product_required_documents (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        document_type varchar(255) not null check ((document_type in ('NATIONAL_ID_OR_PASSPORT','PROOF_OF_ADDRESS','PASSPORT_PHOTO','CUSTOMER_SIGNATURE','INCOME_PROOF','CERTIFICATE_OF_INCORPORATION','BUSINESS_LICENSE','TAX_IDENTIFICATION_CERTIFICATE','VAT_REGISTRATION_CERTIFICATE','MEMORANDUM_AND_ARTICLES_OF_ASSOCIATION','POWER_OF_ATTORNEY','BANK_REFERENCE_LETTER','REGULATORY_CERTIFICATE','LOAN_AGREEMENT','COLLATERAL_DOCUMENT','GUARANTOR_DOCUMENT','GROUP_CONSTITUTION','MEETING_MINUTES','REGULATORY_RETURN','SOCIAL_PERFORMANCE_REPORT','TENANT_LOGO','PORTAL_DOCUMENTS','OTHER'))),
        primary key (product_version_id, document_type)
    );

    create table product_version_allocation (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        component varchar(255) not null check ((component in ('PENALTIES','FEES','INTEREST','PRINCIPAL'))),
        position integer not null,
        primary key (product_version_id, position)
    );

    create table product_version_frequencies (
        product_version_id uuid DEFAULT gen_random_uuid() not null,
        frequency varchar(255) not null check ((frequency in ('DAILY','WEEKLY','FORTNIGHTLY','MONTHLY','QUARTERLY'))),
        primary key (product_version_id, frequency)
    );

    create table product_versions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        currency varchar(3) not null,
        edited_at timestamp(6),
        edited_by uuid,
        effective_from date,
        effective_to date,
        business_day_due_dates boolean,
        collateral_required boolean,
        days_in_year integer,
        default_rate numeric(9,4),
        field_verification_required boolean,
        grace_periods integer,
        guarantors_required integer,
        interest_method varchar(255) check ((interest_method in ('FLAT','DECLINING_EQUAL_INSTALMENT','DECLINING_EQUAL_PRINCIPAL','DAILY_ACCRUAL','BALLOON'))),
        max_amount numeric(19,2),
        max_rate numeric(9,4),
        max_tenure integer,
        min_amount numeric(19,2),
        min_rate numeric(9,4),
        min_tenure integer,
        moratorium_days integer,
        step_up_every_periods integer,
        step_up_percent numeric(7,4),
        tranches_allowed boolean,
        max_age integer,
        max_loan_cycle integer,
        min_age integer,
        min_kyc_tier varchar(255) check ((min_kyc_tier in ('BASIC','STANDARD','ENHANCED'))),
        min_loan_cycle integer,
        min_savings_ratio numeric(9,4),
        min_score integer,
        prepayment_behaviour varchar(255) check ((prepayment_behaviour in ('REDUCE_TENURE','REDUCE_INSTALMENT'))),
        product_id uuid not null,
        review_comment varchar(1000),
        dormancy_months integer,
        early_withdrawal_penalty_rate numeric(9,4),
        interest_balance_basis varchar(255) check ((interest_balance_basis in ('DAILY_BALANCE','MINIMUM_MONTHLY_BALANCE','AVERAGE_DAILY_BALANCE'))),
        interest_posting_frequency varchar(255) check ((interest_posting_frequency in ('MONTHLY','QUARTERLY','SEMI_ANNUALLY','ANNUALLY','AT_MATURITY'))),
        savings_rate numeric(9,4),
        max_term_months integer,
        max_withdrawal_amount numeric(19,2),
        max_withdrawals_per_month integer,
        min_balance numeric(19,2),
        min_opening_balance numeric(19,2),
        min_term_months integer,
        withdrawals_allowed boolean,
        withholding_tax_rate numeric(9,4),
        sharia_approval_file_id uuid,
        sharia_approval_ref varchar(100),
        sharia_approved_on date,
        islamic_contract varchar(20) check ((islamic_contract in ('MURABAHA','QARD_HASAN','IJARA','MUSHARAKAH','MUDARABAH'))),
        simulated_at timestamp(6),
        status varchar(255) not null check ((status in ('DRAFT','IN_REVIEW','PUBLISHED','INACTIVE'))),
        submitted_at timestamp(6),
        submitted_by uuid,
        tenant_id uuid not null,
        version_no integer not null,
        primary key (id),
        constraint uq_product_versions_no unique (product_id, version_no)
    );

    create table products (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        category varchar(255) not null check ((category in ('INDIVIDUAL_BUSINESS','GROUP_LOAN','SALARY','SCHOOL_FEES','EMERGENCY','AGRICULTURAL','ASSET_FINANCING','SME','TOP_UP','BNPL','COMPULSORY_SAVINGS','VOLUNTARY_SAVINGS','FIXED_DEPOSIT','RECURRING_DEPOSIT','GOAL_SAVINGS','LOCKED_SAVINGS','GROUP_WALLET','DIGITAL_WALLET'))),
        code varchar(30) not null,
        description varchar(1000),
        family varchar(255) not null check ((family in ('LOAN','SAVINGS'))),
        name varchar(150) not null,
        retire_reason varchar(500),
        retired_at timestamp(6),
        retired_by uuid,
        status varchar(255) not null check ((status in ('ACTIVE','RETIRED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_products_tenant_code unique (tenant_id, code)
    );

    create table promises_to_pay (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        case_id uuid not null,
        made_at timestamp(6) not null,
        paid_amount numeric(19,2),
        promise_date date not null,
        settled_on date,
        status varchar(20) not null check ((status in ('OPEN','KEPT','BROKEN','REPLACED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table provider_events (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        detail varchar(500),
        kind varchar(20) not null check ((kind in ('FAILURE','FAILOVER','FAILBACK','FORCED','AUTO_RESTORED'))),
        route_id uuid not null,
        side varchar(10) check ((side in ('PRIMARY','SECONDARY'))),
        primary key (id)
    );

    create table provider_routes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active varchar(10) not null check ((active in ('PRIMARY','SECONDARY'))),
        consecutive_failures integer not null,
        failed_calls bigint not null,
        failure_threshold integer not null,
        last_error varchar(500),
        mode varchar(10) not null check ((mode in ('AUTO','FORCED'))),
        primary_calls bigint not null,
        primary_supplier_id uuid,
        primary_url varchar(300),
        retry_primary_seconds integer not null,
        secondary_calls bigint not null,
        secondary_supplier_id uuid,
        secondary_url varchar(300) not null,
        service varchar(40) not null,
        switch_reason varchar(500),
        switched_at timestamp(6),
        tenant_scope varchar(40) not null,
        primary key (id),
        constraint uq_provider_routes unique (service, tenant_scope)
    );

    create table purge_runs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customers_erased integer not null,
        details jsonb,
        dry_run boolean not null,
        held_back integer not null,
        notifications_cleared integer not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table refresh_tokens (
        id uuid not null,
        created_at timestamp(6) not null,
        expires_at timestamp(6) not null,
        family_id uuid not null,
        revoke_reason varchar(30),
        revoked_at timestamp(6),
        token_hash varchar(64) not null unique,
        user_id uuid not null,
        primary key (id)
    );

    create table reg_files (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        content bytea not null,
        content_type varchar(100) not null,
        file_name varchar(200) not null,
        return_id uuid not null,
        sha256 varchar(64) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table reg_insiders (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid not null,
        from_date date not null,
        note varchar(300),
        relationship varchar(20) not null check ((relationship in ('DIRECTOR','SENIOR_MANAGER','STAFF','SHAREHOLDER','RELATED_PARTY'))),
        tenant_id uuid not null,
        to_date date,
        primary key (id)
    );

    create table reg_obligations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        due_days integer not null,
        frequency varchar(20) not null check ((frequency in ('MONTHLY','QUARTERLY','ANNUAL'))),
        name varchar(200) not null,
        owner_id uuid,
        remind_days integer not null,
        template_code varchar(50) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_reg_obligations unique (tenant_id, template_code)
    );

    create table reg_returns (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        data text not null,
        due_on date not null,
        file_id uuid,
        file_name varchar(200),
        file_sha256 varchar(64),
        format varchar(10) check ((format in ('XML','CSV','PDF'))),
        generated_by uuid not null,
        obligation_id uuid not null,
        period varchar(10) not null,
        reporting_date date not null,
        resubmission_reason varchar(1000),
        review_comment varchar(1000),
        reviewed_at timestamp(6),
        reviewed_by uuid,
        status varchar(20) not null check ((status in ('EXCEPTIONS','GENERATED','REVIEWED','APPROVED','SUBMITTED','SUPERSEDED','DISCARDED'))),
        submission_channel varchar(20),
        submission_reference varchar(100),
        submitted_at timestamp(6),
        submitted_by uuid,
        template_code varchar(50) not null,
        tenant_id uuid not null,
        validations text not null,
        version integer not null,
        primary key (id),
        constraint uq_reg_returns unique (tenant_id, template_code, period, version)
    );

    create table remittance_partner_settlements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        bank_reference varchar(100) not null,
        currency varchar(3) not null,
        decided_by uuid,
        direction varchar(10) not null check ((direction in ('RECEIVED','PAID'))),
        journal_entry_id uuid,
        partner_id uuid not null,
        prepared_by uuid not null,
        status varchar(10) not null check ((status in ('PREPARED','POSTED','REJECTED'))),
        tenant_id uuid not null,
        value_date date not null,
        primary key (id)
    );

    create table remittance_partner_statements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        closing_balance numeric(19,2) not null,
        currency varchar(3) not null,
        imported_by uuid not null,
        our_balance numeric(19,2) not null,
        partner_id uuid not null,
        period_from date not null,
        period_to date not null,
        reconciled_at timestamp(6),
        status varchar(12) not null check ((status in ('BREAKS','RECONCILED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table remittance_partners (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid not null,
        client_id varchar(60) not null,
        country varchar(2) not null,
        currencies varchar(100) not null,
        endpoint_url varchar(300),
        fee_flat numeric(19,2) not null,
        fee_percent numeric(9,4) not null,
        licence_ref varchar(100) not null,
        name varchar(200) not null,
        proposed_by uuid not null,
        settlement_account varchar(40) not null,
        status varchar(20) not null check ((status in ('PROPOSED','ACTIVE','SUSPENDED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table remittance_statement_lines (
        statement_id uuid DEFAULT gen_random_uuid() not null,
        amount numeric(19,2) not null,
        match varchar(25) not null check ((match in ('MATCHED','AMOUNT_MISMATCH','UNKNOWN','MISSING_FROM_STATEMENT','RESOLVED'))),
        matched_kind varchar(12),
        matched_no varchar(40),
        note varchar(300),
        our_amount numeric(19,2),
        reference varchar(100) not null,
        resolved_by uuid,
        source varchar(10) not null check ((source in ('STATEMENT','OURS'))),
        value_date date,
        position integer not null,
        primary key (statement_id, position)
    );

    create table remittances (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        beneficiary_enc text,
        beneficiary_plain text,
        currency varchar(3) not null,
        customer_id uuid,
        decided_at timestamp(6),
        decided_by uuid,
        decision_reason varchar(500),
        direction varchar(10) not null check ((direction in ('INBOUND','OUTBOUND'))),
        escalated boolean not null,
        fee numeric(19,2),
        fx_rate numeric(19,8),
        information_requests integer not null,
        instruction varchar(20) check ((instruction in ('SAVINGS','LOAN_REPAYMENT'))),
        missing_data varchar(500),
        originator_enc text,
        originator_plain text,
        partner_id uuid not null,
        purpose varchar(200),
        r16_complete boolean not null,
        reference varchar(100) not null,
        remittance_no varchar(30) not null,
        screening_notes varchar(1000),
        settled_amount numeric(19,2),
        settled_currency varchar(3),
        status varchar(20) not null check ((status in ('HELD_INFORMATION','HELD_SCREENING','CREDITED','RETURNED','PENDING_APPROVAL','SENT','PAID','FAILED','REJECTED'))),
        target_id uuid,
        tenant_id uuid not null,
        transaction_id uuid,
        uetr varchar(36),
        primary key (id),
        constraint uk_remittance_ref unique (partner_id, direction, reference)
    );

    create table retention_rules (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        legal_reference varchar(300),
        period_months integer not null,
        record_type varchar(30) not null check ((record_type in ('CUSTOMER_RECORD','NOTIFICATION'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_retention_rules unique (tenant_id, record_type)
    );

    create table role_permission (
        role_id uuid DEFAULT gen_random_uuid() not null,
        permission_id uuid DEFAULT gen_random_uuid() not null,
        primary key (role_id, permission_id)
    );

    create table roles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        description varchar(255),
        role_name varchar(255) not null,
        status integer,
        tenant_id uuid,
        type integer,
        primary key (id),
        constraint uq_roles_tenant_name unique (tenant_id, role_name)
    );

    comment on column roles.type is
        '99 - Can not be changed/deleted';

    create table route_stops (
        officer_day_id uuid DEFAULT gen_random_uuid() not null,
        amount_due numeric(19,2),
        customer_id uuid,
        group_id uuid,
        label varchar(200),
        purpose varchar(30) not null,
        visited boolean not null,
        position integer not null,
        primary key (officer_day_id, position)
    );

    create table savings_accounts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_no varchar(30) not null,
        accrued_in_ledger numeric(19,2) not null,
        accrued_interest numeric(19,6) not null,
        auto_sweep boolean,
        branch_id uuid not null,
        close_reason varchar(500),
        closed_by uuid,
        closed_on date,
        currency varchar(3) not null,
        customer_id uuid not null,
        dormant_since date,
        last_accrual_date date,
        last_customer_activity_on date,
        last_interest_posted_on date,
        last_maintenance_fee_month varchar(7),
        ledger_balance numeric(19,2) not null,
        nominee_phone varchar(30),
        mandate varchar(255) not null check ((mandate in ('SINGLE','ANY_ONE','ALL_TO_SIGN'))),
        maturity_date date,
        maturity_instruction varchar(255) check ((maturity_instruction in ('RENEW','RELEASE'))),
        nominee_name varchar(150),
        nominee_phone_enc varchar(300),
        nominee_relationship varchar(50),
        opened_on date not null,
        opening_fee_charged boolean not null,
        product_id uuid not null,
        product_version_id uuid not null,
        reactivation_reason varchar(500),
        reactivation_requested_at timestamp(6),
        reactivation_requested_by uuid,
        status varchar(255) not null check ((status in ('PENDING_FUNDING','ACTIVE','DORMANT','CLOSED'))),
        tenant_id uuid not null,
        term_months integer,
        version bigint,
        primary key (id),
        constraint uq_savings_accounts_no unique (tenant_id, account_no)
    );

    create table savings_holds (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_id uuid not null,
        amount numeric(19,2),
        expires_on date,
        reason varchar(500) not null,
        reference_id varchar(100),
        reference_type varchar(40),
        release_reason varchar(500),
        released_at timestamp(6),
        released_by uuid,
        status varchar(255) not null check ((status in ('ACTIVE','RELEASED','EXPIRED'))),
        tenant_id uuid not null,
        type varchar(255) not null check ((type in ('HOLD','LIEN','FREEZE'))),
        primary key (id)
    );

    create table savings_interest_accruals (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_id uuid not null,
        accrual_date date not null,
        amount numeric(19,6) not null,
        balance numeric(19,2) not null,
        days integer not null,
        rate numeric(9,4) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_savings_accruals_day unique (account_id, accrual_date)
    );

    create table savings_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bank_account_code varchar(40) not null,
        cash_account_code varchar(40) not null,
        large_cash_threshold numeric(19,2),
        mobile_money_account_code varchar(40) not null,
        tenant_id uuid not null,
        withdrawal_approval_limit numeric(19,2),
        primary key (id),
        constraint uq_savings_settings_tenant unique (tenant_id)
    );

    create table savings_transactions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_id uuid not null,
        amount numeric(19,2) not null,
        approved_at timestamp(6),
        approved_by uuid,
        balance_after numeric(19,2),
        business_date date not null,
        channel varchar(255) not null check ((channel in ('CASH','MOBILE_MONEY','BANK','SYSTEM','GROUP_MEETING','FIELD_CASH','AGENT','REMITTANCE','CARD','COMPENSATION'))),
        direction varchar(255) not null check ((direction in ('CREDIT','DEBIT'))),
        external_ref varchar(100),
        fx_rate numeric(19,8),
        idempotency_key varchar(150),
        journal_entry_id uuid,
        narration varchar(300),
        original_amount numeric(19,2),
        original_currency varchar(3),
        parent_id uuid,
        reversal_of_id uuid,
        reversed_by_id uuid,
        review_comment varchar(500),
        source_of_funds varchar(300),
        status varchar(255) not null check ((status in ('POSTED','PENDING_APPROVAL','REJECTED','REVERSED','HELD'))),
        tenant_id uuid not null,
        transaction_no varchar(30) not null,
        type varchar(255) not null check ((type in ('DEPOSIT','WITHDRAWAL','FEE','INTEREST','WITHHOLDING_TAX','EARLY_BREAK_PENALTY','REVERSAL','MIGRATED_BALANCE','LOAN_OFFSET','UNCLAIMED_TRANSFER','ADJUSTMENT'))),
        primary key (id),
        constraint uq_savings_transactions_idempotency unique (tenant_id, idempotency_key)
    );

    create table scorecards (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        change_reason varchar(500),
        config text not null,
        status varchar(20) not null check ((status in ('DRAFT','APPROVED','RETIRED','REJECTED'))),
        tenant_id uuid not null,
        version integer not null,
        primary key (id),
        constraint uq_scorecards_version unique (tenant_id, version)
    );

    create table scoring_reviews (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid not null,
        assessment_id uuid not null,
        channel varchar(20) not null,
        customer_statement varchar(1000),
        outcome_reason varchar(1000),
        reviewed_at timestamp(6),
        reviewed_by uuid,
        status varchar(20) not null check ((status in ('OPEN','CONFIRMED','OVERRIDDEN'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table screening_results (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        category varchar(255) not null check ((category in ('SANCTION','PEP','BLACKLIST'))),
        customer_id uuid not null,
        list_name varchar(60) not null,
        list_version varchar(40) not null,
        match_score numeric(5,4) not null,
        matched_name varchar(300) not null,
        review_note varchar(500),
        reviewed_at timestamp(6),
        reviewed_by uuid,
        status varchar(255) not null check ((status in ('POTENTIAL','TRUE_MATCH','FALSE_POSITIVE'))),
        tenant_id uuid not null,
        watchlist_entry_id uuid not null,
        primary key (id),
        constraint uq_screening_customer_entry unique (customer_id, watchlist_entry_id)
    );

    create table self_service_payments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        channel varchar(10) not null,
        collection_id uuid not null,
        customer_id uuid not null,
        idempotency_key varchar(100) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_self_service_payment_key unique (tenant_id, idempotency_key)
    );

    create table settlement_offers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        discount numeric(19,2) not null,
        loan_id uuid not null,
        loan_no varchar(30) not null,
        reason varchar(1000) not null,
        status varchar(20) not null check ((status in ('PROPOSED','APPROVED','USED','REJECTED','EXPIRED'))),
        tenant_id uuid not null,
        used_transaction_id uuid,
        valid_until date not null,
        primary key (id)
    );

    create table sp_climate_rules (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        exposure varchar(10) not null check ((exposure in ('NONE','LOW','MEDIUM','HIGH'))),
        green boolean not null,
        kind varchar(10) not null check ((kind in ('SECTOR','REGION'))),
        match varchar(100) not null,
        reason varchar(300) not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table sp_climate_tags (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        basis varchar(10) not null check ((basis in ('MANUAL','AUTO'))),
        exposure varchar(10) not null check ((exposure in ('NONE','LOW','MEDIUM','HIGH'))),
        green boolean not null,
        reason varchar(500) not null,
        subject_id uuid not null,
        subject_type varchar(20) not null check ((subject_type in ('PRODUCT','LOAN'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_sp_climate_tags unique (tenant_id, subject_type, subject_id)
    );

    create table sp_ppi_tables (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        bands text not null,
        poverty_line varchar(100) not null,
        tenant_id uuid not null,
        version varchar(60) not null,
        primary key (id),
        constraint uq_sp_ppi_tables unique (tenant_id)
    );

    create table sp_profiles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        business_type varchar(60),
        captured_on date not null,
        customer_id uuid not null,
        first_time_borrower boolean not null,
        gender varchar(10),
        household_size integer,
        location varchar(20) not null check ((location in ('RURAL','PERI_URBAN','URBAN'))),
        poverty_likelihood numeric(6,2),
        ppi_score integer,
        ppi_version varchar(60),
        stage varchar(20) not null check ((stage in ('ONBOARDING','RENEWAL'))),
        tenant_id uuid not null,
        youth boolean not null,
        primary key (id)
    );

    create table sp_reports (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        board_comment varchar(1000),
        board_minute varchar(200),
        data text not null,
        period varchar(10) not null,
        prepared_by uuid not null,
        reviewed_at timestamp(6),
        reviewed_by uuid,
        status varchar(20) not null check ((status in ('DRAFT','BOARD_REVIEWED','SUPERSEDED'))),
        tenant_id uuid not null,
        version integer not null,
        primary key (id),
        constraint uq_sp_reports unique (tenant_id, period, version)
    );

    create table sp_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        indicator_codes text,
        tenant_id uuid not null,
        youth_age_limit integer not null,
        primary key (id),
        constraint uq_sp_settings unique (tenant_id)
    );

    create table sp_surveys (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        answered_on date not null,
        assets_acquired boolean not null,
        business_growth varchar(20) not null check ((business_growth in ('DECLINED','SAME','GREW'))),
        channel varchar(20) not null,
        children_in_school boolean,
        comments varchar(500),
        customer_id uuid not null,
        loan_cycle integer,
        loan_id uuid,
        satisfaction integer not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table staff_profiles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        employee_no varchar(40),
        full_name varchar(200) not null,
        job_title varchar(100),
        org_unit_id uuid not null,
        staff_function varchar(255) not null check ((staff_function in ('LOAN_OFFICER','TELLER','SUPERVISOR','BRANCH_MANAGER','CREDIT_ANALYST','COMPLIANCE_OFFICER','OTHER'))),
        status varchar(255) not null check ((status in ('ACTIVE','INACTIVE'))),
        tenant_id uuid not null,
        user_id uuid not null,
        primary key (id),
        constraint uq_staff_profiles_tenant_user unique (tenant_id, user_id),
        constraint uq_staff_profiles_tenant_employee_no unique (tenant_id, employee_no)
    );

    create table staff_transfers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customers_reassigned integer not null,
        from_org_unit_id uuid not null,
        portfolio_successor_id uuid,
        reason varchar(500) not null,
        staff_profile_id uuid not null,
        tenant_id uuid not null,
        to_org_unit_id uuid not null,
        primary key (id)
    );

    create table str_reports (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        action_taken varchar(1000),
        case_id uuid not null,
        fiu_reference varchar(100),
        goaml_xml text not null,
        reason varchar(2000) not null,
        report_no varchar(30) not null,
        status varchar(20) not null check ((status in ('DRAFT','SUBMITTED'))),
        submitted_at timestamp(6),
        submitted_by uuid,
        tenant_id uuid not null,
        primary key (id)
    );

    create table subscription_invoices (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        currency varchar(3) not null,
        due_on date not null,
        invoice_no varchar(30) not null,
        issued_on date not null,
        paid_on date,
        paid_recorded_by uuid,
        payment_reference varchar(100),
        period varchar(7) not null,
        plan_code varchar(40) not null,
        status varchar(20) not null check ((status in ('ISSUED','PAID','VOID_REQUESTED','VOID'))),
        tenant_id uuid not null,
        usage_id uuid,
        void_reason varchar(300),
        void_requested_by uuid,
        voided_by uuid,
        primary key (id),
        constraint uk_subscription_invoice_no unique (invoice_no),
        constraint uk_subscription_invoice_month unique (tenant_id, period)
    );

    create table subscription_plan_features (
        plan_id uuid DEFAULT gen_random_uuid() not null,
        feature_code varchar(60)
    );

    create table subscription_plans (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        code varchar(40) not null unique,
        currency varchar(3) not null,
        max_api_calls_per_day integer,
        max_branches integer,
        max_clients integer,
        max_loans integer,
        max_sms_per_month integer,
        max_storage_mb integer,
        max_users integer,
        name varchar(255) not null,
        price numeric(19,4) not null,
        tenancy_model varchar(255) not null check ((tenancy_model in ('SHARED_SCHEMA','SCHEMA_PER_TENANT','DEDICATED_DATABASE'))),
        primary key (id)
    );

    create table sync_operations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        batch_id varchar(100),
        client_id varchar(100) not null,
        detail varchar(1000),
        device_id varchar(100) not null,
        latitude numeric(10,7),
        longitude numeric(10,7),
        occurred_at timestamp(6),
        payload text,
        reason varchar(60),
        resolution varchar(500),
        resolved_at timestamp(6),
        resolved_by uuid,
        server_id varchar(60),
        server_state text,
        status varchar(20) not null check ((status in ('APPLIED','CONFLICT','REJECTED','RESOLVED'))),
        tenant_id uuid not null,
        type varchar(40) not null,
        user_id uuid not null,
        primary key (id),
        constraint uq_sync_client_id unique (tenant_id, client_id)
    );

    create table tax_fiscal_receipts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        accepted_at timestamp(6),
        attempts integer not null,
        authority varchar(20) not null check ((authority in ('NONE','TRA_EFDMS','KRA_ETIMS'))),
        authority_reference varchar(100),
        business_date date not null,
        currency varchar(3) not null,
        customer_id uuid,
        journal_entry_id uuid not null,
        last_error varchar(500),
        next_attempt_at timestamp(6),
        receipt_no varchar(30) not null,
        status varchar(20) not null check ((status in ('PENDING','ACCEPTED','REJECTED','FAILED'))),
        tax_amount numeric(19,4) not null,
        taxable_amount numeric(19,4) not null,
        tenant_id uuid not null,
        verification_code varchar(100),
        verification_url varchar(300),
        primary key (id),
        constraint uq_tax_receipts_entry unique (journal_entry_id),
        constraint uq_tax_receipts_no unique (tenant_id, receipt_no)
    );

    create table tax_lines (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_code varchar(20) not null,
        base_tax_amount numeric(19,4) not null,
        business_date date not null,
        currency varchar(3) not null,
        customer_id uuid,
        entry_no varchar(30) not null,
        event_type varchar(60) not null,
        journal_entry_id uuid not null,
        line_no integer not null,
        period varchar(7) not null,
        product_id uuid,
        rate numeric(9,4),
        receipt_id uuid,
        tax_amount numeric(19,4) not null,
        tax_type varchar(20) not null check ((tax_type in ('VAT','EXCISE','WITHHOLDING','STAMP_DUTY'))),
        taxable_amount numeric(19,4),
        tenant_id uuid not null,
        primary key (id)
    );

    create table tax_returns (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        breakdown text,
        currency varchar(3) not null,
        difference numeric(19,4) not null,
        difference_explanation varchar(1000),
        filed_at timestamp(6),
        filed_by uuid,
        filed_reference varchar(100),
        gl_amount numeric(19,4) not null,
        line_count integer not null,
        paid_at timestamp(6),
        payment_entry_id uuid,
        period varchar(7) not null,
        prepared_by uuid,
        status varchar(20) not null check ((status in ('DRAFT','APPROVED','FILED','PAID'))),
        tax_amount numeric(19,4) not null,
        tax_type varchar(20) not null check ((tax_type in ('VAT','EXCISE','WITHHOLDING','STAMP_DUTY'))),
        taxable_amount numeric(19,4) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_tax_returns unique (tenant_id, period, tax_type)
    );

    create table tax_rules (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_at timestamp(6),
        approved_by uuid,
        base varchar(20) not null check ((base in ('FEE','SAVINGS_INTEREST'))),
        decision_reason varchar(500),
        effective_from date not null,
        effective_to date,
        exempt boolean not null,
        fee_type varchar(30) check ((fee_type in ('APPLICATION','PROCESSING','DISBURSEMENT','INSURANCE','EARLY_SETTLEMENT','ACCOUNT_OPENING','MAINTENANCE','WITHDRAWAL','CLOSURE','OTHER'))),
        legal_reference varchar(300) not null,
        product_id uuid,
        rate numeric(9,4) not null,
        status varchar(20) not null check ((status in ('DRAFT','ACTIVE','REJECTED','RETIRED'))),
        tax_type varchar(20) not null check ((tax_type in ('VAT','EXCISE','WITHHOLDING','STAMP_DUTY'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table tax_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        authority varchar(20) not null check ((authority in ('NONE','TRA_EFDMS','KRA_ETIMS'))),
        device_id varchar(60),
        e_invoicing boolean not null,
        endpoint_url varchar(300),
        receipt_seq bigint not null,
        taxpayer_id varchar(30),
        tenant_id uuid not null,
        vat_number varchar(30),
        primary key (id),
        constraint uq_tax_settings_tenant unique (tenant_id)
    );

    create table tenant_administrators (
        tenant_id uuid DEFAULT gen_random_uuid() not null,
        email varchar(255) not null,
        name varchar(200) not null,
        phone varchar(30),
        position integer not null,
        primary key (tenant_id, position)
    );

    create table tenant_billing (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        billing_email varchar(150),
        converted boolean not null,
        converted_at timestamp(6),
        converted_by uuid,
        grace_days integer not null,
        tenant_id uuid not null,
        trial_ends_on date,
        primary key (id),
        constraint uk_tenant_billing_tenant unique (tenant_id)
    );

    create table tenant_branding (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        custom_domain varchar(255) unique,
        email_from varchar(255),
        logo_file_id uuid,
        primary_color varchar(7),
        secondary_color varchar(7),
        sms_sender_id varchar(11),
        tenant_id uuid DEFAULT gen_random_uuid() not null unique,
        primary key (id)
    );

    create table tenant_features (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        enabled boolean not null,
        feature_code varchar(60) not null,
        tenant_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id),
        constraint uq_tenant_features unique (tenant_id, feature_code)
    );

    create table tenant_settings (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        base_currency varchar(3) not null,
        fiscal_year_start_month integer not null,
        interest_method_default varchar(255) not null check ((interest_method_default in ('DECLINING_BALANCE','FLAT','DECLINING_BALANCE_EQUAL_INSTALMENTS'))),
        locale_default varchar(10) not null,
        time_zone varchar(40) not null,
        tenant_id uuid DEFAULT gen_random_uuid() not null unique,
        primary key (id)
    );

    create table tenant_status_requests (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        action varchar(255) not null check ((action in ('SUSPEND','REACTIVATE'))),
        decided_at timestamp(6),
        decided_by uuid,
        reason varchar(500) not null,
        status varchar(255) not null check ((status in ('PENDING_APPROVAL','APPROVED','REJECTED'))),
        tenant_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table tenants (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        activated_at timestamp(6),
        activated_by uuid,
        code varchar(40) not null unique,
        contact_email varchar(255) not null,
        contact_name varchar(255),
        contact_phone varchar(30),
        country_code varchar(2) not null,
        home_region varchar(20) not null,
        institution_type varchar(255) not null check ((institution_type in ('MFI','SACCO','MICROFINANCE_BANK','NGO_MFI','DIGITAL_LENDER','OTHER'))),
        legal_name varchar(255) not null,
        licence_no varchar(255),
        regulator varchar(255),
        status varchar(255) not null check ((status in ('PENDING','ACTIVE','SUSPENDED','TERMINATED'))),
        status_reason varchar(500),
        plan_id uuid DEFAULT gen_random_uuid() not null,
        primary key (id)
    );

    create table till_sessions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        business_date date not null,
        cash_in numeric(19,2) not null,
        cash_out numeric(19,2) not null,
        close_comment varchar(500),
        closed_at timestamp(6),
        closed_by uuid,
        count_id uuid,
        counted_at timestamp(6),
        counted_balance numeric(19,2),
        currency varchar(3) not null,
        status varchar(255) not null check ((status in ('OPEN','COUNTED','CLOSED'))),
        teller_user_id uuid not null,
        tenant_id uuid not null,
        till_id uuid not null,
        variance numeric(19,2),
        version bigint,
        primary key (id)
    );

    create table tills (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        code varchar(30) not null,
        currency varchar(3) not null,
        name varchar(150) not null,
        status varchar(255) not null check ((status in ('ACTIVE','INACTIVE'))),
        teller_user_id uuid not null,
        tenant_id uuid not null,
        till_limit numeric(19,2),
        transaction_limit numeric(19,2),
        vault_id uuid not null,
        primary key (id),
        constraint uq_tills_code unique (tenant_id, code)
    );

    create table top_up_offers (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        application_id uuid,
        campaign varchar(30) not null,
        currency varchar(3),
        customer_id uuid not null,
        expires_on date not null,
        loan_id uuid not null,
        loan_no varchar(30),
        max_amount numeric(19,2) not null,
        note varchar(200),
        status varchar(20) not null check ((status in ('SENT','NOT_SENT','TAKEN','EXPIRED'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table transfer_register (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        conditions varchar(1000),
        country_code varchar(2) not null,
        data_categories varchar(500) not null,
        decided_at timestamp(6),
        decided_by uuid,
        expires_on date,
        frequency varchar(100),
        last_transfer_at timestamp(6),
        legal_basis varchar(300),
        permit_ref varchar(100),
        purpose varchar(500) not null,
        recipient_code varchar(60) not null,
        recipient_name varchar(200) not null,
        request_no varchar(30) not null,
        status varchar(20) not null check ((status in ('REQUESTED','APPROVED','REJECTED','REVOKED'))),
        tenant_id uuid not null,
        transfers_logged bigint not null,
        primary key (id)
    );

    create table unclaimed_items (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        account_id uuid not null,
        account_no varchar(40) not null,
        amount numeric(19,2) not null,
        branch_id uuid,
        currency varchar(3) not null,
        customer_id uuid not null,
        last_activity_on date,
        note varchar(300),
        run_id uuid not null,
        status varchar(20) not null check ((status in ('INCLUDED','EXCLUDED','TRANSFERRED','RESTORED','REMITTED'))),
        primary key (id)
    );

    create table unclaimed_runs (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        as_of date not null,
        authority varchar(150) not null,
        prepared_by uuid not null,
        remittance_reference varchar(100),
        remitted_by uuid,
        remitted_on date,
        run_no varchar(30) not null,
        signed_off_at timestamp(6),
        signed_off_by uuid,
        status varchar(20) not null check ((status in ('PREPARED','TRANSFERRED','REMITTED','CANCELLED'))),
        statutory_months integer not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_unclaimed_run_no unique (tenant_id, run_no)
    );

    create table uploads (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        content_type varchar(255),
        file_desc varchar(255),
        file_name varchar(255) not null unique,
        file_type varchar(255) not null check ((file_type in ('NATIONAL_ID_OR_PASSPORT','PROOF_OF_ADDRESS','PASSPORT_PHOTO','CUSTOMER_SIGNATURE','INCOME_PROOF','CERTIFICATE_OF_INCORPORATION','BUSINESS_LICENSE','TAX_IDENTIFICATION_CERTIFICATE','VAT_REGISTRATION_CERTIFICATE','MEMORANDUM_AND_ARTICLES_OF_ASSOCIATION','POWER_OF_ATTORNEY','BANK_REFERENCE_LETTER','REGULATORY_CERTIFICATE','LOAN_AGREEMENT','COLLATERAL_DOCUMENT','GUARANTOR_DOCUMENT','GROUP_CONSTITUTION','MEETING_MINUTES','REGULATORY_RETURN','SOCIAL_PERFORMANCE_REPORT','TENANT_LOGO','PORTAL_DOCUMENTS','OTHER'))),
        file_size_kb numeric(38,0),
        tenant_id uuid,
        primary key (id)
    );

    create table user_mfa (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        enabled_at timestamp(6),
        last_used_step bigint not null,
        pending_secret varchar(64),
        totp_secret varchar(64),
        pending_secret_enc varchar(300),
        recovery_code_hashes varchar(1000),
        tenant_id uuid,
        totp_enabled boolean not null,
        totp_secret_enc varchar(300),
        user_id uuid not null,
        primary key (id),
        constraint uq_user_mfa_user unique (user_id)
    );

    create table user_role (
        user_id uuid DEFAULT gen_random_uuid() not null,
        role_id uuid DEFAULT gen_random_uuid() not null
    );

    create table users (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        activation_attempts INTEGER DEFAULT 0,
        activation_code varchar(255),
        activation_code_expiry timestamp(6),
        activation_locked boolean default false,
        activation_token varchar(255),
        active boolean,
        approval_status varchar(255) check ((approval_status in ('PENDING_APPROVAL','APPROVED','REJECTED'))),
        approved_at timestamp(6),
        approved_by uuid,
        branch_id uuid,
        category varchar(255) check ((category in ('LOGISTIC_CUSTOMER','DRIVER','LOGISTIC_COMPANY','FLEET_COMPANY','GARAGE','SPARE_PART_SELLER','GARAGE_CUSTOMER','CLIENT','FIRM','ADVOCATE'))),
        email varchar(255) not null unique,
        first_name varchar(255),
        is_locked boolean default false,
        last_login timestamp(6),
        last_name varchar(255),
        last_pass_change_at timestamp(6),
        middle_name varchar(255),
        mobile_number varchar(255),
        name varchar(255),
        pass_change integer,
        password varchar(255),
        status INTEGER DEFAULT 0,
        tenant_id uuid,
        type varchar(255) check ((type in ('SUPER_ADMIN','ADMIN','LOGISTIC_CUSTOMER','DRIVER','LOGISTIC_COMPANY','FLEET_COMPANY','GARAGE','SPARE_PART_SELLER','GARAGE_CUSTOMER','CLIENT','FIRM','ADVOCATE','CUSTOMER'))),
        primary key (id)
    );

    create table ussd_service_codes (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        key_hash varchar(64) not null,
        service_code varchar(30) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ussd_service_code unique (service_code)
    );

    create table ussd_sessions (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        customer_id uuid,
        last_input_at timestamp(6),
        msisdn_masked varchar(20),
        outcome varchar(100),
        session_id varchar(100) not null,
        started_at timestamp(6) not null,
        steps integer,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_ussd_session unique (tenant_id, session_id)
    );

    create table vault_days (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        branch_id uuid not null,
        business_date date not null,
        close_confirmed_by uuid,
        close_count_id uuid,
        close_counted numeric(19,2),
        close_variance numeric(19,2),
        closed_at timestamp(6),
        closed_by uuid,
        comment varchar(500),
        currency varchar(3) not null,
        insurance_exception varchar(500),
        open_confirmed_by uuid,
        open_count_id uuid,
        open_counted numeric(19,2),
        open_variance numeric(19,2),
        opened_at timestamp(6),
        status varchar(20) not null check ((status in ('OPENING','OPEN','CLOSING','CLOSED'))),
        tenant_id uuid not null,
        vault_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_vault_day unique (vault_id, business_date)
    );

    create table vaults (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        balance numeric(19,2) not null,
        branch_id uuid not null,
        code varchar(30) not null,
        currency varchar(3) not null,
        insurance_limit numeric(19,2),
        name varchar(150) not null,
        tenant_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_vaults_branch_currency unique (tenant_id, branch_id, currency),
        constraint uq_vaults_code unique (tenant_id, code)
    );

    create table vc_agreements (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agreement_no varchar(30) not null,
        approved_at timestamp(6),
        approved_by uuid,
        crop varchar(60) not null,
        document_ids varchar(500),
        group_id uuid not null,
        harvest_on date not null,
        input_package varchar(500) not null,
        insurance_policy varchar(100),
        max_per_farmer numeric(19,2) not null,
        offtaker_account varchar(60),
        offtaker_name varchar(150) not null,
        planting_on date not null,
        product_id uuid not null,
        season varchar(30) not null,
        status varchar(20) not null check ((status in ('DRAFT','ACTIVE','CLOSED','REJECTED'))),
        supplier_account varchar(60) not null,
        supplier_name varchar(150) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uq_vc_agreements_no unique (tenant_id, agreement_no)
    );

    create table vc_deliveries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agreement_id uuid not null,
        application_id uuid not null,
        confirmed_at timestamp(6),
        confirmed_by uuid,
        customer_id uuid not null,
        delivered_on date not null,
        delivery_note_no varchar(60) not null,
        file_id uuid,
        items varchar(500) not null,
        status varchar(20) not null check ((status in ('RECORDED','CONFIRMED','PAID'))),
        supplier_payment_id uuid,
        tenant_id uuid not null,
        value numeric(19,2) not null,
        primary key (id),
        constraint uq_vc_deliveries_note unique (tenant_id, delivery_note_no)
    );

    create table vc_remittance_lines (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        applied numeric(19,2) not null,
        customer_id uuid,
        customer_no varchar(30) not null,
        deduction numeric(19,2) not null,
        excess numeric(19,2) not null,
        gross_sale numeric(19,2),
        line_no integer not null,
        loan_id uuid,
        note varchar(300),
        outstanding_before numeric(19,2),
        remittance_id uuid not null,
        shortfall numeric(19,2) not null,
        status varchar(20) not null check ((status in ('MATCHED','UNMATCHED','APPLIED','SHORTFALL','OVERPAID','FAILED'))),
        primary key (id)
    );

    create table vc_remittances (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agreement_id uuid not null,
        applied_at timestamp(6),
        applied_by uuid,
        lines_total numeric(19,2) not null,
        reference varchar(100) not null,
        remitted_total numeric(19,2) not null,
        source varchar(20) not null check ((source in ('OFFTAKER','INSURANCE'))),
        status varchar(20) not null check ((status in ('MISMATCH','RECONCILED','APPLIED'))),
        tenant_id uuid not null,
        primary key (id),
        constraint uq_vc_remittances_ref unique (tenant_id, reference)
    );

    create table vc_supplier_payments (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        agreement_id uuid not null,
        amount numeric(19,2) not null,
        approved_by uuid,
        bank_reference varchar(100),
        deliveries integer not null,
        delivery_ids text not null,
        delivery_value numeric(19,2) not null,
        journal_entry_id uuid,
        paid_at timestamp(6),
        prepared_by uuid not null,
        status varchar(20) not null check ((status in ('PREPARED','PAID'))),
        tenant_id uuid not null,
        primary key (id)
    );

    create table vsla_cycles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        cycle_no integer not null,
        end_date date not null,
        group_id uuid not null,
        loan_multiple integer not null,
        max_shares integer not null,
        min_shares integer not null,
        service_charge_percent numeric(9,4) not null,
        share_price numeric(19,2) not null,
        share_value numeric(19,6),
        shared_out_at timestamp(6),
        shared_out_by uuid,
        social_fund_per_meeting numeric(19,2) not null,
        start_date date not null,
        status varchar(20) not null check ((status in ('ACTIVE','SHARED_OUT'))),
        tenant_id uuid not null,
        version bigint,
        primary key (id),
        constraint uq_vsla_cycle unique (group_id, cycle_no)
    );

    create table vsla_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        amount numeric(19,2) not null,
        customer_id uuid not null,
        cycle_id uuid not null,
        kind varchar(20) not null check ((kind in ('SHARES','SOCIAL_FUND','SOCIAL_PAYOUT','FINE','LOAN_OUT','LOAN_REPAID','SERVICE_CHARGE','SHARE_OUT'))),
        meeting_id uuid,
        narration varchar(300),
        shares integer not null,
        tenant_id uuid not null,
        primary key (id)
    );

    create table watchlist_entries (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        category varchar(255) not null check ((category in ('SANCTION','PEP','BLACKLIST'))),
        country_code varchar(2),
        date_of_birth date,
        full_name varchar(300) not null,
        id_number varchar(60),
        list_name varchar(60) not null,
        list_version varchar(40) not null,
        remarks varchar(500),
        tenant_id uuid,
        primary key (id)
    );

    create index ix_access_review_items_review 
       on access_review_items (review_id);

    create index ix_agent_float_agent 
       on agent_float_entries (agent_id);

    create index ix_agent_txn_agent 
       on agent_transactions (agent_id, created_at);

    create index ix_aml_alerts_status 
       on aml_alerts (tenant_id, status);

    create index ix_aml_alerts_reference 
       on aml_alerts (tenant_id, transaction_ref);

    create index ix_aml_cases_customer 
       on aml_cases (tenant_id, customer_id, status);

    create index ix_aml_events_customer 
       on aml_events (tenant_id, customer_id, occurred_at);

    create index ix_aml_events_reference 
       on aml_events (tenant_id, reference);

    create index ix_aml_monitored_customer 
       on aml_monitored_customers (tenant_id, customer_id);

    create index ix_assessments_application 
       on assessments (application_id, created_at);

    create index ix_assessments_tenant 
       on assessments (tenant_id, created_at);

    create index ix_audit_tenant_time 
       on audit_records (tenant_id, occurred_at);

    create index ix_audit_entity 
       on audit_records (tenant_id, entity_type, entity_id);

    create index ix_audit_actor 
       on audit_records (tenant_id, actor_id, occurred_at);

    create index ix_audit_unsealed 
       on audit_records (sealed, id);

    create index ix_audit_chain 
       on audit_records (tenant_id, chain_index);

    create index ix_bnpl_checkouts_customer 
       on bnpl_checkouts (tenant_id, customer_id);

    create index ix_bnpl_checkouts_merchant 
       on bnpl_checkouts (merchant_id, status);

    create index ix_bnpl_settlements_merchant 
       on bnpl_settlements (merchant_id, created_at);

    create index ix_bureau_enquiries_customer 
       on bureau_enquiries (tenant_id, customer_id, created_at);

    create index ix_bureau_submissions_period 
       on bureau_submissions (tenant_id, period);

    create index ix_card_auth_status 
       on card_authorisations (tenant_id, status);

    create index ix_card_auth_card_day 
       on card_authorisations (card_id, created_at);

    create index ix_card_disputes_status 
       on card_disputes (tenant_id, status);

    create index ix_card_fees_status 
       on card_fees (tenant_id, status);

    create index ix_card_refunds_settlement 
       on card_refunds (tenant_id, settlement_id);

    create index ix_cards_customer 
       on cards (tenant_id, customer_id);

    create index idx_cash_movements_session 
       on cash_movements (till_session_id);

    create index idx_cash_movements_vault 
       on cash_movements (vault_id, status);

    create index idx_cash_movements_reference 
       on cash_movements (tenant_id, reference);

    create index ix_charity_distributions 
       on charity_distributions (tenant_id, created_at);

    create index ix_collateral_assets_owner 
       on collateral_assets (tenant_id, owner_customer_id);

    create index ix_collateral_assets_reference 
       on collateral_assets (tenant_id, type, reference);

    create index ix_collateral_pledges_asset 
       on collateral_pledges (asset_id);

    create index ix_collateral_pledges_application 
       on collateral_pledges (tenant_id, application_id);

    create index ix_collateral_pledges_loan 
       on collateral_pledges (loan_id);

    create index ix_collateral_valuations_asset 
       on collateral_valuations (asset_id);

    create index ix_collection_actions_case 
       on collection_actions (case_id, at);

    create index ix_collection_offsets_case 
       on collection_offsets (case_id);

    create index ix_complaint_notes 
       on complaint_notes (complaint_id, created_at);

    create index ix_complaint_remedies 
       on complaint_remedies (complaint_id);

    create index ix_cons_eliminations 
       on cons_eliminations (close_id);

    create index ix_cons_ic_matches 
       on cons_ic_matches (close_id);

    create index ix_consents_subject 
       on consents (tenant_id, customer_id, purpose_code);

    create index ix_credit_line_reviews 
       on credit_line_reviews (line_id);

    create index ix_credit_line_tx 
       on credit_line_transactions (line_id, business_date);

    create index ix_credit_lines_status 
       on credit_lines (tenant_id, status);

    create index ix_leads_phone 
       on crm_leads (tenant_id, phone_index);

    create index ix_leads_officer 
       on crm_leads (tenant_id, assigned_to, status);

    create index ix_branch_transfers_customer 
       on customer_branch_transfers (tenant_id, customer_id);

    create index idx_customer_change_requests_tenant_status 
       on customer_change_requests (tenant_id, status);

    create index idx_customer_change_requests_customer 
       on customer_change_requests (customer_id);

    create index idx_customer_name_tokens_token 
       on customer_name_tokens (token_bidx);

    create index idx_customer_status_history_customer 
       on customer_status_history (customer_id);

    create index idx_customers_tenant_id_number_bidx 
       on customers (tenant_id, id_number_bidx);

    create index idx_customers_tenant_phone_bidx 
       on customers (tenant_id, phone_bidx);

    create index idx_customers_tenant_email_bidx 
       on customers (tenant_id, email_bidx);

    create index idx_customers_tenant_status 
       on customers (tenant_id, status);

    create index ix_dsr_tenant_status 
       on data_subject_requests (tenant_id, status, due_date);

    create index ix_debt_checks_tenant 
       on debt_checks (tenant_id, created_at);

    create index ix_delinquency_cases_queue 
       on delinquency_cases (tenant_id, status, priority_score);

    create index ix_delinquency_cases_loan 
       on delinquency_cases (tenant_id, loan_id, status);

    create index ix_signing_keys_tenant 
       on document_signing_keys (tenant_id, status);

    create index ix_ecl_loan_flags_loan 
       on ecl_loan_flags (tenant_id, loan_id);

    create index ix_ecl_overlays_run 
       on ecl_overlays (run_id);

    create index ix_ecl_parameters_tenant 
       on ecl_parameters (tenant_id);

    create index ix_ecl_results_run 
       on ecl_results (run_id, stage);

    create index ix_ecl_results_loan 
       on ecl_results (loan_id);

    create index ix_ecl_runs_tenant 
       on ecl_runs (tenant_id, as_of);

    create index ix_ecl_scenarios_tenant 
       on ecl_scenarios (tenant_id);

    create index ix_field_alerts_open 
       on field_alerts (tenant_id, status);

    create index idx_field_assignments_officer 
       on field_assignments (tenant_id, officer_user_id);

    create index idx_field_assignments_unit 
       on field_assignments (tenant_id, org_unit_id);

    create index ix_field_cash_officer 
       on field_cash_entries (tenant_id, officer_id);

    create index ix_field_cash_receipt 
       on field_cash_entries (tenant_id, receipt_no);

    create index ix_field_visits_officer 
       on field_visits (tenant_id, officer_id, check_in_at);

    create index ix_field_visits_customer 
       on field_visits (tenant_id, customer_id);

    create index ix_fraud_actions_case 
       on fraud_actions (case_id);

    create index ix_fraud_alerts_status 
       on fraud_alerts (tenant_id, status);

    create index ix_fraud_blacklist 
       on fraud_blacklist (tenant_id, kind, value_index, status);

    create index ix_fraud_cases_status 
       on fraud_cases (tenant_id, status);

    create index ix_fraud_evidence_case 
       on fraud_evidence (case_id);

    create index ix_fx_quotes_pair 
       on fx_quotes (rate_date, currency, quote_currency);

    create index ix_fx_rates_pair 
       on fx_rates (currency, quote_currency, rate_date, status);

    create index idx_gl_accounts_tenant_parent 
       on gl_accounts (tenant_id, parent_id);

    create index ix_group_fund_group 
       on group_fund_entries (group_id, fund);

    create index ix_group_members_group 
       on group_members (group_id);

    create index ix_group_members_customer 
       on group_members (tenant_id, customer_id);

    create index ix_inbound_messages_status 
       on inbound_messages (tenant_id, status);

    create index ix_claims_status 
       on insurance_claims (tenant_id, status);

    create index ix_policies_status 
       on insurance_policies (tenant_id, status);

    create index idx_journal_entries_tenant_date 
       on journal_entries (tenant_id, business_date);

    create index idx_journal_lines_entry 
       on journal_lines (entry_id);

    create index idx_journal_lines_account_date 
       on journal_lines (tenant_id, gl_account_id, business_date);

    create index ix_key_facts_deliveries_offer 
       on key_facts_deliveries (offer_id);

    create index idx_kyc_profiles_tenant_status 
       on kyc_profiles (tenant_id, status);

    create index idx_kyc_profiles_review 
       on kyc_profiles (status, next_review_date);

    create index ix_legal_cases_loan 
       on legal_cases (tenant_id, loan_id);

    create index ix_legal_costs_case 
       on legal_costs (case_id);

    create index ix_legal_holds_scope 
       on legal_holds (tenant_id, scope_type, scope_id);

    create index ix_legal_steps_case 
       on legal_steps (case_id, step_date);

    create index idx_loan_allocations_transaction 
       on loan_allocations (transaction_id);

    create index idx_loan_applications_customer 
       on loan_applications (tenant_id, customer_id);

    create index idx_loan_applications_status 
       on loan_applications (tenant_id, status);

    create index ix_loan_approval_bands_tenant 
       on loan_approval_bands (tenant_id);

    create index ix_field_verifications_application 
       on loan_field_verifications (tenant_id, application_id);

    create index ix_loan_offers_application 
       on loan_offers (tenant_id, application_id);

    create index ix_loan_restructures_loan 
       on loan_restructures (tenant_id, loan_id);

    create index ix_loan_tranches_loan 
       on loan_tranches (loan_id);

    create index idx_loan_transactions_loan 
       on loan_transactions (loan_id, business_date);

    create index ix_loan_writeoffs_loan 
       on loan_writeoffs (tenant_id, loan_id);

    create index idx_loans_customer 
       on loans (tenant_id, customer_id);

    create index idx_loans_status 
       on loans (tenant_id, status);

    create index idx_login_attempts_user 
       on login_attempts (user_name);

    create index ix_migration_batches_tenant 
       on migration_batches (tenant_id, status);

    create index ix_migration_rows_batch 
       on migration_rows (batch_id, kind, row_no);

    create index ix_model_gov_tasks 
       on model_gov_tasks (tenant_id, closed_at);

    create index ix_murabaha_application 
       on murabaha_contracts (tenant_id, application_id);

    create index idx_notification_messages_customer 
       on notification_messages (tenant_id, customer_id);

    create index idx_notification_messages_created 
       on notification_messages (tenant_id, created_at);

    create index idx_notification_templates_lookup 
       on notification_templates (tenant_id, event, language, status);

    create index ix_ob_access_client 
       on ob_access_log (client_id, created_at);

    create index ix_ob_access_consent 
       on ob_access_log (consent_id);

    create index ix_ops_control_tasks 
       on ops_control_tasks (control_id, closed_at);

    create index ix_ops_evidence_control 
       on ops_evidence (control_id, collected_at);

    create index ix_ops_incident_events 
       on ops_incident_events (incident_id, at);

    create index ix_ops_incident_tasks 
       on ops_incident_tasks (incident_id);

    create index ix_ops_regulatory_reports 
       on ops_regulatory_reports (tenant_id, incident_id);

    create index ix_ops_resilience_tests 
       on ops_resilience_tests (type, performed_at);

    create index ix_ops_supplier_assessments 
       on ops_supplier_assessments (supplier_id);

    create index ix_ops_supplier_contracts 
       on ops_supplier_contracts (supplier_id);

    create index ix_ops_supplier_exit_tests 
       on ops_supplier_exit_tests (supplier_id);

    create index idx_org_units_tenant_parent 
       on org_units (tenant_id, parent_id);

    create index idx_org_units_tenant_path 
       on org_units (tenant_id, path);

    create index idx_par_snapshots_tenant_date 
       on par_snapshots (tenant_id, snapshot_date);

    create index idx_payment_collections_status 
       on payment_collections (tenant_id, status);

    create index ix_payroll_lines_schedule 
       on payroll_deduction_lines (schedule_id);

    create index ix_payroll_employees_customer 
       on payroll_employees (tenant_id, customer_id);

    create index idx_product_changes_product 
       on product_changes (product_id, created_at);

    create index idx_product_versions_tenant 
       on product_versions (tenant_id);

    create index ix_promises_case 
       on promises_to_pay (case_id, status);

    create index ix_provider_events_route 
       on provider_events (route_id, created_at);

    create index idx_refresh_tokens_user 
       on refresh_tokens (user_id);

    create index idx_refresh_tokens_family 
       on refresh_tokens (family_id);

    create index ix_reg_files_return 
       on reg_files (return_id);

    create index ix_reg_insiders 
       on reg_insiders (tenant_id, customer_id);

    create index ix_partner_settlements_partner 
       on remittance_partner_settlements (tenant_id, partner_id);

    create index ix_partner_statements_partner 
       on remittance_partner_statements (tenant_id, partner_id);

    create index ix_remittances_status 
       on remittances (tenant_id, status);

    create index ix_remittances_customer 
       on remittances (tenant_id, customer_id);

    create index idx_savings_accounts_customer 
       on savings_accounts (tenant_id, customer_id);

    create index idx_savings_accounts_status 
       on savings_accounts (tenant_id, status);

    create index idx_savings_holds_account 
       on savings_holds (account_id, status);

    create index idx_savings_transactions_account 
       on savings_transactions (account_id, business_date);

    create index idx_savings_transactions_parent 
       on savings_transactions (parent_id);

    create index ix_scoring_reviews 
       on scoring_reviews (tenant_id, status);

    create index idx_screening_results_tenant_status 
       on screening_results (tenant_id, status);

    create index ix_settlement_offers_loan 
       on settlement_offers (tenant_id, loan_id, status);

    create index ix_sp_profiles 
       on sp_profiles (tenant_id, customer_id, captured_on);

    create index ix_sp_surveys 
       on sp_surveys (tenant_id, answered_on);

    create index idx_staff_transfers_profile 
       on staff_transfers (staff_profile_id);

    create index ix_str_reports_case 
       on str_reports (case_id);

    create index ix_sync_ops_status 
       on sync_operations (tenant_id, status);

    create index ix_tax_receipts_status 
       on tax_fiscal_receipts (status, next_attempt_at);

    create index ix_tax_lines_period 
       on tax_lines (tenant_id, period, tax_type);

    create index ix_tax_lines_entry 
       on tax_lines (journal_entry_id);

    create index ix_tax_rules_tenant 
       on tax_rules (tenant_id, status);

    create index idx_till_sessions_till 
       on till_sessions (till_id, status);

    create index idx_till_sessions_teller 
       on till_sessions (tenant_id, teller_user_id, status);

    create index idx_tills_teller 
       on tills (tenant_id, teller_user_id);

    create index ix_top_up_offers_loan 
       on top_up_offers (tenant_id, loan_id, status);

    create index ix_transfer_register_recipient 
       on transfer_register (tenant_id, recipient_code, status);

    create index ix_unclaimed_items_run 
       on unclaimed_items (run_id);

    create index ix_unclaimed_items_account 
       on unclaimed_items (account_id);

    create index idx_uploads_tenant 
       on uploads (tenant_id);

    create index ix_vc_deliveries_agreement 
       on vc_deliveries (agreement_id);

    create index ix_vc_remittance_lines 
       on vc_remittance_lines (remittance_id);

    create index ix_vc_supplier_payments 
       on vc_supplier_payments (agreement_id);

    create index ix_vsla_entries_cycle 
       on vsla_entries (cycle_id, customer_id);

    create index idx_watchlist_entries_tenant 
       on watchlist_entries (tenant_id);

    alter table if exists access_change_request_items 
       add constraint FKq9e31u7rbol5b29sis0gig3a9 
       foreign key (request_id) 
       references access_change_requests;

    alter table if exists cash_count_lines 
       add constraint FKg1jwsyxxpgidrk5gen15kce7j 
       foreign key (count_id) 
       references cash_counts;

    alter table if exists collection_bucket_owners 
       add constraint FK6j007qydm7m9jwuivyn9j3gok 
       foreign key (settings_id) 
       references collection_settings;

    alter table if exists committee_members 
       add constraint FKdbyrs7nuk0wmqxsa2eudddp7h 
       foreign key (committee_id) 
       references committees;

    alter table if exists customer_addresses 
       add constraint FKrvr6wl9gll7u98cda18smugp4 
       foreign key (customer_id) 
       references customers;

    alter table if exists customer_business_profiles 
       add constraint FKsvlwxjrmwgt5t5ao8492x3quy 
       foreign key (customer_id) 
       references customers;

    alter table if exists customer_contacts 
       add constraint FK729j9cwisdda2ecw8hq5b9vy4 
       foreign key (customer_id) 
       references customers;

    alter table if exists customer_employment 
       add constraint FK9ksma0n7974dxn0mvva16cfc1 
       foreign key (customer_id) 
       references customers;

    alter table if exists customer_joint_holders 
       add constraint FKa1wv5j9ubkr0im3x5c3glqbws 
       foreign key (holder_id) 
       references customers;

    alter table if exists customer_joint_holders 
       add constraint FK3onqgtvimqyy3d7q7dh0ysyqh 
       foreign key (customer_id) 
       references customers;

    alter table if exists customer_name_tokens 
       add constraint FK859sbq3l9g70hcb8moeew5s77 
       foreign key (customer_id) 
       references customers;

    alter table if exists eod_run_steps 
       add constraint FKdcypa9hn54ltgjwcbltb3qtc0 
       foreign key (run_id) 
       references eod_runs;

    alter table if exists group_meeting_lines 
       add constraint FKfvid280acs8h1t5xsabnafo4m 
       foreign key (meeting_id) 
       references group_meetings;

    alter table if exists household_members 
       add constraint FKhvbpkj81bvht9nljvmrh6smju 
       foreign key (customer_id) 
       references customers;

    alter table if exists kyc_checks 
       add constraint FKppg26i6jhffywswbkk3bakqqy 
       foreign key (kyc_profile_id) 
       references kyc_profiles;

    alter table if exists kyc_documents 
       add constraint FK15x2qqepepu2f5cq19vqb8c2t 
       foreign key (kyc_profile_id) 
       references kyc_profiles;

    alter table if exists loan_application_collateral 
       add constraint FKr752jgmwj7mffpcqi6a1aiyrq 
       foreign key (application_id) 
       references loan_applications;

    alter table if exists loan_application_documents 
       add constraint FKr60k2k5da9y0i6hyifs5kcl3t 
       foreign key (application_id) 
       references loan_applications;

    alter table if exists loan_application_guarantors 
       add constraint FK71vid6bdp9jaf48lx0dl4clpy 
       foreign key (application_id) 
       references loan_applications;

    alter table if exists loan_application_votes 
       add constraint FK62hm5jjnpt0e2fjnxbhl8p8jn 
       foreign key (application_id) 
       references loan_applications;

    alter table if exists loan_writeoff_approvals 
       add constraint FKp2x35xe2jldu70qgikc81nidu 
       foreign key (writeoff_id) 
       references loan_writeoffs;

    alter table if exists ops_incident_tenants 
       add constraint FK86973tv2m3737uyqfy4d8vsm0 
       foreign key (incident_id) 
       references ops_incidents;

    alter table if exists org_unit_working_days 
       add constraint FKbtc8985g7e7lt0yhdbnu80pm9 
       foreign key (org_unit_id) 
       references org_units;

    alter table if exists password_reset_tokens 
       add constraint FKk3ndxg5xp6v7wd4gjyusp15gq 
       foreign key (user_id) 
       references users;

    alter table if exists product_availability 
       add constraint FKbp2qv5m1gy8y4h92crtoyqyjf 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_eligible_customer_types 
       add constraint FK3e6vufvms80devf9n1ot2tp6p 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_eligible_segments 
       add constraint FKlyc2a2vcph11beaoymwu7bfxb 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_fees 
       add constraint FK74rp6scmysg19m3xuun55qkq9 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_gl_mappings 
       add constraint FKpvcpin4q78hdvrqe98ajdnqqy 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_penalties 
       add constraint FKknbhnq38kxi2gbpyxvpth60jl 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_required_documents 
       add constraint FKpmgb7s3tk3dx7y4gi7g1cy3a6 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_version_allocation 
       add constraint FK4fb62m69cq2ojhec8dxtvokb6 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists product_version_frequencies 
       add constraint FKdnutf1cn27wkd7nhynkrkvb3i 
       foreign key (product_version_id) 
       references product_versions;

    alter table if exists remittance_statement_lines 
       add constraint FKnsdr2qh2l8eymacun9d9wkj6k 
       foreign key (statement_id) 
       references remittance_partner_statements;

    alter table if exists role_permission 
       add constraint FK2xn8qv4vw30i04xdxrpvn3bdi 
       foreign key (permission_id) 
       references permissions;

    alter table if exists role_permission 
       add constraint FKtfgq8q9blrp0pt1pvggyli3v9 
       foreign key (role_id) 
       references roles;

    alter table if exists route_stops 
       add constraint FKejr48y8tuvc9nh4a22u4d9msa 
       foreign key (officer_day_id) 
       references officer_days;

    alter table if exists subscription_plan_features 
       add constraint FKc6lqgpqagbm2w7hghiokkcsgw 
       foreign key (plan_id) 
       references subscription_plans;

    alter table if exists tenant_administrators 
       add constraint FKtcrcjcd8ike08on6xqchbvigg 
       foreign key (tenant_id) 
       references tenants;

    alter table if exists tenant_branding 
       add constraint FK685jl9cbdiva3nuv7tv927xjb 
       foreign key (tenant_id) 
       references tenants;

    alter table if exists tenant_features 
       add constraint FKnicyq0t3ua82olw4lqqo5mlkd 
       foreign key (tenant_id) 
       references tenants;

    alter table if exists tenant_settings 
       add constraint FKiakkc7wc7l3i5h65ekd6tlb4n 
       foreign key (tenant_id) 
       references tenants;

    alter table if exists tenant_status_requests 
       add constraint FKj8gh2bwx04hs2ma61lpnwiiq8 
       foreign key (tenant_id) 
       references tenants;

    alter table if exists tenants 
       add constraint FKrgqngnvldmmt6mslunun7uc0 
       foreign key (plan_id) 
       references subscription_plans;

    alter table if exists user_role 
       add constraint FKt7e7djp752sqn6w22i6ocqy6q 
       foreign key (role_id) 
       references roles;

    alter table if exists user_role 
       add constraint FKj345gk1bovqvfame88rcx7yyx 
       foreign key (user_id) 
       references users;
