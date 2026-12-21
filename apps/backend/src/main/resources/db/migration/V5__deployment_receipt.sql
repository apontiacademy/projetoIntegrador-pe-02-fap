-- A resposta do executor também deve corresponder ao artefato depois de um reinício.
alter table operation add column expected_digest text, add column expected_tag text;
