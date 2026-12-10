# parley-jdbc-schema

Creates the tables of a database from a DDL script, or checks that they are there. It uses plain JDBC
and nothing else (not even other Parley modules), so it can be used as it is or copied into another
project: the whole thing is five classes in `us.bringardner.parley.jdbc.schema`.

## A script

A script is a list of named blocks, read from the class path (never the file system):

```
-- block: iam_status
-- create-if-missing: SELECT id, name FROM iam_status WHERE 1 = 0
CREATE TABLE iam_status (
	id INTEGER NOT NULL,
	name VARCHAR(64) NOT NULL,
	CONSTRAINT iam_status_pk PRIMARY KEY (id)
);

-- block: iam_status_active
-- run-if-empty: SELECT id FROM iam_status WHERE name = 'active'
INSERT INTO iam_status (id, name) VALUES (1, 'active');
```

* A block starts with `-- block: name` (lowercase letters, digits, underscores).
* `-- create-if-missing: query` runs the block when the query fails (the table or view is not there).
  Write it as a `SELECT ... WHERE 1 = 0`.
* `-- run-if-empty: query` runs the block when the query returns no row (a row of seed data is missing).
* A block holds one or more statements, each ended by a semicolon at the end of a line. A statement
  must not contain a semicolon inside a string.
* Other lines starting with `--` are comments.

Blocks run in file order, and each is run again only if its probe says it is needed. A run that stopped
halfway is finished by the next run, which matters on MySQL, MariaDB and Oracle where each DDL
statement commits at once.

## One script for every database

`generic.ddl` is for every database. A file named for a database product (`postgresql.ddl`,
`mysql.ddl`, `mariadb.ddl`, `hsqldb.ddl`, `sqlserver.ddl`, ...) in the same package replaces the
generic blocks of the same name, and nothing else. A block that matches no generic block is an
error. Adding a database is adding one small file, with no code change.
`SchemaInstaller.productKey(DatabaseMetaData)` names the product.

Keep the generic script to what every database accepts: no `CREATE TABLE IF NOT EXISTS`, no boolean
columns, no auto-increment, no reserved words, `VARCHAR`/`INTEGER`/`TIMESTAMP` only.

## Use

```java
try (Connection con = dataSource.getConnection()) {
    SchemaInstaller installer = SchemaInstaller.forDatabase(con, MyClass.class); // generic.ddl next to MyClass
    InstallReport report = installer.install(con, upgradeSchema); // true: create what is missing
    // log report.getRan() ...
}
```

With `upgrade` false it only checks, and throws `SchemaMissingException` naming the blocks that have not
run. The installer runs the connection in auto-commit mode while it works (a failed probe would abort a
PostgreSQL transaction) and puts it back; give it a connection with no transaction open. It does no
logging: the caller logs the report.

## Tests

`mvn test` runs on HSQLDB. To run on another empty database, put its driver on the class path and set
`-Dparley.jdbc.schema.test.url=...` (and `.user`, `.password`). Run on HSQLDB, PostgreSQL 16 and MySQL 8.0.
