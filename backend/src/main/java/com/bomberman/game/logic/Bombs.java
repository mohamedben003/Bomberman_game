package com.bomberman.game.logic;

import com.bomberman.game.GameConstants;
import com.bomberman.game.GameState;
import com.bomberman.game.model.Bomb;
import com.bomberman.game.model.Direction;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayDeque;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Bomb placement, fuses, directional rays, block destruction and chain reactions. */
public final class Bombs {

	private Bombs() {
	}

	public static boolean place(GameState state, PlayerState player) {
		if (!player.alive() || player.activeBombs() >= player.maxBombs()) {
			return false;
		}
		int cellX = player.cellX();
		int cellY = player.cellY();
		int cell = state.cellAt(cellX, cellY);
		if (state.tile(cell) != Tile.FLOOR) {
			return false;
		}
		Bomb bomb = new Bomb(state.nextBombId(), player.slot(), cellX, cellY, player.range(),
				state.elapsedMs() + GameConstants.BOMB_FUSE_MS);
		state.bombs().add(bomb);
		state.setTile(cell, Tile.BOMB);
		player.bombPlaced();
		return true;
	}

	/** Remote power-up: makes the player's oldest active bomb due immediately. */
	public static boolean detonateOldest(GameState state, int slot) {
		Bomb oldest = null;
		for (Bomb bomb : state.bombs()) {
			if (bomb.ownerSlot() == slot && (oldest == null || bomb.id() < oldest.id())) {
				oldest = bomb;
			}
		}
		if (oldest == null) {
			return false;
		}
		oldest.detonate(state.elapsedMs());
		return true;
	}

	/**
	 * Resolves every due bomb and anything they chain into. Each bomb explodes at most once per
	 * call, even when several rays reach it.
	 */
	public static boolean update(GameState state) {
		List<Bomb> due = state.bombs()
			.stream()
			.filter(bomb -> state.elapsedMs() >= bomb.explodeAt())
			.sorted(Comparator.comparingLong(Bomb::explodeAt).thenComparingLong(Bomb::id))
			.toList();
		if (due.isEmpty()) {
			return false;
		}

		Deque<Bomb> queue = new ArrayDeque<>(due);
		Set<Long> resolved = new HashSet<>();
		boolean changed = false;
		long flameExpiry = state.elapsedMs() + GameConstants.FLAME_MS;

		while (!queue.isEmpty()) {
			Bomb bomb = queue.poll();
			if (!resolved.add(bomb.id())) {
				continue;
			}
			state.bombs().remove(bomb);
			PlayerState owner = state.player(bomb.ownerSlot());
			if (owner != null) {
				owner.bombExploded();
			}
			changed = true;

			explodeCell(state, bomb.cellX(), bomb.cellY(), flameExpiry);
			for (Direction direction : Direction.values()) {
				for (int step = 1; step <= bomb.range(); step++) {
					int cellX = bomb.cellX() + direction.dx() * step;
					int cellY = bomb.cellY() + direction.dy() * step;
					if (!state.inBounds(cellX, cellY)) {
						break;
					}
					int cell = state.cellAt(cellX, cellY);
					Tile tile = state.tile(cell);
					if (tile == Tile.WALL) {
						break;
					}
					if (tile == Tile.BLOCK) {
						state.destroyBlock(cell, flameExpiry);
						break;
					}
					if (tile == Tile.BOMB) {
						Bomb chained = state.bombAt(cellX, cellY);
						if (chained != null && !resolved.contains(chained.id())) {
							queue.add(chained);
						}
						break;
					}
					if (tile.powerUp() || tile == Tile.FLOOR || tile == Tile.FLAME) {
						explodeCell(state, cellX, cellY, flameExpiry);
						continue;
					}
					break;
				}
			}
		}
		return changed;
	}

	private static void explodeCell(GameState state, int cellX, int cellY, long flameExpiry) {
		int cell = state.cellAt(cellX, cellY);
		state.setTile(cell, Tile.FLAME);
		state.addFlame(cell, flameExpiry);
	}

}
