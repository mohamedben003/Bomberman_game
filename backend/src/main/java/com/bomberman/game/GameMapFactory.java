package com.bomberman.game;

import com.bomberman.game.model.GeneratedMap;
import com.bomberman.game.model.Tile;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * Builds the fixed 15x13 layout: wall border, interior pillars on even coordinates, a clear
 * three-cell arm around every corner, then destructible blocks on 65 % of the remaining floor.
 * Hidden power-ups are pre-assigned to a subset of those blocks.
 *
 * <p>Deterministic for a fixed seed; production seeds from {@code System.nanoTime()}.</p>
 */
public final class GameMapFactory {

	private static final int[][] SPAWNS = { { 1, 1 }, { 13, 11 }, { 13, 1 }, { 1, 11 } };

	private GameMapFactory() {
	}

	public static GeneratedMap generate(long seed) {
		SplittableRandom random = new SplittableRandom(seed);
		int[] tiles = new int[GameConstants.TILE_COUNT];
		Set<Integer> safe = safeZoneCells();

		for (int y = 0; y < GameConstants.ROWS; y++) {
			for (int x = 0; x < GameConstants.COLS; x++) {
				int cell = index(x, y);
				if (isBorder(x, y) || isPillar(x, y)) {
					tiles[cell] = Tile.WALL.code();
				}
				else {
					tiles[cell] = Tile.FLOOR.code();
				}
			}
		}

		List<Integer> eligible = new ArrayList<>();
		for (int y = 1; y < GameConstants.ROWS - 1; y++) {
			for (int x = 1; x < GameConstants.COLS - 1; x++) {
				int cell = index(x, y);
				if (tiles[cell] == Tile.FLOOR.code() && !safe.contains(cell)) {
					eligible.add(cell);
				}
			}
		}
		Collections.shuffle(eligible, new java.util.Random(seed));

		List<Integer> blocks = new ArrayList<>();
		for (int cell : eligible) {
			if (random.nextDouble() < GameConstants.BLOCK_DENSITY) {
				tiles[cell] = Tile.BLOCK.code();
				blocks.add(cell);
			}
		}
		for (int cell : eligible) {
			if (blocks.size() >= GameConstants.MIN_BLOCKS) {
				break;
			}
			if (tiles[cell] == Tile.FLOOR.code()) {
				tiles[cell] = Tile.BLOCK.code();
				blocks.add(cell);
			}
		}

		int hiddenCount = Math.min(blocks.size(),
				Math.max((int) Math.round(blocks.size() * GameConstants.POWERUP_DROP_CHANCE),
						GameConstants.POWERUP_MIN_PER_TYPE * 6));
		Map<Integer, Integer> hidden = new HashMap<>();
		if (hiddenCount > 0) {
			List<Integer> deck = powerUpDeck(hiddenCount, random);
			Collections.shuffle(blocks, new java.util.Random(random.nextLong()));
			for (int i = 0; i < hiddenCount; i++) {
				hidden.put(blocks.get(i), deck.get(i));
			}
		}

		return new GeneratedMap(tiles, Map.copyOf(hidden));
	}

	private static List<Integer> powerUpDeck(int size, SplittableRandom random) {
		List<Integer> deck = new ArrayList<>(size);
		int[] types = { Tile.POWERUP_BOMB.code(), Tile.POWERUP_FLAME.code(), Tile.POWERUP_SPEED.code(),
				Tile.POWERUP_KICK.code(), Tile.POWERUP_SHIELD.code(), Tile.POWERUP_REMOTE.code() };
		for (int i = 0; i < GameConstants.POWERUP_MIN_PER_TYPE; i++) {
			for (int type : types) {
				deck.add(type);
			}
		}
		while (deck.size() < size) {
			deck.add(types[random.nextInt(types.length)]);
		}
		return deck.subList(0, size);
	}

	/** Cells kept clear around every spawn, even when some corners are unused. */
	static Set<Integer> safeZoneCells() {
		Set<Integer> safe = new HashSet<>();
		for (int[] spawn : SPAWNS) {
			int sx = spawn[0];
			int sy = spawn[1];
			int stepX = sx < GameConstants.COLS / 2 ? 1 : -1;
			int stepY = sy < GameConstants.ROWS / 2 ? 1 : -1;
			for (int i = 0; i <= GameConstants.SAFE_ZONE_ARM; i++) {
				safe.add(index(sx + stepX * i, sy));
				safe.add(index(sx, sy + stepY * i));
			}
		}
		return safe;
	}

	public static int index(int x, int y) {
		return y * GameConstants.COLS + x;
	}

	private static boolean isBorder(int x, int y) {
		return x == 0 || y == 0 || x == GameConstants.COLS - 1 || y == GameConstants.ROWS - 1;
	}

	private static boolean isPillar(int x, int y) {
		return x % 2 == 0 && y % 2 == 0;
	}

}
