package com.bomberman.game;

/**
 * Gameplay constants. This class mirrors {@code docs/GAME_RULES.md} §1; change both together.
 * The engine is plain Java and must not read Spring configuration or the system clock.
 */
public final class GameConstants {

	public static final int MIN_PLAYERS = 2;
	public static final int MAX_PLAYERS = 4;
	public static final int LIVES = 3;

	public static final int COLS = 15;
	public static final int ROWS = 13;
	public static final int TILE_COUNT = COLS * ROWS;

	public static final int SERVER_TICK_MS = 33;
	public static final int INTERPOLATION_DELAY_MS = 66;
	public static final int MAX_CATCHUP_TICKS = 5;

	public static final long BOMB_FUSE_MS = 3_000;
	public static final long FLAME_MS = 500;
	public static final long INVULNERABILITY_MS = 2_000;
	public static final long SHIELD_MS = 5_000;

	public static final int BASE_BOMBS = 1;
	public static final int BASE_RANGE = 1;
	public static final double BASE_SPEED = 3.5;
	public static final double SPEED_STEP = 0.6;
	public static final int MAX_SPEED_LEVEL = 3;
	public static final int MAX_BOMBS = 5;
	public static final int MAX_RANGE = 6;
	public static final int SPEED_CAP_LEVEL = MAX_SPEED_LEVEL;

	public static final double BLOCK_DENSITY = 0.65;
	public static final double POWERUP_DROP_CHANCE = 0.30;
	public static final int POWERUP_MIN_PER_TYPE = 3;
	public static final int SAFE_ZONE_ARM = 3;

	public static final double PLAYER_HITBOX_HALF = 0.35;
	public static final double CORNER_ASSIST = 0.40;
	public static final double MOVEMENT_SUBSTEP = 0.25;

	public static final int MIN_BLOCKS = 9;

	private GameConstants() {
	}

}
