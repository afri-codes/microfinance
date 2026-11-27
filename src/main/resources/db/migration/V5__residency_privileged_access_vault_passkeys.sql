-- Wave 1 controls: data residency (BP-47); privileged access, tokenisation vault and passkeys (BP-52).
-- New enum value MfaMethod.PASSKEY: EnumCheckConstraints widens the CHECK constraint at start-up.

create table passkey_challenges (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        challenge varchar(100) not null,
        expires_at timestamp(6) not null,
        purpose varchar(20) not null,
        user_id uuid not null,
        primary key (id)
    );

create table privacy_region_moves (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_by uuid,
        completed_at timestamp(6),
        destruction_certificate varchar(500),
        from_region varchar(20) not null,
        reason varchar(500) not null,
        source_checksum varchar(128),
        status varchar(30) not null check ((status in ('REQUESTED','APPROVED','FROZEN','COPIED','VERIFIED','SWITCHED','OLD_COPIES_DESTROYED','REJECTED'))),
        steps text,
        target_checksum varchar(128),
        tenant_id uuid not null,
        to_region varchar(20) not null,
        primary key (id)
    );

create table privacy_residency_attestations (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        evidence varchar(2000) not null,
        quarter varchar(7) not null,
        region varchar(20) not null,
        tenant_id uuid not null,
        primary key (id),
        constraint uk_residency_attestation unique (tenant_id, quarter)
    );

create table privileged_access_grants (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        approved_by uuid,
        break_glass boolean not null,
        ends_at timestamp(6),
        minutes integer not null,
        reason varchar(500) not null,
        review_note varchar(500),
        reviewed_by uuid,
        role_added boolean not null,
        role_id uuid not null,
        role_name varchar(100),
        starts_at timestamp(6),
        status varchar(20) not null check ((status in ('REQUESTED','ACTIVE','EXPIRED','REVOKED','REJECTED'))),
        tenant_id uuid,
        ticket varchar(100),
        user_id uuid not null,
        primary key (id)
    );

create table staff_passkeys (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        credential_data text not null,
        credential_id varchar(400) not null,
        last_used_at timestamp(6),
        name varchar(100),
        sign_count bigint not null,
        user_id uuid not null,
        primary key (id),
        constraint uk_passkey_credential unique (credential_id)
    );

create table token_vault (
        id uuid DEFAULT gen_random_uuid() not null,
        created_at timestamp(6),
        created_by uuid,
        deleted_at timestamp(6),
        updated_at timestamp(6),
        updated_by uuid,
        kind varchar(20) not null check ((kind in ('PAN','NATIONAL_ID','ACCOUNT_NO'))),
        last_four varchar(4),
        tenant_id uuid not null,
        token varchar(40) not null,
        value_enc varchar(400) not null,
        value_index varchar(100) not null,
        primary key (id),
        constraint uk_vault_token unique (token),
        constraint uk_vault_value unique (tenant_id, kind, value_index)
    );

create index ix_passkey_challenge on passkey_challenges (user_id, purpose);

create index ix_region_move_tenant on privacy_region_moves (tenant_id, status);

create index ix_priv_grant_status on privileged_access_grants (status, ends_at);

create index ix_passkey_user on staff_passkeys (user_id);

