package com.mrp1geonn.imesupport.ui;

/**
 * Duck interface on MultilineTextField to read the exact wrapped start index of a line
 * without reflection or access wideners.
 */
public interface MultilineTextFieldBridge {
	int imesupport$getLineBeginIndex(int lineIdx);
}
