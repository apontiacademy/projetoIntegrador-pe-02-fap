-- Preserve as concessões existentes e restrinja as novas às branches aprovadas por equipe.
alter table team_repo add column branches text[] not null default '{}';
update team_repo tr set branches = r.branches from approved_repo r where r.id=tr.repo_id;
