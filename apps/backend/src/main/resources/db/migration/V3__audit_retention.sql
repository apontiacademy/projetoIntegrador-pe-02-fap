-- A limpeza só abre a janela de retenção dentro da própria transação.
create or replace function reject_audit_change() returns trigger language plpgsql as $$
declare
  days integer := nullif(current_setting('teraploy.audit_retention_days',true),'')::integer;
begin
  if tg_op='DELETE' and days >= 30 and old.created_at < now() - days * interval '1 day'
     and not exists (select 1 from operation where id in (old.target_id,old.request_id)
       and (active or status in ('QUEUED','RUNNING','RECONCILING'))) then
    return old;
  end if;
  raise exception 'AuditEvent is append-only';
end;
$$;
create index audit_retention on audit_event(created_at);
