package com.bomberman.game;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.Participant;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Builds a mostly empty board so one rule can be exercised in isolation. */
final class EngineTestWorld {

	private EngineTestWorld() {
	}

	static int[] floorMap() {
		int[] tiles = new int[GameConstants.TILE_COUNT];
		for (int y = 0; y < GameConstants.ROWS; y++) {
			for (int x = 0; x < GameConstants.COLS; x++) {
				boolean border = x == 0 || y == 0 || x == GameConstants.COLS - 1
						|| y == GameConstants.ROWS - 1;
				tiles[y * GameConstants.COLS + x] = border ? Tile.WALL.code() : Tile.FLOOR.code();
			}
		}
		return tiles;
	}

	static GameEngine engine(int[] tiles, Map<Integer, Integer> hidden, int playerCount) {
		List<PlayerState> players = new ArrayList<>();
		for (int slot = 0; slot < playerCount; slot++) {
			Participant participant = new Participant(UUID.randomUUID(), "P" + slot, slot);
			players.add(new PlayerState(participant, Corner.forSlot(slot)));
		}
		return new GameEngine(new GameState(tiles, hidden == null ? Map.of() : hidden, players));
	}

	static GameEngine engine(int[] tiles, int playerCount) {
		return engine(tiles, new HashMap<>(), playerCount);
	}

	static GameEngine engine(int playerCount) {
		return engine(floorMap(), playerCount);
	}

	static void fill(GameEngine engine, int x, int y, Tile tile) {
		engine.state().setTile(y * GameConstants.COLS + x, tile);
	}

	static void fillAt(int[] tiles, int x, int y, Tile tile) {
		tiles[y * GameConstants.COLS + x] = tile.code();
	}

	static Tile tileAt(GameEngine engine, int x, int y) {
		return engine.state().tile(y * GameConstants.COLS + x);
	}

	static void stepTicks(GameEngine engine, int ticks) {
		for (int i = 0; i < ticks; i++) {
			engine.step(GameConstants.SERVER_TICK_MS);
		}
	}

}
