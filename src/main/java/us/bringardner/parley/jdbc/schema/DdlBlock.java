package us.bringardner.parley.jdbc.schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * One named part of a DDL script: a probe query that says whether the block still has to run, and
 * the SQL statements to run when it does.
 */
public final class DdlBlock {

	/** When a block runs. */
	public enum Mode {
		/** Run when the probe query fails, because the table or view is not there yet. */
		CREATE_IF_MISSING("create-if-missing"),
		/** Run when the probe query returns no row, because a row of seed data is not there yet. */
		RUN_IF_EMPTY("run-if-empty");

		private final String directive;

		Mode(String directive) {
			this.directive = directive;
		}

		/** @return the word that starts the directive line in a script */
		public String getDirective() {
			return directive;
		}
	}

	private final String name;
	private final Mode mode;
	private final String probe;
	private final List<String> statements;

	/**
	 * @param name the block's name, lowercase letters, digits and underscores
	 * @param mode when the block runs
	 * @param probe the query that decides whether it runs
	 * @param statements the SQL to run, without a trailing semicolon
	 */
	public DdlBlock(String name, Mode mode, String probe, List<String> statements) {
		this.name = name;
		this.mode = mode;
		this.probe = probe;
		this.statements = Collections.unmodifiableList(new ArrayList<>(statements));
	}

	/** @return the block's name */
	public String getName() {
		return name;
	}

	/** @return when the block runs */
	public Mode getMode() {
		return mode;
	}

	/** @return the query that decides whether the block runs */
	public String getProbe() {
		return probe;
	}

	/** @return the SQL statements, in the order they run */
	public List<String> getStatements() {
		return statements;
	}

	@Override
	public String toString() {
		return name + " (" + mode.getDirective() + ")";
	}
}
