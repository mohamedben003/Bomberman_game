package com.bomberman.room;

import com.bomberman.game.model.Direction;

/** A validated player intention with the server-resolved slot. Positions are never accepted. */
public record MatchAction(Kind kind, int slot, Direction direction) {

	public enum Kind {
		MOVE,
		STOP,
		PLACE_BOMB
	}

}
