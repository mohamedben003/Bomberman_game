package com.bomberman.game;

import com.bomberman.game.model.Bomb;
import com.bomberman.game.model.Flame;
import com.bomberman.game.model.MatchResult;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Mutable world owned by one {@link GameEngine}. All access is single-threaded: the room calls
 * the engine under its own lock. Arrays returned to callers are copies.
 */
public final class GameState {

	private final int[] tiles;
	private final Map<Integer, Integer> hiddenPowerUps;
	private final Map<Integer, Integer> pendingReveals = new HashMap<>();
	private final List<PlayerState> players;
	private final List<Bomb> bombs = new ArrayList<>();
	private final List<Flame> flames = new ArrayList<>();
	private final List<PlayerState> eliminatedThisStep = new ArrayList<>();

	private long elapsedMs;
	private int tick;
	private long tileVersion;
	private long nextBombId = 1;
	private MatchResult result;

	GameState(int[] tiles, Map<Integer, Integer> hiddenPowerUps, List<PlayerState> players) {
		this.tiles = tiles;
		this.hiddenPowerUps = new HashMap<>(hiddenPowerUps);
		this.players = List.copyOf(players);
	}

	public int tileAt(int cell) {
		return tiles[cell];
	}

	public Tile tile(int cell) {
		return Tile.fromCode(tiles[cell]);
	}

	public void setTile(int cell, Tile tile) {
		tiles[cell] = tile.code();
		tileVersion++;
	}

	/** Bumped by every {@link #setTile}; lets the engine detect movement-driven changes such as a kick. */
	public long tileVersion() {
		return tileVersion;
	}

	public boolean inBounds(int x, int y) {
		return x >= 0 && y >= 0 && x < GameConstants.COLS && y < GameConstants.ROWS;
	}

	public int cellAt(int x, int y) {
		return y * GameConstants.COLS + x;
	}

	public boolean isSolid(int cellX, int cellY, int slot) {
		if (!inBounds(cellX, cellY)) {
			return true;
		}
		Tile tile = tile(cellAt(cellX, cellY));
		if (tile == Tile.WALL || tile == Tile.BLOCK) {
			return true;
		}
		if (tile == Tile.BOMB) {
			Bomb bomb = bombAt(cellX, cellY);
			return bomb == null || !bomb.passableBy(slot);
		}
		return false;
	}

	public Bomb bombAt(int cellX, int cellY) {
		for (Bomb bomb : bombs) {
			if (bomb.cellX() == cellX && bomb.cellY() == cellY) {
				return bomb;
			}
		}
		return null;
	}

	public List<Bomb> bombs() {
		return bombs;
	}

	public List<Flame> flames() {
		return flames;
	}

	public List<PlayerState> players() {
		return players;
	}

	public PlayerState player(int slot) {
		for (PlayerState player : players) {
			if (player.slot() == slot) {
				return player;
			}
		}
		return null;
	}

	public int[] tilesCopy() {
		return tiles.clone();
	}

	public long elapsedMs() {
		return elapsedMs;
	}

	public void advanceTime(long dtMs) {
		elapsedMs += dtMs;
	}

	public int tick() {
		return tick;
	}

	public void incrementTick() {
		tick++;
	}

	public MatchResult result() {
		return result;
	}

	public void result(MatchResult result) {
		this.result = result;
	}

	public long nextBombId() {
		return nextBombId++;
	}

	public void markEliminated(PlayerState player) {
		if (!eliminatedThisStep.contains(player)) {
			eliminatedThisStep.add(player);
		}
	}

	public List<PlayerState> eliminatedThisStep() {
		return List.copyOf(eliminatedThisStep);
	}

	public void clearEliminatedThisStep() {
		eliminatedThisStep.clear();
	}

	public void addFlame(int cell, long expiresAt) {
		for (Flame flame : flames) {
			if (flame.cell() == cell) {
				flame.extendTo(expiresAt);
				return;
			}
		}
		flames.add(new Flame(cell, expiresAt));
	}

	/**
	 * Destroys a block: remembers its hidden power-up for reveal after the flame expires and turns
	 * the cell into a flame.
	 */
	public void destroyBlock(int cell, long flameExpiresAt) {
		Integer hidden = hiddenPowerUps.remove(cell);
		if (hidden != null) {
			pendingReveals.put(cell, hidden);
		}
		setTile(cell, Tile.FLAME);
		addFlame(cell, flameExpiresAt);
	}

	public Integer pendingReveal(int cell) {
		return pendingReveals.get(cell);
	}

	public void clearPendingReveal(int cell) {
		pendingReveals.remove(cell);
	}

	/** Removes a flame after its lifetime; returns {@code true} when a tile changed. */
	public boolean removeFlame(int cell) {
		flames.removeIf(flame -> flame.cell() == cell);
		Integer reveal = pendingReveals.remove(cell);
		if (reveal != null) {
			setTile(cell, Tile.fromCode(reveal));
			return true;
		}
		if (tile(cell) == Tile.FLAME) {
			setTile(cell, Tile.FLOOR);
			return true;
		}
		return false;
	}

}
