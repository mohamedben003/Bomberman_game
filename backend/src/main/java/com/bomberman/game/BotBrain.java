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
 * <p>Two modes: while the opponent is far ({@link #CLOSE_CELLS} cells or more), the bot farms:
 * it breaks blocks to find power-ups and collects them, with plain shortest paths and no extra
 * safety weighting. Once a living opponent is close, it fights to win: it bombed the opponent or
 * predicted cells, chases the opponent, kicks a bomb toward the opponent when that is safe, and
 * uses Remote to detonate early. It always leaves its own bomb blast.</p>
 */
public final class BotBrain {

	/** Marker for a cell that no flame or bomb ray will reach. */
	private static final long SAFE = Long.MAX_VALUE;
	/** Time kept between the arrival at a cell and the moment it turns to flame. */
	private static final double ESCAPE_MARGIN_MS = 150;
	private static final double ARRIVED = 0.05;
	/** Distance from the cell centre under which a bomb may be placed. */
	private static final double CENTRE_TOLERANCE = 0.095;
	private static final int UNVISITED = -2;
	/** Manhattan distance in cells that switches the bot from farming to fighting. */
	private static final int CLOSE_CELLS = 5;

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
		int here = state.cellAt(me.cellX(), me.cellY());
		boolean combat = opponentClose(state, me);
		int[] threat = combat ? threatMap(state) : new int[GameConstants.TILE_COUNT];

		if (combat && me.hasKick() && tryKickAttack(engine, state, me, danger)) {
			return;
		}
		if (danger[here] != SAFE) {
			int[] space = combat ? safeSpace(state, danger) : new int[GameConstants.TILE_COUNT];
			moveAlong(engine, state, me, findEscape(state, me, danger, threat, space));
			return;
		}
		if (tryRemoteDetonate(engine, state, me, danger)) {
			return;
		}
		if (shouldBomb(state, me, danger, threat, combat)) {
			if (!alignToCentre(engine, me)) {
				return;
			}
			engine.stop(slot);
			if (engine.placeBomb(slot)) {
				return;
			}
		}
		int[] space = safeSpace(state, danger);
		int[] path;
		if (combat) {
			path = findPath(state, me, danger, threat, space,
					cell -> opponentAt(state, cell % GameConstants.COLS, cell / GameConstants.COLS));
			if (path == null) {
				path = findPath(state, me, danger, threat, space, cell -> state.tile(cell).powerUp());
			}
			if (path == null) {
				path = findPath(state, me, danger, threat, space, cell -> nextToBlock(state, cell));
			}
		}
		else {
			path = findPathPlain(state, me, danger, cell -> state.tile(cell).powerUp());
			if (path == null) {
				path = findPathPlain(state, me, danger, cell -> nextToBlock(state, cell));
			}
		}
		moveAlong(engine, state, me, path);
	}

	// --- modes ----------------------------------------------------------------

	private boolean opponentClose(GameState state, PlayerState me) {
		for (PlayerState player : state.players()) {
			if (!player.alive() || player.slot() == slot) {
				continue;
			}
			int distance = Math.abs(player.cellX() - me.cellX())
					+ Math.abs(player.cellY() - me.cellY());
			if (distance <= CLOSE_CELLS) {
				return true;
			}
		}
		return false;
	}

	/** Stops and returns true only when the bot is close to the centre of its current cell. */
	private boolean alignToCentre(GameEngine engine, PlayerState me) {
		double dx = me.cellX() + 0.5 - me.x();
		double dy = me.cellY() + 0.5 - me.y();
		if (Math.abs(dx) <= CENTRE_TOLERANCE && Math.abs(dy) <= CENTRE_TOLERANCE) {
			engine.stop(slot);
			return true;
		}
		if (Math.abs(dx) >= Math.abs(dy)) {
			engine.setDirection(slot, dx > 0 ? Direction.RIGHT : Direction.LEFT);
		}
		else {
			engine.setDirection(slot, dy > 0 ? Direction.DOWN : Direction.UP);
		}
		return false;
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

	/** Cells reached by a blast and its chain reactions, without timing. */
	private static Set<Integer> blastCells(GameState state, int cellX, int cellY, int range) {
		long[] marked = new long[GameConstants.TILE_COUNT];
		Arrays.fill(marked, SAFE);
		markBlast(state, cellX, cellY, range, 0, marked);
		Set<Integer> cells = new HashSet<>();
		for (int cell = 0; cell < marked.length; cell++) {
			if (marked[cell] != SAFE) {
				cells.add(cell);
			}
		}
		return cells;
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

	/** Farming path: plain BFS over safe cells, with no safety weighting. */
	private int[] findPathPlain(GameState state, PlayerState me, long[] danger, IntPredicate goal) {
		int start = state.cellAt(me.cellX(), me.cellY());
		int[] parent = new int[GameConstants.TILE_COUNT];
		Arrays.fill(parent, UNVISITED);
		int[] queue = new int[GameConstants.TILE_COUNT];
		parent[start] = -1;
		int head = 0;
		int tail = 0;
		queue[tail++] = start;
		while (head < tail) {
			int cell = queue[head++];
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
				queue[tail++] = next;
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

	// --- remote and kick ------------------------------------------------------

	/**
	 * Remote power-up: when the active-bomb cap is reached, the bomb key detonates the oldest own
	 * bomb. The bot does this when the blast hits an opponent or a block, and only when the bot
	 * itself is outside the whole chain blast.
	 */
	private boolean tryRemoteDetonate(GameEngine engine, GameState state, PlayerState me,
			long[] danger) {
		if (!me.hasRemote() || me.activeBombs() < me.maxBombs()) {
			return false;
		}
		Bomb oldest = oldestOwnBomb(state, me.slot());
		if (oldest == null) {
			return false;
		}
		Set<Integer> blast = blastCells(state, oldest.cellX(), oldest.cellY(), oldest.range());
		if (opponentHitScore(state, blast) <= 0 && !blastHasBlock(state, blast)) {
			return false;
		}
		long[] after = danger.clone();
		markBlast(state, oldest.cellX(), oldest.cellY(), oldest.range(), 0, after);
		int here = state.cellAt(me.cellX(), me.cellY());
		if (after[here] != SAFE) {
			return false; // wait until the bot is outside the blast
		}
		engine.stop(slot);
		return engine.placeBomb(slot);
	}

	private Bomb oldestOwnBomb(GameState state, int ownerSlot) {
		Bomb oldest = null;
		for (Bomb bomb : state.bombs()) {
			if (bomb.ownerSlot() == ownerSlot && (oldest == null || bomb.id() < oldest.id())) {
				oldest = bomb;
			}
		}
		return oldest;
	}

	private static boolean blastHasBlock(GameState state, Set<Integer> blast) {
		for (int cell : blast) {
			if (state.tile(cell) == Tile.BLOCK) {
				return true;
			}
		}
		return false;
	}

	/**
	 * Kick power-up: walks into an adjacent bomb when pushing it one cell puts an opponent in the
	 * blast and the bot can still leave the pushed bomb's blast.
	 */
	private boolean tryKickAttack(GameEngine engine, GameState state, PlayerState me,
			long[] danger) {
		if (!me.hasKick()) {
			return false;
		}
		int here = state.cellAt(me.cellX(), me.cellY());
		for (Direction direction : Direction.values()) {
			int bombX = me.cellX() + direction.dx();
			int bombY = me.cellY() + direction.dy();
			if (!state.inBounds(bombX, bombY)
					|| state.tile(state.cellAt(bombX, bombY)) != Tile.BOMB) {
				continue;
			}
			Bomb bomb = state.bombAt(bombX, bombY);
			if (bomb == null) {
				continue;
			}
			int destX = bombX + direction.dx();
			int destY = bombY + direction.dy();
			if (!state.inBounds(destX, destY)
					|| state.tile(state.cellAt(destX, destY)) != Tile.FLOOR
					|| playerOverlapsCell(state, destX, destY)) {
				continue;
			}
			double offset = direction.horizontal()
					? Math.abs(me.y() - (me.cellY() + 0.5))
					: Math.abs(me.x() - (me.cellX() + 0.5));
			if (offset > GameConstants.CORNER_ASSIST * 0.75) {
				continue;
			}
			Set<Integer> blast = blastCells(state, destX, destY, bomb.range());
			if (opponentHitScore(state, blast) <= 0) {
				continue;
			}
			long fuse = Math.max(0, bomb.explodeAt() - state.elapsedMs());
			long[] after = danger.clone();
			markBlast(state, destX, destY, bomb.range(), fuse, after);
			if (after[here] != SAFE) {
				int[] space = safeSpace(state, after);
				if (findEscape(state, me, after, new int[GameConstants.TILE_COUNT], space) == null) {
					continue;
				}
			}
			engine.setDirection(slot, direction);
			return true;
		}
		return false;
	}

	private static boolean playerOverlapsCell(GameState state, int cellX, int cellY) {
		double half = GameConstants.PLAYER_HITBOX_HALF;
		for (PlayerState player : state.players()) {
			if (player.alive() && player.x() + half > cellX && player.x() - half < cellX + 1
					&& player.y() + half > cellY && player.y() - half < cellY + 1) {
				return true;
			}
		}
		return false;
	}

	// --- bombs ----------------------------------------------------------------

	private boolean shouldBomb(GameState state, PlayerState me, long[] danger, int[] threat,
			boolean combat) {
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
		int hitScore = combat ? opponentHitScore(state, blast) : 0;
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
