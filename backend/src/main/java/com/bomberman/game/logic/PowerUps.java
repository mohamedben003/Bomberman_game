package com.bomberman.game.logic;

import com.bomberman.game.GameState;
import com.bomberman.game.model.Flame;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayList;
import java.util.List;

/** Power-up collection with caps, and flame expiry that reveals hidden power-ups. */
public final class PowerUps {

	private PowerUps() {
	}

	public static boolean collectAll(GameState state) {
		boolean changed = false;
		for (PlayerState player : state.players()) {
			if (!player.alive()) {
				continue;
			}
			int cell = state.cellAt(player.cellX(), player.cellY());
			Tile tile = state.tile(cell);
			if (!tile.powerUp()) {
				continue;
			}
			switch (tile) {
				case POWERUP_BOMB -> player.increaseMaxBombs();
				case POWERUP_FLAME -> player.increaseRange();
				case POWERUP_SPEED -> player.increaseSpeed();
				case POWERUP_KICK -> player.enableKick();
				case POWERUP_SHIELD -> player.shield(state.elapsedMs());
				case POWERUP_REMOTE -> player.enableRemote();
				default -> {
				}
			}
			state.setTile(cell, Tile.FLOOR);
			changed = true;
		}
		return changed;
	}

	public static boolean expireFlames(GameState state) {
		boolean changed = false;
		List<Flame> expired = new ArrayList<>();
		for (Flame flame : state.flames()) {
			if (state.elapsedMs() >= flame.expiresAt()) {
				expired.add(flame);
			}
		}
		for (Flame flame : expired) {
			changed |= state.removeFlame(flame.cell());
		}
		return changed;
	}

}
