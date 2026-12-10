-- What HSQLDB does differently in the tests: a longer name.

-- block: sample_parent
-- create-if-missing: SELECT id, name FROM sample_parent WHERE 1 = 0
CREATE TABLE sample_parent (
	id INTEGER NOT NULL,
	name VARCHAR(40) NOT NULL,
	CONSTRAINT sample_parent_pk PRIMARY KEY (id)
);
CREATE INDEX sample_parent_name_idx ON sample_parent (name);
