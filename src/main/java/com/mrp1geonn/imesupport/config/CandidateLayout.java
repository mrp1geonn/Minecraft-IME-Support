package com.mrp1geonn.imesupport.config;

/**
 * Candidate popup layout orientation (Vertical list vs Horizontal bar).
 */
public enum CandidateLayout {
	VERTICAL,
	HORIZONTAL;

	public static CandidateLayout parse(String value) {
		if (value != null) {
			for (CandidateLayout layout : values()) {
				if (layout.name().equalsIgnoreCase(value.trim())) {
					return layout;
				}
			}
		}
		return VERTICAL;
	}
}
