CREATE TYPE team_role AS ENUM ('DEVELOPER', 'VIEWER');

CREATE TYPE operation_type AS ENUM ('DEPLOY', 'ROLLBACK', 'DELETE');

CREATE TYPE operation_status AS ENUM ('QUEUED', 'RUNNING', 'RECONCILING', 'SUCCEEDED', 'FAILED');

CREATE TABLE app_user (
    id TEXT NOT NULL,
    email TEXT NOT NULL,
    password_hash TEXT NOT NULL,
    admin BOOLEAN NOT NULL DEFAULT false,
    active BOOLEAN NOT NULL DEFAULT true,
    auth_version INTEGER NOT NULL DEFAULT 0,
    mfa_secret TEXT,
    mfa_step BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT user_pkey PRIMARY KEY (id)
);

CREATE TABLE session (
    hash TEXT NOT NULL,
    user_id TEXT NOT NULL,
    expires_at TIMESTAMPTZ(3) NOT NULL,
    seen_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    mfa BOOLEAN NOT NULL DEFAULT false,

    CONSTRAINT session_pkey PRIMARY KEY (hash)
);

CREATE TABLE challenge (
    hash TEXT NOT NULL,
    user_id TEXT NOT NULL,
    pending_seed TEXT,
    expires_at TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT challenge_pkey PRIMARY KEY (hash)
);

CREATE TABLE recovery_code (
    hash TEXT NOT NULL,
    user_id TEXT NOT NULL,

    CONSTRAINT recovery_code_pkey PRIMARY KEY (hash)
);

CREATE TABLE password_reset (
    hash TEXT NOT NULL,
    user_id TEXT NOT NULL,
    expires_at TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT password_reset_pkey PRIMARY KEY (hash)
);

CREATE TABLE rate_bucket (
    key TEXT NOT NULL,
    count INTEGER NOT NULL,
    expires_at TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT rate_bucket_pkey PRIMARY KEY (key)
);

CREATE TABLE invitation (
    id TEXT NOT NULL,
    hash TEXT NOT NULL,
    email TEXT NOT NULL,
    team_id TEXT NOT NULL,
    role team_role NOT NULL,
    expires_at TIMESTAMPTZ(3) NOT NULL,
    consumed_at TIMESTAMPTZ(3),
    revoked_at TIMESTAMPTZ(3),
    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT invitation_pkey PRIMARY KEY (id)
);

CREATE TABLE team (
    id TEXT NOT NULL,
    name TEXT NOT NULL,

    CONSTRAINT team_pkey PRIMARY KEY (id)
);

CREATE TABLE membership (
    team_id TEXT NOT NULL,
    user_id TEXT NOT NULL,
    role team_role NOT NULL,
    leader BOOLEAN NOT NULL DEFAULT false,
    capabilities TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],
    delegation TEXT[] NOT NULL DEFAULT ARRAY[]::TEXT[],

    CONSTRAINT membership_pkey PRIMARY KEY (team_id,user_id)
);

CREATE TABLE approved_repo (
    id INTEGER NOT NULL,
    installation_id TEXT NOT NULL,
    full_name TEXT NOT NULL,
    workflow_file TEXT NOT NULL,
    branches TEXT[] NOT NULL,
    image TEXT NOT NULL,

    CONSTRAINT approved_repo_pkey PRIMARY KEY (id)
);

CREATE TABLE team_repo (
    team_id TEXT NOT NULL,
    repo_id INTEGER NOT NULL,

    CONSTRAINT team_repo_pkey PRIMARY KEY (team_id,repo_id)
);

CREATE TABLE project (
    id TEXT NOT NULL,
    team_id TEXT NOT NULL,
    repository_id INTEGER NOT NULL,
    name TEXT NOT NULL,
    branch TEXT NOT NULL,
    workflow_file TEXT NOT NULL,
    internal_port INTEGER NOT NULL,
    external_port INTEGER,
    health_path TEXT NOT NULL,
    config_revision INTEGER NOT NULL DEFAULT 1,
    deleted_at TIMESTAMPTZ(3),
    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT project_pkey PRIMARY KEY (id)
);

CREATE TABLE env_variable (
    project_id TEXT NOT NULL,
    key TEXT NOT NULL,
    ciphertext TEXT NOT NULL,
    revision INTEGER NOT NULL,
    updated_at TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT env_variable_pkey PRIMARY KEY (project_id,key)
);

CREATE TABLE operation (
    id TEXT NOT NULL,
    project_id TEXT NOT NULL,
    actor_id TEXT NOT NULL,
    type operation_type NOT NULL,
    status operation_status NOT NULL DEFAULT 'QUEUED',
    source_id TEXT,
    config JSONB NOT NULL,
    sha TEXT,
    digest TEXT,
    tag TEXT,
    active BOOLEAN NOT NULL DEFAULT false,
    error_code TEXT,
    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ(3) NOT NULL,

    CONSTRAINT operation_pkey PRIMARY KEY (id)
);

