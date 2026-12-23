package com.bomberman.game.model;

import com.bomberman.game.GameConstants;

import java.util.UUID;

/**
 * Mutable player state owned by one {@code GameEngine}. Positions are centre-based tile units:
 * tile (1,1) centre is (1.5,1.5).
 */
public final class PlayerState {

	private final UUID playerId;
	private final String nickname;
	private final int slot;
	private final Corner corner;

	private double x;
	private double y;
	private Direction direction = Direction.DOWN;
	private Direction desiredDirection;
	private boolean moving = false;

	private int lives = GameConstants.LIVES;
	private boolean alive = true;
	private boolean disconnected = false;
	private long invulnerableUntil = 0;

	private int maxBombs = GameConstants.BASE_BOMBS;
	private int range = GameConstants.BASE_RANGE;
	private int speedLevel = 0;
	private int activeBombs = 0;
	private long shieldUntil;
	private boolean kick = false;
	private boolean remote = false;

	public PlayerState(Participant participant, Corner corner) {
		this.playerId = participant.playerId();
		this.nickname = participant.nickname();
		this.slot = participant.slot();
		this.corner = corner;
		this.x = corner.spawnX();
		this.y = corner.spawnY();
	}

	public UUID playerId() {
		return playerId;
	}

	public String nickname() {
		return nickname;
	}

	public int slot() {
		return slot;
	}

	public Corner corner() {
		return corner;
	}

	public double x() {
		return x;
	}

	public double y() {
		return y;
	}

	public void position(double x, double y) {
		this.x = x;
		this.y = y;
	}

	public void respawn() {
		this.x = corner.spawnX();
		this.y = corner.spawnY();
	}

	public Direction direction() {
		return direction;
	}

	public void face(Direction direction) {
		this.direction = direction;
	}

	public Direction desiredDirection() {
		return desiredDirection;
	}

	public void desiredDirection(Direction direction) {
		this.desiredDirection = direction;
	}

	public boolean moving() {
		return moving;
	}

	public void moving(boolean moving) {
		this.moving = moving;
	}

	public int lives() {
		return lives;
	}

	public void loseLife() {
		this.lives = Math.max(0, lives - 1);
	}

	public boolean alive() {
		return alive;
	}

	public void alive(boolean alive) {
		this.alive = alive;
	}

	public boolean disconnected() {
		return disconnected;
	}

	public void disconnected(boolean disconnected) {
		this.disconnected = disconnected;
	}

	public long invulnerableUntil() {
		return invulnerableUntil;
	}

	public void invulnerableUntil(long until) {
		this.invulnerableUntil = until;
	}

	/** Shield power-up: five seconds of invulnerability from now, never shorter than the current one. */
	public void shield(long nowMs) {
		shieldUntil = nowMs + GameConstants.SHIELD_MS;
		this.invulnerableUntil = Math.max(invulnerableUntil, shieldUntil);
	}

	public int shieldSeconds(long nowMs) {
		return (int) ((Math.max(0, shieldUntil - nowMs) + 999) / 1000);
	}

	public boolean hasKick() {
		return kick;
	}

	public void enableKick() {
		this.kick = true;
	}

	public boolean hasRemote() {
		return remote;
	}

	public void enableRemote() {
		this.remote = true;
	}

	public boolean invulnerable(long elapsedMs) {
		return elapsedMs < invulnerableUntil;
	}

	public int maxBombs() {
		return maxBombs;
	}

	public int range() {
		return range;
	}

	public int speedLevel() {
		return speedLevel;
	}

	public int activeBombs() {
		return activeBombs;
	}

	public int increaseMaxBombs() {
		int before = maxBombs;
		maxBombs = Math.min(GameConstants.MAX_BOMBS, maxBombs + 1);
		return maxBombs - before;
	}

	public int increaseRange() {
		int before = range;
		range = Math.min(GameConstants.MAX_RANGE, range + 1);
		return range - before;
	}

	public int increaseSpeed() {
		int before = speedLevel;
		speedLevel = Math.min(GameConstants.MAX_SPEED_LEVEL, speedLevel + 1);
		return speedLevel - before;
	}

	public void bombPlaced() {
		activeBombs++;
	}

	public void bombExploded() {
		activeBombs = Math.max(0, activeBombs - 1);
	}

	public double speed() {
		return GameConstants.BASE_SPEED + speedLevel * GameConstants.SPEED_STEP;
	}

	public int cellX() {
		return (int) Math.floor(x);
	}

	public int cellY() {
		return (int) Math.floor(y);
	}

}
