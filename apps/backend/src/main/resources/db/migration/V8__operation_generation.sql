CREATE SEQUENCE operation_generation_seq AS bigint;
ALTER TABLE operation ADD COLUMN generation bigint;

WITH ordered AS (
    SELECT id, row_number() OVER (ORDER BY created_at, id) AS generation FROM operation
)
UPDATE operation SET generation = ordered.generation FROM ordered WHERE operation.id = ordered.id;

SELECT setval('operation_generation_seq', coalesce(max(generation), 0) + 1, false) FROM operation;
ALTER TABLE operation ALTER COLUMN generation SET DEFAULT nextval('operation_generation_seq');
ALTER TABLE operation ALTER COLUMN generation SET NOT NULL;
ALTER SEQUENCE operation_generation_seq OWNED BY operation.generation;
