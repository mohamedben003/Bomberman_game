package com.bomberman.game.model;

import java.util.UUID;

/** One player row of a {@code SNAPSHOT}. Positions are already rounded to 3 decimals. */
public record PlayerSnapshot(UUID playerId, int slot, double x, double y, Direction direction, boolean moving,
		boolean alive, int lives, boolean invulnerable, int activeBombs, int maxBombs, int range, int speedLevel,
		double speed, boolean kick, int shieldSeconds, boolean remote) {

}
