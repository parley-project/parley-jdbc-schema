package us.bringardner.parley.jdbc.schema;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.StringReader;

import org.junit.jupiter.api.Test;

class DdlScriptTest {

	private static DdlScript parse(String text) throws IOException {
		try (StringReader in = new StringReader(text)) {
			return DdlScript.parse(in, "test");
		}
	}

	@Test
	void readsBlocksInOrder() throws IOException {
		DdlScript s = parse(
				"-- a comment\n" +
				"-- block: one\n" +
				"-- create-if-missing: SELECT a FROM one WHERE 1 = 0\n" +
				"CREATE TABLE one (\n\ta INTEGER\n);\n" +
				"CREATE INDEX one_idx ON one (a);\n" +
				"\n" +
				"-- block: two\n" +
				"-- run-if-empty: SELECT a FROM one\n" +
				"INSERT INTO one (a) VALUES (1);\n");
		assertEquals(2, s.getBlocks().size());
		DdlBlock one = s.getBlocks().get(0);
		assertEquals("one", one.getName());
		assertEquals(DdlBlock.Mode.CREATE_IF_MISSING, one.getMode());
		assertEquals("SELECT a FROM one WHERE 1 = 0", one.getProbe());
		assertEquals(2, one.getStatements().size());
		assertEquals("CREATE TABLE one (\n\ta INTEGER\n)", one.getStatements().get(0));
		assertEquals("CREATE INDEX one_idx ON one (a)", one.getStatements().get(1));
		DdlBlock two = s.getBlocks().get(1);
		assertEquals(DdlBlock.Mode.RUN_IF_EMPTY, two.getMode());
		assertEquals("INSERT INTO one (a) VALUES (1)", two.getStatements().get(0));
		assertNotNull(s.find("two"));
		assertNull(s.find("three"));
	}

	@Test
	void refusesScriptsThatAreNotScripts() {
		String probe = "-- create-if-missing: SELECT 1\n";
		assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("")).getMessage().contains("no block"));
		assertTrue(assertThrows(IllegalArgumentException.class, () -> parse("SELECT 1;\n")).getMessage().contains("line 1"));
		assertThrows(IllegalArgumentException.class, () -> parse(probe));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: a\nSELECT 1;\n"));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: a\n" + probe));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: a\n" + probe + probe + "SELECT 1;\n"));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: a\n" + probe + "SELECT 1\n"));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: A b\n" + probe + "SELECT 1;\n"));
		assertThrows(IllegalArgumentException.class,
				() -> parse("-- block: a\n" + probe + "SELECT 1;\n-- block: a\n" + probe + "SELECT 1;\n"));
		assertThrows(IllegalArgumentException.class, () -> parse("-- block: a\n-- run-if-empty:\nSELECT 1;\n"));
	}

	@Test
	void overrideReplacesByNameAndKeepsTheOrder() throws IOException {
		DdlScript generic = parse(
				"-- block: a\n-- create-if-missing: SELECT 1\nCREATE TABLE a (x INT);\n" +
				"-- block: b\n-- create-if-missing: SELECT 2\nCREATE TABLE b (x INT);\n");
		DdlScript special = parse("-- block: b\n-- create-if-missing: SELECT 2\nCREATE TABLE b (x BIGINT);\n");
		DdlScript merged = generic.overriddenBy(special);
		assertEquals("a", merged.getBlocks().get(0).getName());
		assertEquals("CREATE TABLE a (x INT)", merged.getBlocks().get(0).getStatements().get(0));
		assertEquals("CREATE TABLE b (x BIGINT)", merged.getBlocks().get(1).getStatements().get(0));
		// the generic script is not changed
		assertEquals("CREATE TABLE b (x INT)", generic.getBlocks().get(1).getStatements().get(0));
	}

	@Test
	void overrideOfAnUnknownBlockIsAnError() throws IOException {
		DdlScript generic = parse("-- block: a\n-- create-if-missing: SELECT 1\nCREATE TABLE a (x INT);\n");
		DdlScript special = parse("-- block: typo\n-- create-if-missing: SELECT 1\nCREATE TABLE a (x INT);\n");
		assertThrows(IllegalArgumentException.class, () -> generic.overriddenBy(special));
	}

	@Test
	void loadsTheGenericScriptAndTheProductsFromTheClassPath() throws IOException {
		DdlScript generic = DdlScript.load(DdlScriptTest.class, "postgresql");
		assertEquals("CREATE TABLE sample_parent (\n\tid INTEGER NOT NULL,\n\tname VARCHAR(10) NOT NULL,\n"
				+ "\tCONSTRAINT sample_parent_pk PRIMARY KEY (id)\n)", generic.find("sample_parent").getStatements().get(0));
		DdlScript hsql = DdlScript.load(DdlScriptTest.class, "hsqldb");
		assertTrue(hsql.find("sample_parent").getStatements().get(0).contains("VARCHAR(40)"));
		assertEquals(3, hsql.getBlocks().size());
	}

	@Test
	void aMissingGenericScriptIsAnError() {
		assertThrows(IOException.class, () -> DdlScript.load(String.class, "hsqldb"));
	}
}
