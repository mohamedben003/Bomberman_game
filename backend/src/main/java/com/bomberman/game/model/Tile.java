package com.bomberman.game.model;

/** Tile codes are part of the wire contract and must match {@code GAME_RULES.md} §2.1. */
public enum Tile {

	FLOOR(0, true),
	WALL(1, false),
	BLOCK(2, false),
	BOMB(3, false),
	FLAME(4, true),
	POWERUP_BOMB(5, true),
	POWERUP_FLAME(6, true),
	POWERUP_SPEED(7, true);

	private final int code;
	private final boolean walkable;

	Tile(int code, boolean walkable) {
		this.code = code;
		this.walkable = walkable;
	}

	public int code() {
		return code;
	}

	public boolean walkable() {
		return walkable;
	}

	public boolean powerUp() {
		return this == POWERUP_BOMB || this == POWERUP_FLAME || this == POWERUP_SPEED;
	}

	public static Tile fromCode(int code) {
		for (Tile tile : values()) {
			if (tile.code == code) {
				return tile;
			}
		}
		throw new IllegalArgumentException("Unknown tile code: " + code);
	}

}
