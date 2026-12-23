package com.bomberman.game.model;

import com.bomberman.game.GameConstants;

import java.util.UUID;

/** Identity handed to the engine at match start. The engine never creates players. */
public record Participant(UUID playerId, String nickname, int slot, boolean bot) {

	public Participant {
		if (slot < 0 || slot >= GameConstants.MAX_PLAYERS) {
			throw new IllegalArgumentException("Slot must be 0..3: " + slot);
		}
	}

	public Participant(UUID playerId, String nickname, int slot) {
		this(playerId, nickname, slot, false);
	}

}
