package us.bringardner.parley.jdbc.schema;

import java.io.BufferedReader;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A DDL script: an ordered list of named {@link DdlBlock blocks}.
 * <p>
 * The format:
 * <ul>
 * <li>A block starts with a <code>-- block: name</code> line and ends at the next block line.</li>
 * <li>A block has one directive line, <code>-- create-if-missing: query</code> or
 * <code>-- run-if-empty: query</code>.</li>
 * <li>A block holds one or more SQL statements, each ended by a semicolon at the end of a line. A
 * statement must not contain a semicolon inside a string.</li>
 * <li>Any other line that starts with two dashes is a comment, and blank lines are ignored.</li>
 * </ul>
 * A script for one database product replaces blocks of the generic script by name
 * ({@link #overriddenBy(DdlScript)}). Scripts are read from the class path, never from the file
 * system, so the same script works wherever the class path does.
 */
public final class DdlScript {

	private static final String BLOCK = "-- block:";
	/** The name of the script that every database uses. */
	public static final String GENERIC = "generic";
	/** The extension of a script. */
	public static final String EXTENSION = ".ddl";

	private final List<DdlBlock> blocks;

	/** @param blocks the blocks in the order they run */
	public DdlScript(List<DdlBlock> blocks) {
		this.blocks = Collections.unmodifiableList(new ArrayList<>(blocks));
	}

	/** @return the blocks in the order they run */
	public List<DdlBlock> getBlocks() {
		return blocks;
	}

	/**
	 * @param name a block name
	 * @return the block with that name, or null
	 */
	public DdlBlock find(String name) {
		for (DdlBlock b : blocks) {
			if (b.getName().equals(name)) {
				return b;
			}
		}
		return null;
	}

	/**
	 * Read a script.
	 * @param in the script's text, UTF-8; the caller closes it
	 * @param source what to call it in an error message
	 * @return the script
	 * @throws IOException if the text can't be read
	 * @throws IllegalArgumentException if the text is not a script, with the line number
	 */
	public static DdlScript parse(InputStream in, String source) throws IOException {
		return parse(new InputStreamReader(in, StandardCharsets.UTF_8), source);
	}

	/**
	 * Read a script.
	 * @param in the script's text; the caller closes it
	 * @param source what to call it in an error message
	 * @return the script
	 * @throws IOException if the text can't be read
	 * @throws IllegalArgumentException if the text is not a script, with the line number
	 */
	public static DdlScript parse(Reader in, String source) throws IOException {
		Parser p = new Parser(source);
		BufferedReader br = in instanceof BufferedReader ? (BufferedReader) in : new BufferedReader(in);
		String line;
		int n = 0;
		while ((line = br.readLine()) != null) {
			p.line(++n, line);
		}
		return p.finish(n);
	}

	/**
	 * Read the generic script and, if there is one, the script for a database product, from the class
	 * path next to a class.
	 * @param anchor the class whose package holds <code>generic.ddl</code> and <code>product.ddl</code>
	 * @param product the database product's key (see {@link SchemaInstaller#productKey(java.sql.DatabaseMetaData)})
	 * @return the generic script with the product's blocks in place of the ones they replace
	 * @throws IOException if there is no generic script or a script can't be read
	 */
	public static DdlScript load(Class<?> anchor, String product) throws IOException {
		DdlScript generic = read(anchor, GENERIC + EXTENSION, true);
		DdlScript specific = read(anchor, product + EXTENSION, false);
		return specific == null ? generic : generic.overriddenBy(specific);
	}

	private static DdlScript read(Class<?> anchor, String name, boolean required) throws IOException {
		try (InputStream in = anchor.getResourceAsStream(name)) {
			if (in == null) {
				if (required) {
					throw new FileNotFoundException("No " + name + " on the class path next to " + anchor.getName());
				}
				return null;
			}
			return parse(in, name);
		}
	}

	/**
	 * Replace blocks by name.
	 * @param override the replacements, each named like a block of this script
	 * @return a script with the replacements in the places of the blocks they replace
	 * @throws IllegalArgumentException if a replacement matches no block (a misspelt name would
	 * otherwise change nothing)
	 */
	public DdlScript overriddenBy(DdlScript override) {
		for (DdlBlock b : override.blocks) {
			if (find(b.getName()) == null) {
				throw new IllegalArgumentException("Override block '" + b.getName() + "' replaces no block of the generic script");
			}
		}
		List<DdlBlock> ret = new ArrayList<>();
		for (DdlBlock b : blocks) {
			DdlBlock r = override.find(b.getName());
			ret.add(r == null ? b : r);
		}
		return new DdlScript(ret);
	}

	/** Reads the lines of a script. */
	private static final class Parser {
		private final String source;
		private final Map<String, DdlBlock> done = new LinkedHashMap<>();
		private String name;
		private int blockLine;
		private DdlBlock.Mode mode;
		private String probe;
		private List<String> statements = new ArrayList<>();
		private final StringBuilder sql = new StringBuilder();

		Parser(String source) {
			this.source = source;
		}

		private IllegalArgumentException error(int line, String message) {
			return new IllegalArgumentException(source + ", line " + line + ": " + message);
		}

		void line(int n, String raw) {
			String t = raw.trim();
			if (t.startsWith(BLOCK)) {
				closeBlock(n);
				name = t.substring(BLOCK.length()).trim();
				blockLine = n;
				if (!name.matches("[a-z0-9_]+")) {
					throw error(n, "a block name is lowercase letters, digits and underscores, not '" + name + "'");
				}
				if (done.containsKey(name)) {
					throw error(n, "block '" + name + "' is already defined");
				}
				return;
			}
			for (DdlBlock.Mode m : DdlBlock.Mode.values()) {
				String prefix = "-- " + m.getDirective() + ":";
				if (t.startsWith(prefix)) {
					if (name == null) {
						throw error(n, "a directive before any block");
					}
					if (mode != null) {
						throw error(n, "block '" + name + "' has two directives");
					}
					mode = m;
					probe = t.substring(prefix.length()).trim();
					if (probe.isEmpty()) {
						throw error(n, "the " + m.getDirective() + " directive has no query");
					}
					return;
				}
			}
			if (t.isEmpty() || t.startsWith("--")) {
				return;
			}
			if (name == null) {
				throw error(n, "SQL before any block");
			}
			if (sql.length() > 0) {
				sql.append('\n');
			}
			sql.append(raw.replaceAll("\\s+$", ""));
			if (t.endsWith(";")) {
				String s = sql.toString();
				statements.add(s.substring(0, s.lastIndexOf(';')).trim());
				sql.setLength(0);
			}
		}

		private void closeBlock(int n) {
			if (name == null) {
				return;
			}
			if (sql.length() > 0) {
				throw error(n, "a statement of block '" + name + "' does not end with a semicolon");
			}
			if (mode == null) {
				throw error(blockLine, "block '" + name + "' has no create-if-missing or run-if-empty directive");
			}
			if (statements.isEmpty()) {
				throw error(blockLine, "block '" + name + "' has no statement");
			}
			done.put(name, new DdlBlock(name, mode, probe, statements));
			name = null;
			mode = null;
			probe = null;
			statements = new ArrayList<>();
		}

		DdlScript finish(int lines) {
			closeBlock(lines);
			if (done.isEmpty()) {
				throw new IllegalArgumentException(source + ": no block");
			}
			return new DdlScript(new ArrayList<>(done.values()));
		}
	}
}
