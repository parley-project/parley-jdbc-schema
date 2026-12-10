-- A small schema for the tests.

-- block: sample_parent
-- create-if-missing: SELECT id, name FROM sample_parent WHERE 1 = 0
CREATE TABLE sample_parent (
	id INTEGER NOT NULL,
	name VARCHAR(10) NOT NULL,
	CONSTRAINT sample_parent_pk PRIMARY KEY (id)
);
CREATE INDEX sample_parent_name_idx ON sample_parent (name);

-- block: sample_child
-- create-if-missing: SELECT id, parent_id FROM sample_child WHERE 1 = 0
CREATE TABLE sample_child (
	id INTEGER NOT NULL,
	parent_id INTEGER NOT NULL,
	CONSTRAINT sample_child_pk PRIMARY KEY (id),
	CONSTRAINT sample_child_parent_fk FOREIGN KEY (parent_id) REFERENCES sample_parent (id)
);

-- block: sample_seed
-- run-if-empty: SELECT id FROM sample_parent WHERE id = 1
INSERT INTO sample_parent (id, name) VALUES (1, 'first');
