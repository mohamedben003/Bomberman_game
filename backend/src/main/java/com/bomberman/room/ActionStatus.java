package com.bomberman.room;

/** Result of routing one client intention; the handler maps these to PROTOCOL error codes. */
public enum ActionStatus {

	OK,
	NOT_PLAYING,
	NOT_ALIVE,
	MATCH_FINISHED,
	INVALID,
	NOT_HOST,
	NOT_ENOUGH_PLAYERS

}
