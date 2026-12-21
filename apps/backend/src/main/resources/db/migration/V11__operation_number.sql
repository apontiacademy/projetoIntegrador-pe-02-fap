alter table operation add column operation_number bigint;

with numbered as (
    select id, row_number() over (partition by project_id, type order by created_at, id) as number
    from operation
)
update operation
set operation_number = numbered.number
from numbered
where operation.id = numbered.id;

alter table operation alter column operation_number set not null;
alter table operation add constraint operation_project_type_number_key
    unique (project_id, type, operation_number);
