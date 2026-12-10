package us.bringardner.parley.jdbc.schema;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** The schema is not complete and the installer was not allowed to complete it. */
public class SchemaMissingException extends SQLException {

	private static final long serialVersionUID = 1L;

	private final List<String> missing;

	/** @param missing the names of the blocks that have not run */
	public SchemaMissingException(List<String> missing) {
		super("The database schema is not complete, these blocks have not run: " + missing);
		this.missing = new ArrayList<>(missing);
	}

	/** @return the names of the blocks that have not run */
	public List<String> getMissing() {
		return Collections.unmodifiableList(missing);
	}
}
