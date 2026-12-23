package com.bomberman.game;

import com.bomberman.game.model.Bomb;
import com.bomberman.game.model.Direction;
import com.bomberman.game.model.Flame;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Rule-based bot for one slot. Each tick it reads the world and acts with the same intentions
 * as a human socket: a direction and a bomb request. The logic is deterministic.
 *
 * <p>Priority order: escape danger, place a useful bomb with a safe escape, collect a power-up,
 * walk next to a block, walk toward an opponent.</p>
 */
public final class BotBrain {

	/** Marker for a cell that no flame or bomb ray will reach. */
	private static final long SAFE = Long.MAX_VALUE;
	/** Time kept between the arrival at a cell and the moment it turns to flame. */
	private static final double ESCAPE_MARGIN_MS = 150;
	private static final double ARRIVED = 0.05;
	private static final int UNVISITED = -2;

	private final int slot;

	public BotBrain(int slot) {
		this.slot = slot;
	}

	public void think(GameEngine engine) {
		GameState state = engine.state();
		PlayerState me = state.player(slot);
		if (me == null || !me.alive()) {
			engine.stop(slot);
			return;
		}
		long[] danger = dangerMap(state);
		int here = state.cellAt(me.cellX(), me.cellY());

		if (danger[here] != SAFE) {
			moveAlong(engine, state, me, findEscape(state, me, danger));
			return;
		}
		if (shouldBomb(state, me, danger, here) && engine.placeBomb(slot)) {
			engine.stop(slot);
			return;
		}
		int[] path = findPath(state, me, danger, cell -> state.tile(cell).powerUp());
		if (path == null) {
			path = findPath(state, me, danger, cell -> nextToBlock(state, cell));
		}
		if (path == null) {
			path = findPath(state, me, danger,
					cell -> opponentAt(state, cell % GameConstants.COLS, cell / GameConstants.COLS));
		}
		moveAlong(engine, state, me, path);
	}

	// --- safety ---------------------------------------------------------------

	/** Remaining time before each cell turns to flame; {@link #SAFE} when it never does. */
	private static long[] dangerMap(GameState state) {
		long[] danger = new long[GameConstants.TILE_COUNT];
		Arrays.fill(danger, SAFE);
		for (Flame flame : state.flames()) {
			danger[flame.cell()] = 0;
		}
		for (Bomb bomb : state.bombs()) {
			long fuse = Math.max(0, bomb.explodeAt() - state.elapsedMs());
			markBlast(state, bomb.cellX(), bomb.cellY(), bomb.range(), fuse, danger);
		}
		return danger;
	}

	/** Marks a blast and the chain reactions it triggers, keeping the earliest danger time. */
	private static void markBlast(GameState state, int cellX, int cellY, int range, long fuse,
			long[] danger) {
		Deque<long[]> queue = new ArrayDeque<>();
		Set<Integer> processed = new HashSet<>();
		queue.add(new long[] { cellX, cellY, range, fuse });
		while (!queue.isEmpty()) {
			long[] next = queue.poll();
			int bx = (int) next[0];
			int by = (int) next[1];
			int blastRange = (int) next[2];
			long blastFuse = next[3];
			int bombCell = state.cellAt(bx, by);
			if (!processed.add(bombCell)) {
				continue;
			}
			danger[bombCell] = Math.min(danger[bombCell], blastFuse);
			for (Direction direction : Direction.values()) {
				for (int step = 1; step <= blastRange; step++) {
					int x = bx + direction.dx() * step;
					int y = by + direction.dy() * step;
					if (!state.inBounds(x, y)) {
						break;
					}
					int cell = state.cellAt(x, y);
					Tile tile = state.tile(cell);
					if (tile == Tile.WALL) {
						break;
					}
					danger[cell] = Math.min(danger[cell], blastFuse);
					if (tile == Tile.BLOCK) {
						break;
					}
					if (tile == Tile.BOMB) {
						Bomb chained = state.bombAt(x, y);
						if (chained != null) {
							long chainedFuse = Math.min(blastFuse,
									Math.max(0, chained.explodeAt() - state.elapsedMs()));
							queue.add(new long[] { x, y, chained.range(), chainedFuse });
						}
						break;
					}
				}
			}
		}
	}

	/**
	 * BFS to the nearest cell that no current flame or bomb reaches. The start cell may be in
	 * danger; every visited cell must be left before its own danger time.
	 */
	private int[] findEscape(GameState state, PlayerState me, long[] danger) {
		int start = state.cellAt(me.cellX(), me.cellY());
		double stepMs = 1000.0 / me.speed();
		int[] parent = new int[GameConstants.TILE_COUNT];
		Arrays.fill(parent, UNVISITED);
		double[] arrival = new double[GameConstants.TILE_COUNT];
		parent[start] = -1;
		Deque<Integer> queue = new ArrayDeque<>();
		queue.add(start);
		while (!queue.isEmpty()) {
			int cell = queue.poll();
			if (cell != start && danger[cell] == SAFE) {
				return pathTo(parent, start, cell);
			}
			int x = cell % GameConstants.COLS;
			int y = cell / GameConstants.COLS;
			for (Direction direction : Direction.values()) {
				int nx = x + direction.dx();
				int ny = y + direction.dy();
				if (!state.inBounds(nx, ny)) {
					continue;
				}
				int next = state.cellAt(nx, ny);
				if (parent[next] != UNVISITED || !walkable(state.tile(next))) {
					continue;
				}
				double arrivalMs = arrival[cell] + stepMs;
				if (danger[next] != SAFE && arrivalMs + ESCAPE_MARGIN_MS > danger[next]) {
					continue;
				}
				parent[next] = cell;
				arrival[next] = arrivalMs;
				queue.add(next);
			}
		}
		return null;
	}

