-- A move marking is a named role, not a boolean: a move to play from memory, or a move to answer.
CREATE TYPE move_marking AS ENUM ('to_remember', 'to_counter');

ALTER TABLE user_edge
  ALTER COLUMN is_good TYPE move_marking
  USING (CASE WHEN is_good THEN 'to_remember' WHEN NOT is_good THEN 'to_counter' END)::move_marking;
ALTER TABLE user_edge RENAME COLUMN is_good TO marking;

ALTER TABLE repertoire_edge
  ALTER COLUMN is_good TYPE move_marking
  USING (CASE WHEN is_good THEN 'to_remember' WHEN NOT is_good THEN 'to_counter' END)::move_marking;
ALTER TABLE repertoire_edge RENAME COLUMN is_good TO marking;

-- NULL stays NULL: a tag without a marking records membership only.
ALTER TABLE user_edge_repertoire_tag
  ALTER COLUMN is_good TYPE move_marking
  USING (CASE WHEN is_good THEN 'to_remember' WHEN NOT is_good THEN 'to_counter' END)::move_marking;
ALTER TABLE user_edge_repertoire_tag RENAME COLUMN is_good TO marking;
