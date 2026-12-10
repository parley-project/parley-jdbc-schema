package us.bringardner.parley.jdbc.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SchemaInstallerTest {

	/** A database nobody else uses, thrown away when its last connection closes. */
	private static Connection open() throws SQLException {
		return DriverManager.getConnection("jdbc:hsqldb:mem:t" + UUID.randomUUID().toString().replace("-", ""), "SA", "");
	}

	private static void update(Connection con, String sql) throws SQLException {
		try (Statement st = con.createStatement()) {
			st.executeUpdate(sql);
		}
	}

	private static int count(Connection con, String sql) throws SQLException {
		try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery(sql)) {
			rs.next();
			return rs.getInt(1);
		}
	}

	@Test
	void installsEverythingThenLeavesItAlone() throws SQLException, IOException {
		try (Connection con = open()) {
			SchemaInstaller installer = SchemaInstaller.forDatabase(con, SchemaInstallerTest.class);
			InstallReport first = installer.install(con, true);
			assertEquals(Arrays.asList("sample_parent", "sample_child", "sample_seed"), first.getRan());
			assertTrue(first.isChanged());
			assertEquals(1, count(con, "SELECT COUNT(*) FROM sample_parent"));

			InstallReport second = installer.install(con, true);
			assertFalse(second.isChanged());
			assertEquals(3, second.getSkipped().size());
			assertEquals(1, count(con, "SELECT COUNT(*) FROM sample_parent"));
			installer.verify(con);
		}
	}

	@Test
	void theProductsScriptReplacesTheBlockItNames() throws SQLException, IOException {
		try (Connection con = open()) {
			SchemaInstaller.forDatabase(con, SchemaInstallerTest.class).install(con, true);
			// the generic script allows 10 characters, the HSQLDB script 40
			update(con, "INSERT INTO sample_parent (id, name) VALUES (2, 'a name that is longer than ten')");
		}
	}

	@Test
	void finishesAnInstallThatStoppedHalfway() throws SQLException, IOException {
		try (Connection con = open()) {
			SchemaInstaller installer = SchemaInstaller.forDatabase(con, SchemaInstallerTest.class);
			installer.install(con, true);
			update(con, "DROP TABLE sample_child");
			update(con, "DELETE FROM sample_parent");
			InstallReport report = installer.install(con, true);
			assertEquals(Arrays.asList("sample_child", "sample_seed"), report.getRan());
			assertEquals(1, count(con, "SELECT COUNT(*) FROM sample_parent"));
		}
	}

	@Test
	void checkingChangesNothingAndNamesWhatIsMissing() throws SQLException, IOException {
		try (Connection con = open()) {
			SchemaInstaller installer = SchemaInstaller.forDatabase(con, SchemaInstallerTest.class);
			SchemaMissingException e = assertThrows(SchemaMissingException.class, () -> installer.verify(con));
			assertEquals(Arrays.asList("sample_parent", "sample_child", "sample_seed"), e.getMissing());
			// still nothing there
			assertThrows(SQLException.class, () -> count(con, "SELECT COUNT(*) FROM sample_parent"));

			installer.install(con, true);
			update(con, "DELETE FROM sample_parent");
			assertEquals(Arrays.asList("sample_seed"), assertThrows(SchemaMissingException.class, () -> installer.verify(con)).getMissing());
			assertEquals(0, count(con, "SELECT COUNT(*) FROM sample_parent"));
		}
	}

	@Test
	void aFailingStatementNamesItsBlock() throws SQLException, IOException {
		DdlScript bad = DdlScript.parse(new java.io.StringReader(
				"-- block: broken\n-- create-if-missing: SELECT a FROM broken WHERE 1 = 0\nCREATE TABLE broken (a NOTATYPE);\n"), "bad");
		try (Connection con = open()) {
			SQLException e = assertThrows(SQLException.class, () -> new SchemaInstaller(bad).install(con, true));
			assertTrue(e.getMessage().contains("broken"), e.getMessage());
		}
	}

	@Test
	void aBlockWhoseProbeStillFailsIsAnError() throws SQLException, IOException {
		DdlScript bad = DdlScript.parse(new java.io.StringReader(
				"-- block: wrong\n-- create-if-missing: SELECT a FROM not_the_table WHERE 1 = 0\nCREATE TABLE the_table (a INTEGER);\n"), "bad");
		try (Connection con = open()) {
			SQLException e = assertThrows(SQLException.class, () -> new SchemaInstaller(bad).install(con, true));
			assertTrue(e.getMessage().contains("probe still fails"), e.getMessage());
		}
	}

	@Test
	void putsTheConnectionBackTheWayItWas() throws SQLException, IOException {
		try (Connection con = open()) {
			con.setAutoCommit(false);
			SchemaInstaller.forDatabase(con, SchemaInstallerTest.class).install(con, true);
			assertFalse(con.getAutoCommit());
			con.setAutoCommit(true);
			SchemaInstaller.forDatabase(con, SchemaInstallerTest.class).install(con, true);
			assertTrue(con.getAutoCommit());
		}
	}

	private static DatabaseMetaData product(String name, String version) {
		return (DatabaseMetaData) Proxy.newProxyInstance(SchemaInstallerTest.class.getClassLoader(),
				new Class<?>[] { DatabaseMetaData.class }, (proxy, method, args) -> {
					if (method.getName().equals("getDatabaseProductName")) {
						return name;
					}
					if (method.getName().equals("getDatabaseProductVersion")) {
						return version;
					}
					throw new UnsupportedOperationException(method.getName());
				});
	}

	@Test
	void namesTheProducts() throws SQLException {
		assertEquals("postgresql", SchemaInstaller.productKey(product("PostgreSQL", "16.2")));
		assertEquals("mysql", SchemaInstaller.productKey(product("MySQL", "8.0.46")));
		assertEquals("mariadb", SchemaInstaller.productKey(product("MariaDB", "10.11.6-MariaDB")));
		assertEquals("mariadb", SchemaInstaller.productKey(product("MySQL", "5.5.5-10.11.6-MariaDB-log")));
		assertEquals("hsqldb", SchemaInstaller.productKey(product("HSQL Database Engine", "2.7.3")));
		assertEquals("sqlserver", SchemaInstaller.productKey(product("Microsoft SQL Server", "16.0")));
		assertEquals("oracle", SchemaInstaller.productKey(product("Oracle", "19c")));
		assertEquals("h2", SchemaInstaller.productKey(product("H2", "2.2")));
		assertEquals("somedb2", SchemaInstaller.productKey(product("Some DB-2", "1")));
	}

	/**
	 * Any other database: -Dparley.jdbc.schema.test.url=... (and .user, .password) with the driver on
	 * the class path. The database must be empty and is left with the sample tables.
	 */
	@Test
	void installsOnADatabaseNamedBySystemProperties() throws SQLException, IOException {
		String url = System.getProperty("parley.jdbc.schema.test.url");
		assumeTrue(url != null, "no parley.jdbc.schema.test.url");
		try (Connection con = DriverManager.getConnection(url, System.getProperty("parley.jdbc.schema.test.user", ""),
				System.getProperty("parley.jdbc.schema.test.password", ""))) {
			SchemaInstaller installer = SchemaInstaller.forDatabase(con, SchemaInstallerTest.class);
			installer.install(con, true);
			assertFalse(installer.install(con, true).isChanged());
			installer.verify(con);
		}
	}
}
