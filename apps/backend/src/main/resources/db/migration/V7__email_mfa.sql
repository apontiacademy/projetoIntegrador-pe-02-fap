alter table app_user add column email_verified boolean not null default false;
alter table challenge
    add column email_code_hash text,
    add column email_sent_at timestamptz,
    add column email_code_expires_at timestamptz;
