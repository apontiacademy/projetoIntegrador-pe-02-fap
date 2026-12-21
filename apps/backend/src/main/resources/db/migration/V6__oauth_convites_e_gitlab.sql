alter table app_user alter column password_hash drop not null;

alter table github_flow add column provider text not null default 'github';
alter table github_flow add column invitation_hash text;

create table gitlab_account (
    user_id text primary key references app_user(id),
    gitlab_id text not null unique,
    login text not null
);
