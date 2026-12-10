package us.bringardner.parley.jdbc.schema;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** What {@link SchemaInstaller#install} did, so the caller can log it. */
public final class InstallReport {

	private final List<String> ran = new ArrayList<>();
	private final List<String> skipped = new ArrayList<>();

	void ran(String block) {
		ran.add(block);
	}

	void skipped(String block) {
		skipped.add(block);
	}

	/** @return the names of the blocks that ran, in order */
	public List<String> getRan() {
		return Collections.unmodifiableList(ran);
	}

	/** @return the names of the blocks that had nothing to do, in order */
	public List<String> getSkipped() {
		return Collections.unmodifiableList(skipped);
	}

	/** @return whether the database was changed */
	public boolean isChanged() {
		return !ran.isEmpty();
	}

	@Override
	public String toString() {
		return "ran " + ran + ", skipped " + skipped.size();
	}
}
