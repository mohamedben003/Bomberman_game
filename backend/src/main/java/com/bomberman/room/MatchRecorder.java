package com.bomberman.room;

/**
 * Seam between live rooms and persistence. The room code knows when a match ended and exactly
 * once; the match package owns the transaction.
 */
public interface MatchRecorder {

	void saveCompleted(MatchRecord record);

}
