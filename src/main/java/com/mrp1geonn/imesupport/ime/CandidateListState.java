package com.mrp1geonn.imesupport.ime;

/**
 * Immutable snapshot of the active OS IME candidate list page for smooth in-game rendering.
 */
public final class CandidateListState {
	public static final CandidateListState EMPTY = new CandidateListState(new String[0], 0, 0, 1, 0);

	public final String[] pageItems;
	public final int selectedInPage;
	public final int currentPage;
	public final int totalPages;
	public final int pageStart;

	public CandidateListState(String[] pageItems, int selectedInPage, int currentPage, int totalPages, int pageStart) {
		this.pageItems = pageItems;
		this.selectedInPage = selectedInPage;
		this.currentPage = currentPage;
		this.totalPages = Math.max(1, totalPages);
		this.pageStart = Math.max(0, pageStart);
	}

	public boolean isEmpty() {
		return this.pageItems.length == 0;
	}
}
