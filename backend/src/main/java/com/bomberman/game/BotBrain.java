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
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.IntPredicate;

/**
 * Rule-based bot for one slot. Each tick it reads the world and acts with the same intentions
 * as a human socket: a direction and a bomb request. The logic is deterministic.
 *
 * <p>Priority order: escape danger, place a scored bomb with a safe escape, collect a power-up,
 * walk next to a block, walk toward an opponent. Movement prefers open safe cells and avoids
 * cells an opponent can hit with a bomb. Bomb scoring counts crates and predicted opponent
 * positions, never exposed power-ups, and needs a time-safe escape after the blast.</p>
 */
public final class BotBrain {

	/** Marker for a cell that no flame or bomb ray will reach. */
	private static final long SAFE = Long.MAX_VALUE;
	/** Time kept between the arrival at a cell and the moment it turns to flame. */
	private static final double ESCAPE_MARGIN_MS = 150;
	private static final double ARRIVED = 0.05;
	private static final int UNVISITED = -2;

	/** Score for one destroyed crate. */
	private static final int CRATE_SCORE = 10;
	/** Score for hitting an opponent at its current cell. */
	private static final int OPPONENT_HIT_SCORE = 25;
	/** Score for a blast cell an opponent is predicted to enter. */
	private static final int PREDICTED_HIT_SCORE = 12;
	/** Number of cells ahead used for a moving opponent. */
	private static final int PREDICTION_CELLS = 2;
	/** Extra path cost for a cell an opponent can hit with a bomb. */
	private static final double THREAT_STEP_COST = 1.5;
	/** Extra path cost for a dead-end cell. */
	private static final double DEAD_END_COST = 2.0;
	/** Extra path cost for a very small safe pocket. */
	private static final double TIGHT_SPACE_COST = 1.0;
	/** Score penalty for an escape cell inside an opponent bomb line. */
	private static final int THREAT_PENALTY = 3;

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
		int[] threat = threatMap(state);
		int here = state.cellAt(me.cellX(), me.cellY());

