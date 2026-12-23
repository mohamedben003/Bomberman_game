package com.bomberman.game;

import com.bomberman.game.logic.Bombs;
import com.bomberman.game.logic.Damage;
import com.bomberman.game.logic.Movement;
import com.bomberman.game.logic.PowerUps;
import com.bomberman.game.model.GameSnapshot;
import com.bomberman.game.model.GeneratedMap;
import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.MatchResult;
import com.bomberman.game.model.Participant;
import com.bomberman.game.model.PlayerOutcome;
import com.bomberman.game.model.PlayerSnapshot;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Corner;
import com.bomberman.game.model.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Authoritative, transport-free Bomberman engine. The room applies intentions under its lock,
 * then calls {@link #step(long)} at a fixed rate. The engine never reads the clock, never sends
 * messages and never touches Spring or the database.
 */
public final class GameEngine {

	private final GameState state;

	/** Test seam: lets rule tests build a crafted world without map generation. */
	GameEngine(GameState state) {
		this.state = state;
	}

	public GameEngine(List<Participant> participants, long seed) {
		if (participants.size() < GameConstants.MIN_PLAYERS
				|| participants.size() > GameConstants.MAX_PLAYERS) {
			throw new IllegalArgumentException("A match needs 2 to 4 players");
		}
		GeneratedMap map = GameMapFactory.generate(seed);
		List<PlayerState> players = new ArrayList<>(participants.size());
		for (Participant participant : participants) {
			players.add(new PlayerState(participant, Corner.forSlot(participant.slot())));
		}
		this.state = new GameState(map.tiles(), map.hiddenPowerUps(), players);
	}

	public void setDirection(int slot, Direction direction) {
		PlayerState player = state.player(slot);
		if (player != null && player.alive()) {
			player.desiredDirection(direction);
		}
	}

	public void stop(int slot) {
		PlayerState player = state.player(slot);
		if (player != null) {
			player.desiredDirection(null);
			player.moving(false);
		}
	}

	public boolean placeBomb(int slot) {
		PlayerState player = state.player(slot);
		if (player == null || !player.alive()) {
			return false;
		}
		if (player.hasRemote() && player.activeBombs() >= player.maxBombs()) {
			return Bombs.detonateOldest(state, slot);
		}
		return Bombs.place(state, player);
	}

	/** Disconnect forfeit: remaining lives are lost immediately. */
	public void forfeit(int slot) {
		PlayerState player = state.player(slot);
		if (player == null || !player.alive() || state.result() != null) {
			return;
		}
		player.desiredDirection(null);
		player.alive(false);
		while (player.lives() > 0) {
			player.loseLife();
		}
		player.disconnected(true);
		state.markEliminated(player);
		evaluateResult();
	}

	public StepResult step(long dtMs) {
		if (state.result() != null) {
			return new StepResult(false);
		}
		state.clearEliminatedThisStep();
		state.advanceTime(dtMs);

		long tileVersionBefore = state.tileVersion();
		Movement.moveAll(state, dtMs);
		boolean tilesChanged = state.tileVersion() != tileVersionBefore;
		tilesChanged |= PowerUps.collectAll(state);
		tilesChanged |= Bombs.update(state);
		tilesChanged |= PowerUps.expireFlames(state);
		Damage.apply(state);
		state.incrementTick();
		evaluateResult();

		List<String> eliminated = state.eliminatedThisStep().stream().map(PlayerState::nickname).toList();
		return new StepResult(tilesChanged, eliminated);
	}

	private void evaluateResult() {
		if (state.result() != null) {
			return;
		}
		long alive = state.players().stream().filter(PlayerState::alive).count();
		if (alive > 1) {
			return;
		}
		MatchOutcome outcome = alive == 1 ? MatchOutcome.WIN : MatchOutcome.DRAW;
		UUID winner = state.players()
			.stream()
			.filter(PlayerState::alive)
			.map(PlayerState::playerId)
			.findFirst()
			.orElse(null);

		List<PlayerState> eliminatedThisStep = state.eliminatedThisStep();
		List<MatchResult.PlayerResult> results = new ArrayList<>();
		for (PlayerState player : state.players()) {
			PlayerOutcome playerOutcome;
			if (player.disconnected()) {
				playerOutcome = PlayerOutcome.DISCONNECTED;
			}
			else if (player.alive()) {
				playerOutcome = PlayerOutcome.WINNER;
			}
			else if (outcome == MatchOutcome.DRAW && eliminatedThisStep.contains(player)) {
				playerOutcome = PlayerOutcome.DRAW;
			}
			else {
				playerOutcome = PlayerOutcome.ELIMINATED;
			}
			results.add(new MatchResult.PlayerResult(player.playerId(), player.nickname(), player.slot(),
					player.corner(), player.lives(), playerOutcome));
		}
		state.result(new MatchResult(outcome, winner, List.copyOf(results)));
	}

	public GameSnapshot snapshot() {
		List<PlayerSnapshot> players = new ArrayList<>(state.players().size());
		for (PlayerState player : state.players()) {
			players.add(new PlayerSnapshot(player.playerId(), player.slot(), round(player.x()), round(player.y()),
					player.direction(), player.moving(), player.alive(), player.lives(),
					player.invulnerable(state.elapsedMs()), player.activeBombs(), player.maxBombs(),
					player.range(), player.speedLevel(), round(player.speed()), player.hasKick(),
					player.shieldSeconds(state.elapsedMs()), player.hasRemote()));
		}
		return new GameSnapshot(state.tick(), List.copyOf(players));
	}

	public int[] tiles() {
		return state.tilesCopy();
	}

	public boolean finished() {
		return state.result() != null;
	}

	public MatchResult result() {
		return state.result();
	}

	public List<PlayerState> players() {
		return state.players();
	}

	public long elapsedMs() {
		return state.elapsedMs();
	}

	GameState state() {
		return state;
	}

	/** Result of one fixed step. */
	public record StepResult(boolean tilesChanged, List<String> eliminatedNicknames) {

		StepResult(boolean tilesChanged) {
			this(tilesChanged, List.of());
		}

	}

	private static double round(double value) {
		return Math.round(value * 1000.0) / 1000.0;
	}

}