	/** BFS over cells that no current flame or bomb reaches. */
	private int[] findPath(GameState state, PlayerState me, long[] danger, IntPredicate goal) {
		int start = state.cellAt(me.cellX(), me.cellY());
		int[] parent = new int[GameConstants.TILE_COUNT];
		Arrays.fill(parent, UNVISITED);
		parent[start] = -1;
		Deque<Integer> queue = new ArrayDeque<>();
		queue.add(start);
		while (!queue.isEmpty()) {
			int cell = queue.poll();
			if (cell != start && goal.test(cell)) {
				return pathTo(parent, start, cell);
			}
			int x = cell % GameConstants.COLS;
			int y = cell / GameConstants.COLS;
			for (Direction direction : Direction.values()) {
				int nx = x + direction.dx();
				int ny = y + direction.dy();
				if (!state.inBounds(nx, ny)) {
					continue;
				}
				int next = state.cellAt(nx, ny);
				if (parent[next] != UNVISITED || danger[next] != SAFE
						|| !walkable(state.tile(next))) {
					continue;
				}
				parent[next] = cell;
				queue.add(next);
			}
		}
		return null;
	}

	private static int[] pathTo(int[] parent, int start, int goal) {
		List<Integer> cells = new ArrayList<>();
		for (int cell = goal; cell != -1; cell = parent[cell]) {
			cells.add(cell);
		}
		int[] path = new int[cells.size()];
		for (int i = 0; i < path.length; i++) {
			path[i] = cells.get(cells.size() - 1 - i);
		}
		return path;
	}

	// --- bombs ----------------------------------------------------------------

	private boolean shouldBomb(GameState state, PlayerState me, long[] danger, int here) {
		if (me.activeBombs() >= me.maxBombs() || state.tile(here) != Tile.FLOOR) {
			return false;
		}
		if (!bombIsUseful(state, me)) {
			return false;
		}
		long[] after = danger.clone();
		markBlast(state, me.cellX(), me.cellY(), me.range(), GameConstants.BOMB_FUSE_MS, after);
		return findEscape(state, me, after) != null;
	}

	private boolean bombIsUseful(GameState state, PlayerState me) {
		boolean useful = false;
		for (Direction direction : Direction.values()) {
			for (int step = 1; step <= me.range(); step++) {
				int x = me.cellX() + direction.dx() * step;
				int y = me.cellY() + direction.dy() * step;
				if (!state.inBounds(x, y)) {
					break;
				}
				Tile tile = state.tile(state.cellAt(x, y));
				if (tile == Tile.WALL || tile == Tile.BOMB) {
					break;
				}
				if (tile == Tile.BLOCK) {
					useful = true;
					break;
				}
				if (tile.powerUp()) {
					return false; // a bomb would destroy the power-up
				}
				if (opponentAt(state, x, y)) {
					useful = true;
				}
			}
		}
		return useful;
	}

	// --- movement -------------------------------------------------------------

	private void moveAlong(GameEngine engine, GameState state, PlayerState me, int[] path) {
		if (path == null || path.length < 2) {
			engine.stop(slot);
			return;
		}
		int next = path[1];
		double targetX = next % GameConstants.COLS + 0.5;
		double targetY = next / GameConstants.COLS + 0.5;
		double dx = targetX - me.x();
		double dy = targetY - me.y();
		if (Math.abs(dx) > ARRIVED) {
			engine.setDirection(slot, dx > 0 ? Direction.RIGHT : Direction.LEFT);
		}
		else if (Math.abs(dy) > ARRIVED) {
			engine.setDirection(slot, dy > 0 ? Direction.DOWN : Direction.UP);
		}
		else {
			engine.stop(slot);
		}
	}

	private static boolean walkable(Tile tile) {
		return tile == Tile.FLOOR || tile.powerUp();
	}

	private static boolean nextToBlock(GameState state, int cell) {
		int x = cell % GameConstants.COLS;
		int y = cell / GameConstants.COLS;
		for (Direction direction : Direction.values()) {
			int nx = x + direction.dx();
			int ny = y + direction.dy();
			if (state.inBounds(nx, ny) && state.tile(state.cellAt(nx, ny)) == Tile.BLOCK) {
				return true;
			}
		}
		return false;
	}

	private boolean opponentAt(GameState state, int x, int y) {
		for (PlayerState player : state.players()) {
			if (player.alive() && player.slot() != slot && player.cellX() == x
					&& player.cellY() == y) {
				return true;
			}
		}
		return false;
	}

}
