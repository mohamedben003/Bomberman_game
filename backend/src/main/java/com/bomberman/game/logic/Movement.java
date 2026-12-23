package com.bomberman.game.logic;

import com.bomberman.game.GameConstants;
import com.bomberman.game.GameState;
import com.bomberman.game.model.Bomb;
import com.bomberman.game.model.Direction;
import com.bomberman.game.model.PlayerState;

/**
 * Centre-based movement with a square hitbox, collision sub-steps and corner assist.
 * Players never block each other, so they may share a tile.
 */
public final class Movement {

	private static final double EPSILON = 1e-9;

	private Movement() {
	}

	public static void moveAll(GameState state, long dtMs) {
		for (PlayerState player : state.players()) {
			move(state, player, dtMs);
		}
		releasePassedBombs(state);
	}

	static void move(GameState state, PlayerState player, long dtMs) {
		if (!player.alive() || player.desiredDirection() == null) {
			player.moving(false);
			return;
		}
		double distance = player.speed() * dtMs / 1000.0;
		if (distance <= 0) {
			player.moving(false);
			return;
		}
		Direction direction = player.desiredDirection();
		player.face(direction);
		boolean moved = moveAxis(state, player, direction, distance);
		if (!moved && tryCornerAssist(state, player, direction, distance)) {
			moved = moveAxis(state, player, direction, distance);
		}
		player.moving(moved);
	}

	private static boolean moveAxis(GameState state, PlayerState player, Direction direction, double distance) {
		int steps = Math.max(1, (int) Math.ceil(distance / GameConstants.MOVEMENT_SUBSTEP));
		double step = distance / steps;
		boolean moved = false;
		for (int i = 0; i < steps; i++) {
			double nextX = player.x() + direction.dx() * step;
			double nextY = player.y() + direction.dy() * step;
			if (!fits(state, player, nextX, nextY)) {
				break;
			}
			player.position(nextX, nextY);
			moved = true;
		}
		return moved;
	}

	/**
	 * When a corner blocks the player because they are off the target lane, slide toward the lane
	 * centre by at most the offset and retry. The assist needs an open lane at the lane centre:
	 * a wall face straight ahead blocks the player and must not slide them.
	 */
	private static boolean tryCornerAssist(GameState state, PlayerState player, Direction direction,
			double distance) {
		if (direction.horizontal()) {
			double laneCentre = Math.floor(player.y()) + 0.5;
			double offset = player.y() - laneCentre;
			if (Math.abs(offset) > GameConstants.CORNER_ASSIST || Math.abs(offset) <= EPSILON) {
				return false;
			}
			if (!fits(state, player, player.x() + direction.dx() * distance, laneCentre)) {
				return false;
			}
			double nudge = Math.min(Math.abs(offset), distance);
			double targetY = player.y() - Math.signum(offset) * nudge;
			if (!fits(state, player, player.x(), targetY)) {
				return false;
			}
			player.position(player.x(), targetY);
			return true;
		}
		double laneCentre = Math.floor(player.x()) + 0.5;
		double offset = player.x() - laneCentre;
		if (Math.abs(offset) > GameConstants.CORNER_ASSIST || Math.abs(offset) <= EPSILON) {
			return false;
		}
		if (!fits(state, player, laneCentre, player.y() + direction.dy() * distance)) {
			return false;
		}
		double nudge = Math.min(Math.abs(offset), distance);
		double targetX = player.x() - Math.signum(offset) * nudge;
		if (!fits(state, player, targetX, player.y())) {
			return false;
		}
		player.position(targetX, player.y());
		return true;
	}

	private static boolean fits(GameState state, PlayerState player, double x, double y) {
		double half = GameConstants.PLAYER_HITBOX_HALF;
		int minCellX = (int) Math.floor(x - half + EPSILON);
		int maxCellX = (int) Math.floor(x + half - EPSILON);
		int minCellY = (int) Math.floor(y - half + EPSILON);
		int maxCellY = (int) Math.floor(y + half - EPSILON);
		for (int cellY = minCellY; cellY <= maxCellY; cellY++) {
			for (int cellX = minCellX; cellX <= maxCellX; cellX++) {
				if (state.isSolid(cellX, cellY, player.slot())) {
					return false;
				}
			}
		}
		return true;
	}

	/**
	 * Once a player's hitbox no longer overlaps their bomb's cell, the bomb becomes solid for them
	 * too. A player can leave a bomb but never walk back through it.
	 */
	private static void releasePassedBombs(GameState state) {
		for (Bomb bomb : state.bombs()) {
			for (int slot : bomb.passableSlots()) {
				PlayerState player = state.player(slot);
				if (player == null || !overlaps(player, bomb)) {
					bomb.removePassable(slot);
				}
			}
		}
	}

	private static boolean overlaps(PlayerState player, Bomb bomb) {
		double half = GameConstants.PLAYER_HITBOX_HALF;
		return player.x() + half > bomb.cellX() && player.x() - half < bomb.cellX() + 1
				&& player.y() + half > bomb.cellY() && player.y() - half < bomb.cellY() + 1;
	}

}
