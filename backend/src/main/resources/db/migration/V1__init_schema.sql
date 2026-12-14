CREATE TABLE users (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name VARCHAR(120) NOT NULL,
    email VARCHAR(180) UNIQUE NOT NULL,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(30) NOT NULL DEFAULT 'DEVELOPER',
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE applications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    owner_id UUID NOT NULL REFERENCES users(id) ON DELETE RESTRICT,
    name VARCHAR(100) NOT NULL,
    slug VARCHAR(60) UNIQUE NOT NULL CHECK (slug ~ '^[a-z0-9-]+$'),
    repo_owner VARCHAR(100) NOT NULL,
    repo_name VARCHAR(100) NOT NULL,
    branch VARCHAR(80) NOT NULL DEFAULT 'main',
    workflow_file VARCHAR(100) NOT NULL DEFAULT 'deploy.yml',
    internal_port INTEGER NOT NULL CHECK (internal_port BETWEEN 1 AND 65535),
    external_port INTEGER UNIQUE NOT NULL CHECK (external_port BETWEEN 4000 AND 4020),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW()
);

CREATE TABLE env_variables (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    application_id UUID NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    key VARCHAR(255) NOT NULL,
    encrypted_value TEXT NOT NULL,
    iv VARCHAR(64) NOT NULL,
    auth_tag VARCHAR(64) NOT NULL,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    CONSTRAINT uq_env_app_key UNIQUE (application_id, key)
);

CREATE TABLE deployments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    deploy_number BIGINT GENERATED ALWAYS AS IDENTITY,
    application_id UUID NOT NULL REFERENCES applications(id) ON DELETE CASCADE,
    triggered_by UUID REFERENCES users(id) ON DELETE SET NULL,
    github_run_id BIGINT NULL,
    git_ref VARCHAR(100) NOT NULL,
    image_tag VARCHAR(255) NULL,
    status VARCHAR(30) NOT NULL DEFAULT 'QUEUED'
           CHECK (status IN ('QUEUED', 'BUILDING', 'PUBLISHING', 'ONLINE', 'COMPLETED', 'ERROR')),
    is_rollback BOOLEAN NOT NULL DEFAULT FALSE,
    error_message TEXT NULL,
    started_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT NOW(),
    finished_at TIMESTAMP WITH TIME ZONE NULL
);

CREATE INDEX idx_applications_owner_id ON applications(owner_id);
CREATE INDEX idx_deployments_app_id_started_at ON deployments(application_id, started_at DESC);
CREATE UNIQUE INDEX uq_one_online_per_app ON deployments(application_id) WHERE status = 'ONLINE';