		if (danger[here] != SAFE) {
			int[] space = safeSpace(state, danger);
			moveAlong(engine, state, me, findEscape(state, me, danger, threat, space));
			return;
		}
		if (shouldBomb(state, me, danger, threat) && engine.placeBomb(slot)) {
			engine.stop(slot);
			return;
		}
		int[] space = safeSpace(state, danger);
		int[] path = findPath(state, me, danger, threat, space, cell -> state.tile(cell).powerUp());
		if (path == null) {
			path = findPath(state, me, danger, threat, space, cell -> nextToBlock(state, cell));
		}
		if (path == null) {
			path = findPath(state, me, danger, threat, space,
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

	/** Cells an opponent could reach with a bomb placed where it stands now. */
	private int[] threatMap(GameState state) {
		int[] threat = new int[GameConstants.TILE_COUNT];
		for (PlayerState player : state.players()) {
			if (!player.alive() || player.slot() == slot) {
				continue;
			}
			markThreat(state, player.cellX(), player.cellY(), player.range(), threat);
		}
		return threat;
	}

	private static void markThreat(GameState state, int cellX, int cellY, int range, int[] threat) {
		threat[state.cellAt(cellX, cellY)] = 1;
		for (Direction direction : Direction.values()) {
			for (int step = 1; step <= range; step++) {
				int x = cellX + direction.dx() * step;
				int y = cellY + direction.dy() * step;
				if (!state.inBounds(x, y)) {
					break;
				}
				int cell = state.cellAt(x, y);
				Tile tile = state.tile(cell);
				if (tile == Tile.WALL) {
					break;
				}
				threat[cell] = 1;
				if (tile == Tile.BLOCK || tile == Tile.BOMB) {
					break;
				}
			}
		}
	}

	/**
	 * Number of safe walkable cells in the component of each safe cell. A larger number means
	 * more room to move after reaching the cell.
	 */
	private static int[] safeSpace(GameState state, long[] danger) {
		int[] space = new int[GameConstants.TILE_COUNT];
		int[] queue = new int[GameConstants.TILE_COUNT];
		for (int start = 0; start < GameConstants.TILE_COUNT; start++) {
			if (space[start] != 0 || danger[start] != SAFE || !walkable(state.tile(start))) {
				continue;
			}
			int head = 0;
			int tail = 0;
			queue[tail++] = start;
			space[start] = -1;
			while (head < tail) {
				int cell = queue[head++];
				int x = cell % GameConstants.COLS;
				int y = cell / GameConstants.COLS;
				for (Direction direction : Direction.values()) {
					int nx = x + direction.dx();
					int ny = y + direction.dy();
					if (!state.inBounds(nx, ny)) {
						continue;
					}
					int next = state.cellAt(nx, ny);
					if (space[next] != 0 || danger[next] != SAFE || !walkable(state.tile(next))) {
						continue;
					}
					space[next] = -1;
					queue[tail++] = next;
				}
			}
			for (int i = 0; i < tail; i++) {
				space[queue[i]] = tail;
			}
		}
		return space;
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
	 * BFS to the nearest time-safe cell. Among cells reachable at the same time, the bot prefers
	 * the one with the most safe room and without an opponent bomb line.
	 */
	private int[] findEscape(GameState state, PlayerState me, long[] danger, int[] threat,
			int[] space) {
		int start = state.cellAt(me.cellX(), me.cellY());
		double stepMs = 1000.0 / me.speed();
		int[] parent = new int[GameConstants.TILE_COUNT];
		Arrays.fill(parent, UNVISITED);
		double[] arrival = new double[GameConstants.TILE_COUNT];
		int[] queue = new int[GameConstants.TILE_COUNT];
		parent[start] = -1;
		int head = 0;
		int tail = 0;
		queue[tail++] = start;
		int bestCell = -1;
		double bestArrival = 0;
		double bestScore = Double.NEGATIVE_INFINITY;
		while (head < tail) {
			int cell = queue[head++];
			if (bestCell != -1 && arrival[cell] > bestArrival + 1e-6) {
				break;
			}
			if (cell != start && danger[cell] == SAFE) {
				double score = space[cell] - (threat[cell] != 0 ? THREAT_PENALTY : 0);
				if (bestCell == -1 || arrival[cell] < bestArrival - 1e-6
						|| (Math.abs(arrival[cell] - bestArrival) <= 1e-6 && score > bestScore)) {
					bestCell = cell;
					bestArrival = arrival[cell];
					bestScore = score;
				}
				continue;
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
				queue[tail++] = next;
			}
		}
		return bestCell == -1 ? null : pathTo(parent, start, bestCell);
	}

	/**
	 * Weighted search over safe cells to the nearest goal. Open cells cost least; cells in an
	 * opponent bomb line, dead ends and tight pockets cost more.
	 */
	private int[] findPath(GameState state, PlayerState me, long[] danger, int[] threat, int[] space,
			IntPredicate goal) {
		int start = state.cellAt(me.cellX(), me.cellY());
		double[] dist = new double[GameConstants.TILE_COUNT];
		Arrays.fill(dist, Double.POSITIVE_INFINITY);
		int[] parent = new int[GameConstants.TILE_COUNT];
		Arrays.fill(parent, UNVISITED);
		PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
		dist[start] = 0;
		parent[start] = -1;
		open.add(new double[] { 0, start });
		while (!open.isEmpty()) {
			double[] nextNode = open.poll();
			int cell = (int) nextNode[1];
			if (nextNode[0] > dist[cell] + 1e-9) {
				continue;
			}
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
				if (danger[next] != SAFE || !walkable(state.tile(next))) {
					continue;
				}
				double step = 1.0;
				if (threat[next] != 0) {
					step += THREAT_STEP_COST;
				}
				if (space[next] <= 1) {
					step += DEAD_END_COST;
				}
				else if (space[next] <= 3) {
					step += TIGHT_SPACE_COST;
				}
				double candidate = nextNode[0] + step;
				if (candidate + 1e-9 < dist[next]) {
					dist[next] = candidate;
					parent[next] = cell;
					open.add(new double[] { candidate, next });
				}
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

	private boolean shouldBomb(GameState state, PlayerState me, long[] danger, int[] threat) {
		if (me.hasRemote() && me.activeBombs() > 0) {
			return false; // with Remote, the bomb key would detonate instead of placing
		}
		int here = state.cellAt(me.cellX(), me.cellY());
		if (me.activeBombs() >= me.maxBombs() || state.tile(here) != Tile.FLOOR) {
			return false;
		}
		Set<Integer> blast = new HashSet<>();
		blast.add(here);
		int blocks = 0;
		for (Direction direction : Direction.values()) {
			for (int step = 1; step <= me.range(); step++) {
				int x = me.cellX() + direction.dx() * step;
				int y = me.cellY() + direction.dy() * step;
				if (!state.inBounds(x, y)) {
					break;
				}
				int cell = state.cellAt(x, y);
				Tile tile = state.tile(cell);
				if (tile == Tile.WALL) {
					break;
				}
				blast.add(cell);
				if (tile == Tile.BLOCK) {
					blocks++;
					break;
				}
				if (tile == Tile.BOMB) {
					break;
				}
				if (tile.powerUp()) {
					return false; // a bomb would destroy the power-up
				}
			}
		}
		int hitScore = opponentHitScore(state, blast);
		if (blocks == 0 && hitScore == 0) {
			return false;
		}
		long[] after = danger.clone();
		markBlast(state, me.cellX(), me.cellY(), me.range(), GameConstants.BOMB_FUSE_MS, after);
		int[] afterSpace = safeSpace(state, after);
		if (findEscape(state, me, after, threat, afterSpace) == null) {
			return false;
		}
		return blocks * CRATE_SCORE + hitScore > 0;
	}

	/** Score a blast from current opponent cells and the cells they may walk into next. */
	private int opponentHitScore(GameState state, Set<Integer> blast) {
		int score = 0;
		for (PlayerState player : state.players()) {
			if (!player.alive() || player.slot() == slot) {
				continue;
			}
			int current = state.cellAt(player.cellX(), player.cellY());
			boolean protectedNow = player.invulnerable(state.elapsedMs());
			if (blast.contains(current)) {
				score += protectedNow ? OPPONENT_HIT_SCORE / 2 : OPPONENT_HIT_SCORE;
				continue;
			}
			for (int cell : predictedCells(state, player)) {
				if (blast.contains(cell)) {
					score += protectedNow ? PREDICTED_HIT_SCORE / 2 : PREDICTED_HIT_SCORE;
					break;
				}
			}
		}
		return score;
	}

	/** Next cells a moving opponent can enter within the fuse, from its facing direction. */
	private static List<Integer> predictedCells(GameState state, PlayerState player) {
		List<Integer> cells = new ArrayList<>();
		Direction direction = player.direction();
		if (!player.moving() || direction == null) {
			return cells;
		}
		int x = player.cellX();
		int y = player.cellY();
		for (int step = 1; step <= PREDICTION_CELLS; step++) {
			x += direction.dx();
			y += direction.dy();
			if (!state.inBounds(x, y)) {
				break;
			}
			int cell = state.cellAt(x, y);
			if (!walkable(state.tile(cell))) {
				break;
			}
			cells.add(cell);
		}
		return cells;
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
