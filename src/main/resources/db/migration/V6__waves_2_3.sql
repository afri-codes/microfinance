-- Waves 2 and 3: group relatives limit (BP-10), guarantor recovery (BP-28), regulatory XLSX/XBRL (BP-40), help articles
-- (BP-42), failed-event replay (BP-46), Ijara / Musharakah / Mudarabah (BP-67), IVR (BP-72).
-- reg_returns.format gains XLSX and XBRL: EnumCheckConstraints widens the CHECK constraint at start-up.

alter table collection_offsets add column if not exists guarantor_customer_id uuid;

create table failed_events (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        attempts integer not null,
        error varchar(2000),
        event_type varchar(300) not null,
        handler varchar(200) not null,
        last_attempt_at timestamp(6),
        payload text not null,
        resolution_note varchar(500),
        resolved_by uuid,
        status varchar(20) not null check ((status in ('FAILED','REPLAYED','DISCARDED'))),
        primary key (id)
    );

alter table group_settings add column if not exists max_close_relatives integer;

create table ivr_calls (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        caller_masked varchar(20),
        ended_at timestamp(6),
        inputs varchar(200),
        ivr_number varchar(30) not null,
        outcome varchar(30),
        pin_enc varchar(300),
        session_id varchar(100) not null,
        tenant_id uuid,
        primary key (id),
        constraint uk_ivr_call unique (session_id)
    );

create table mudarabah_contracts (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_by uuid,
        branch_id uuid,
        capital numeric(19,2) not null,
        capital_outstanding numeric(19,2) not null,
        closed_on date,
        contract_no varchar(30) not null,
        currency varchar(3) not null,
        customer_id uuid not null,
        ends_on date not null,
        institution_share_percent numeric(5,2) not null,
        sharia_approval_ref varchar(100) not null,
        starts_on date not null,
        status varchar(20) not null check ((status in ('PROPOSED','ACTIVE','CLOSED','REJECTED'))),
        tenant_id uuid not null,
        venture varchar(500) not null,
        primary key (id),
        constraint uk_mudarabah_no unique (tenant_id, contract_no)
    );

create table mudarabah_declarations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        contract_id uuid not null,
        evidence_file_id uuid,
        expenses numeric(19,2) not null,
        institution_share numeric(19,2) not null,
        journal_id uuid,
        negligence boolean not null,
        note varchar(500),
        period varchar(10) not null,
        result numeric(19,2) not null,
        revenue numeric(19,2) not null,
        status varchar(20) not null check ((status in ('DECLARED','VERIFIED','SETTLED','REJECTED'))),
        tenant_id uuid not null,
        verified_by uuid,
        primary key (id),
        constraint uk_mudarabah_period unique (contract_id, period)
    );

alter table murabaha_contracts add column if not exists contract_type varchar(20) check ((contract_type in ('MURABAHA','QARD_HASAN','IJARA','MUSHARAKAH','MUDARABAH')));

alter table murabaha_contracts add column if not exists ownership_transferred_on date;

create table support_faq_articles (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        active boolean not null,
        answer varchar(3000) not null,
        keywords varchar(500),
        language varchar(5) not null,
        question varchar(300) not null,
        tenant_id uuid not null,
        times_helpful bigint not null,
        times_shown bigint not null,
        primary key (id)
    );

create index ix_failed_event_status on failed_events (status, created_at);

create index ix_faq_tenant on support_faq_articles (tenant_id, language, active);

