create table github_account (
  user_id text primary key references app_user(id),
  github_id bigint not null unique,
  login text not null,
  credential text
);
create table github_flow (
  state_hash text primary key,
  browser_hash text not null,
  verifier text not null,
  user_id text references app_user(id),
  purpose text not null,
  expires_at timestamptz not null default now() + interval '5 minutes'
);
create table repository_request (
  id text primary key,
  user_id text not null references app_user(id),
  team_id text not null references team(id),
  repo_id integer not null,
  full_name text not null,
  branch text not null,
  workflow_file text not null,
  created_at timestamptz not null default now(),
  unique(team_id,repo_id,user_id,branch,workflow_file)
);
alter table operation add column run_id bigint, add column run_attempt int,
  add column expected_sha text, add column workflow_id bigint, add column phase text,
  add column health_url text, add column container_id text;
