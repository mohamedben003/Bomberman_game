package com.bomberman.game;

import com.bomberman.game.model.MatchOutcome;
import com.bomberman.game.model.PlayerOutcome;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class GameEngineTest {

	@Test
	void lastSurvivorWinsAndTheMatchEndsOnce() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState first = engine.players().get(0);
		PlayerState second = engine.players().get(1);
		second.position(5.5, 5.5);
		second.loseLife();
		second.loseLife();
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);
		second.invulnerableUntil(0);

		engine.step(GameConstants.SERVER_TICK_MS);
		boolean tilesFirst = engine.step(GameConstants.SERVER_TICK_MS).tilesChanged();

		assertThat(engine.finished()).isTrue();
		assertThat(engine.result().outcome()).isEqualTo(MatchOutcome.WIN);
		assertThat(engine.result().winnerPlayerId()).isEqualTo(first.playerId());
		assertThat(tilesFirst).isFalse();
		assertThat(engine.result().players())
			.extracting(com.bomberman.game.model.MatchResult.PlayerResult::outcome)
			.containsExactlyInAnyOrder(PlayerOutcome.WINNER, PlayerOutcome.ELIMINATED);
	}

	@Test
	void simultaneousDeathsAreADrawAndThoseFinalDeathsAreDrawn() {
		GameEngine engine = EngineTestWorld.engine(2);
		for (PlayerState player : engine.players()) {
			player.position(5.5, 5.5);
			player.loseLife();
			player.loseLife();
			player.invulnerableUntil(0);
		}
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(engine.result().outcome()).isEqualTo(MatchOutcome.DRAW);
		assertThat(engine.result().winnerPlayerId()).isNull();
		assertThat(engine.result().players())
			.extracting(com.bomberman.game.model.MatchResult.PlayerResult::outcome)
			.containsOnly(PlayerOutcome.DRAW);
	}

	@Test
	void aDisconnectForfeitsRemainingLivesAndKeepsTheResult() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState second = engine.players().get(1);

		engine.forfeit(1);

		assertThat(second.alive()).isFalse();
		assertThat(second.lives()).isZero();
		assertThat(engine.result().outcome()).isEqualTo(MatchOutcome.WIN);
		assertThat(engine.result().players())
			.extracting(com.bomberman.game.model.MatchResult.PlayerResult::outcome)
			.containsExactlyInAnyOrder(PlayerOutcome.WINNER, PlayerOutcome.DISCONNECTED);
	}

	@Test
	void snapshotsCarryEveryPlayerAndRoundedPositions() {
		GameEngine engine = EngineTestWorld.engine(3);
		engine.players().get(0).position(1.23456, 2.34567);

		var snapshot = engine.snapshot();

		assertThat(snapshot.tick()).isZero();
		assertThat(snapshot.players()).hasSize(3);
		assertThat(snapshot.players().getFirst().x()).isEqualTo(1.235);
		assertThat(snapshot.players().getFirst().y()).isEqualTo(2.346);
		assertThat(engine.tiles()).hasSize(GameConstants.TILE_COUNT);
		assertThat(engine.tiles()).isNotSameAs(engine.tiles());
	}

	@Test
	void everySpawnCanEscapeItsFirstBombAlongTheSafeArm() {
		for (int slot = 0; slot < GameConstants.MAX_PLAYERS; slot++) {
			GameEngine engine = EngineTestWorld.engine(4);
			PlayerState player = engine.players().get(slot);
			assertThat(engine.placeBomb(slot)).isTrue();
			boolean right = slot == 0 || slot == 3;
			engine.setDirection(slot, right ? com.bomberman.game.model.Direction.RIGHT
					: com.bomberman.game.model.Direction.LEFT);

			EngineTestWorld.stepTicks(engine, 91);

			assertThat(player.alive()).as("slot %s survives its first bomb", slot).isTrue();
			assertThat(player.lives()).as("slot %s takes no damage", slot).isEqualTo(GameConstants.LIVES);
		}
	}

	@Test
	void refusesToBuildAMatchWithFewerThanTwoPlayers() {
		assertThat(org.assertj.core.api.Assertions.catchThrowable(
				() -> new GameEngine(List.of(), 1L)))
			.isInstanceOf(IllegalArgumentException.class);
	}

}