CREATE TABLE job (
    operation_id TEXT NOT NULL,
    available_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,
    lease_until TIMESTAMPTZ(3),
    worker_id TEXT,
    attempts INTEGER NOT NULL DEFAULT 0,

    CONSTRAINT job_pkey PRIMARY KEY (operation_id)
);

CREATE TABLE idempotency (
    actor_id TEXT NOT NULL,
    scope TEXT NOT NULL,
    key TEXT NOT NULL,
    fingerprint TEXT NOT NULL,
    resource_id TEXT NOT NULL,

    CONSTRAINT idempotency_pkey PRIMARY KEY (actor_id,scope,key)
);

CREATE TABLE audit_event (
    id TEXT NOT NULL,
    actor_id TEXT,
    team_id TEXT,
    target_id TEXT,
    action TEXT NOT NULL,
    result TEXT NOT NULL,
    request_id TEXT NOT NULL,
    created_at TIMESTAMPTZ(3) NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT audit_event_pkey PRIMARY KEY (id)
);

CREATE TABLE installation (
    id TEXT NOT NULL,

    CONSTRAINT installation_pkey PRIMARY KEY (id)
);

CREATE UNIQUE INDEX user_email_key ON app_user(email);

CREATE INDEX session_user_id_idx ON session(user_id);

CREATE INDEX session_expires_at_idx ON session(expires_at);

CREATE INDEX challenge_user_id_idx ON challenge(user_id);

CREATE INDEX recovery_code_user_id_idx ON recovery_code(user_id);

CREATE INDEX password_reset_user_id_idx ON password_reset(user_id);

CREATE INDEX rate_bucket_expires_at_idx ON rate_bucket(expires_at);

CREATE UNIQUE INDEX invitation_hash_key ON invitation(hash);

CREATE UNIQUE INDEX team_name_key ON team(name);

CREATE INDEX membership_user_id_idx ON membership(user_id);

CREATE UNIQUE INDEX project_external_port_key ON project(external_port);

CREATE INDEX project_team_id_id_idx ON project(team_id, id);

CREATE UNIQUE INDEX operation_project_id_id_key ON operation(project_id, id);

CREATE INDEX job_available_at_idx ON job(available_at);

CREATE INDEX audit_event_team_id_id_idx ON audit_event(team_id, id);

ALTER TABLE session ADD CONSTRAINT session_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE challenge ADD CONSTRAINT challenge_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE recovery_code ADD CONSTRAINT recovery_code_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE password_reset ADD CONSTRAINT password_reset_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE CASCADE ON UPDATE CASCADE;

ALTER TABLE invitation ADD CONSTRAINT invitation_team_id_fkey FOREIGN KEY (team_id) REFERENCES team(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE membership ADD CONSTRAINT membership_team_id_fkey FOREIGN KEY (team_id) REFERENCES team(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE membership ADD CONSTRAINT membership_user_id_fkey FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE team_repo ADD CONSTRAINT team_repo_team_id_fkey FOREIGN KEY (team_id) REFERENCES team(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE team_repo ADD CONSTRAINT team_repo_repo_id_fkey FOREIGN KEY (repo_id) REFERENCES approved_repo(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE project ADD CONSTRAINT project_team_id_fkey FOREIGN KEY (team_id) REFERENCES team(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE project ADD CONSTRAINT project_repository_id_fkey FOREIGN KEY (repository_id) REFERENCES approved_repo(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE env_variable ADD CONSTRAINT env_variable_project_id_fkey FOREIGN KEY (project_id) REFERENCES project(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE operation ADD CONSTRAINT operation_project_id_fkey FOREIGN KEY (project_id) REFERENCES project(id) ON DELETE RESTRICT ON UPDATE CASCADE;

ALTER TABLE job ADD CONSTRAINT job_operation_id_fkey FOREIGN KEY (operation_id) REFERENCES operation(id) ON DELETE RESTRICT ON UPDATE CASCADE;

-- Restrições de integridade do domínio.
ALTER TABLE membership ADD CONSTRAINT leader_requires_developer CHECK (NOT leader OR role = 'DEVELOPER');
ALTER TABLE project ADD CONSTRAINT external_port_range CHECK (external_port BETWEEN 4000 AND 4020);
ALTER TABLE operation ADD CONSTRAINT operation_source_same_project
  FOREIGN KEY (project_id, source_id) REFERENCES operation (project_id, id);
ALTER TABLE operation ADD CONSTRAINT active_deployment_succeeded
  CHECK (NOT active OR (status = 'SUCCEEDED' AND type <> 'DELETE' AND digest IS NOT NULL));
CREATE UNIQUE INDEX operation_one_pending ON operation (project_id)
  WHERE status IN ('QUEUED', 'RUNNING', 'RECONCILING');
CREATE UNIQUE INDEX operation_one_active ON operation (project_id) WHERE active;

CREATE FUNCTION reject_audit_change() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
  RAISE EXCEPTION 'AuditEvent is append-only';
END;
$$;
CREATE TRIGGER audit_event_append_only BEFORE UPDATE OR DELETE ON audit_event
  FOR EACH ROW EXECUTE FUNCTION reject_audit_change();
