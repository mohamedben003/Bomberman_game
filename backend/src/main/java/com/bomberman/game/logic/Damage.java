package com.bomberman.game.logic;

import com.bomberman.game.GameConstants;
import com.bomberman.game.GameState;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayDeque;
import java.util.Deque;

/** Flame damage: one life per hit, visible invulnerability, respawn or elimination. */
public final class Damage {

	private Damage() {
	}

	public static void apply(GameState state) {
		for (PlayerState player : state.players()) {
			if (!player.alive() || player.invulnerable(state.elapsedMs())) {
				continue;
			}
			int cell = state.cellAt(player.cellX(), player.cellY());
			if (state.tile(cell) != Tile.FLAME) {
				continue;
			}
			player.loseLife();
			player.invulnerableUntil(state.elapsedMs() + GameConstants.INVULNERABILITY_MS);
			if (player.lives() > 0) {
				respawn(state, player);
			}
			else {
				player.alive(false);
				state.markEliminated(player);
			}
		}
	}

	private static void respawn(GameState state, PlayerState player) {
		int spawnCell = state.cellAt(player.corner().cellX(), player.corner().cellY());
		if (state.tile(spawnCell) == Tile.FLOOR) {
			player.respawn();
			return;
		}
		int nearest = nearestFreeCell(state, spawnCell);
		if (nearest >= 0) {
			player.position(nearest % GameConstants.COLS + 0.5, nearest / GameConstants.COLS + 0.5);
			return;
		}
		player.respawn();
	}

	/** BFS from the spawn cell; only empty floor cells are valid destinations. */
	private static int nearestFreeCell(GameState state, int startCell) {
		boolean[] visited = new boolean[GameConstants.TILE_COUNT];
		Deque<Integer> queue = new ArrayDeque<>();
		visited[startCell] = true;
		queue.add(startCell);
		while (!queue.isEmpty()) {
			int cell = queue.poll();
			int x = cell % GameConstants.COLS;
			int y = cell / GameConstants.COLS;
			if (state.tile(cell) == Tile.FLOOR) {
				return cell;
			}
			for (int[] delta : new int[][] { { 1, 0 }, { -1, 0 }, { 0, 1 }, { 0, -1 } }) {
				int nx = x + delta[0];
				int ny = y + delta[1];
				if (!state.inBounds(nx, ny)) {
					continue;
				}
				int next = state.cellAt(nx, ny);
				if (visited[next]) {
					continue;
				}
				Tile tile = state.tile(next);
				if (!tile.walkable() || tile == Tile.FLAME) {
					continue;
				}
				visited[next] = true;
				queue.add(next);
			}
		}
		return -1;
	}

}
