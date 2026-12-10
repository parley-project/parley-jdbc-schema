package us.bringardner.parley.jdbc.schema;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Creates the tables of a database from a {@link DdlScript}, or checks that they are there.
 * <p>
 * It can be run again at any time. Each block is run only when its probe says it is needed, so a run
 * that stopped halfway (MySQL, MariaDB and Oracle commit each DDL statement at once) is finished by
 * the next run, and a complete schema is left alone. It uses nothing but plain JDBC and no
 * vendor-specific SQL: what a database does differently goes in a script for that database product.
 */
public final class SchemaInstaller {

	private final DdlScript script;

	/** @param script what to install */
	public SchemaInstaller(DdlScript script) {
		this.script = script;
	}

	/**
	 * An installer for the database a connection is to, using the scripts next to a class.
	 * @param con a connection to the database
	 * @param anchor the class whose package holds <code>generic.ddl</code> and the scripts of products
	 * @return the installer
	 * @throws SQLException if the database can't be asked what it is
	 * @throws IOException if a script can't be read
	 */
	public static SchemaInstaller forDatabase(Connection con, Class<?> anchor) throws SQLException, IOException {
		return new SchemaInstaller(DdlScript.load(anchor, productKey(con.getMetaData())));
	}

	/** @return the script this installer runs */
	public DdlScript getScript() {
		return script;
	}

	/**
	 * A short lowercase name for a database product, which names its script (<code>postgresql.ddl</code>).
	 * @param md the database
	 * @return postgresql, mysql, mariadb, hsqldb, h2, derby, oracle, sqlserver, sqlite, or the product's
	 * name in lowercase letters and digits
	 * @throws SQLException if the database can't be asked
	 */
	public static String productKey(DatabaseMetaData md) throws SQLException {
		String product = String.valueOf(md.getDatabaseProductName()).toLowerCase(Locale.ROOT);
		String version = String.valueOf(md.getDatabaseProductVersion()).toLowerCase(Locale.ROOT);
		if (product.contains("postgres")) {
			return "postgresql";
		}
		// the MySQL driver reports a MariaDB server as MySQL; its version string says what it is
		if (product.contains("mariadb") || version.contains("mariadb")) {
			return "mariadb";
		}
		if (product.contains("mysql")) {
			return "mysql";
		}
		if (product.contains("hsql")) {
			return "hsqldb";
		}
		if (product.contains("microsoft") && product.contains("sql")) {
			return "sqlserver";
		}
		if (product.contains("oracle")) {
			return "oracle";
		}
		if (product.contains("derby")) {
			return "derby";
		}
		if (product.equals("h2")) {
			return "h2";
		}
		if (product.contains("sqlite")) {
			return "sqlite";
		}
		return product.replaceAll("[^a-z0-9]", "");
	}

	/**
	 * Check that every block has been run, without changing anything.
	 * @param con a connection
	 * @throws SchemaMissingException if a block has not run
	 * @throws SQLException if the database refuses
	 */
	public void verify(Connection con) throws SQLException {
		install(con, false);
	}

	/**
	 * Run the blocks that have not run, in order.
	 * <p>
	 * The connection runs in auto-commit mode while this works (a failed probe would otherwise make
	 * PostgreSQL abort the transaction) and is set back afterwards; call it with no transaction open.
	 * @param con a connection
	 * @param upgrade true to run what is missing, false to only check (see {@link #verify})
	 * @return what was done
	 * @throws SchemaMissingException if upgrade is false and a block has not run
	 * @throws SQLException if the database refuses; the message names the block
	 */
	public InstallReport install(Connection con, boolean upgrade) throws SQLException {
		InstallReport report = new InstallReport();
		List<String> missing = new ArrayList<>();
		boolean auto = con.getAutoCommit();
		if (!auto) {
			con.setAutoCommit(true);
		}
		try {
			for (DdlBlock b : script.getBlocks()) {
				boolean needed;
				if (b.getMode() == DdlBlock.Mode.CREATE_IF_MISSING) {
					needed = !exists(con, b.getProbe());
				} else {
					needed = upgrade ? !hasRow(con, b.getProbe()) : !hasRowOrFails(con, b.getProbe());
				}
				if (!needed) {
					report.skipped(b.getName());
				} else if (!upgrade) {
					missing.add(b.getName());
				} else {
					run(con, b);
					report.ran(b.getName());
				}
			}
		} finally {
			if (!auto) {
				con.setAutoCommit(false);
			}
		}
		if (!missing.isEmpty()) {
			throw new SchemaMissingException(missing);
		}
		return report;
	}

	private static void run(Connection con, DdlBlock b) throws SQLException {
		for (String sql : b.getStatements()) {
			try (Statement st = con.createStatement()) {
				st.execute(sql);
			} catch (SQLException e) {
				String first = sql.split("\n", 2)[0];
				throw new SQLException("Schema block " + b.getName() + " failed at \"" + first + "\": " + e.getMessage(),
						e.getSQLState(), e.getErrorCode(), e);
			}
		}
		if (b.getMode() == DdlBlock.Mode.CREATE_IF_MISSING && !exists(con, b.getProbe())) {
			throw new SQLException("Schema block " + b.getName() + " ran but its probe still fails: " + b.getProbe());
		}
	}

	/** Whether a probe query runs. A lost connection is an error, not a missing table. */
	private static boolean exists(Connection con, String probe) throws SQLException {
		try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(probe)) {
			return true;
		} catch (SQLException e) {
			String state = e.getSQLState();
			if (state != null && state.startsWith("08")) {
				throw e;
			}
			return false;
		}
	}

	private static boolean hasRow(Connection con, String probe) throws SQLException {
		try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(probe)) {
			return rs.next();
		}
	}

	/** For a check that changes nothing: a seed probe on a table that is not there counts as no row. */
	private static boolean hasRowOrFails(Connection con, String probe) throws SQLException {
		try {
			return hasRow(con, probe);
		} catch (SQLException e) {
			String state = e.getSQLState();
			if (state != null && state.startsWith("08")) {
				throw e;
			}
			return false;
		}
	}
}
