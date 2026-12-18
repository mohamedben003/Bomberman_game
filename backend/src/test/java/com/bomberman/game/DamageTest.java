package com.bomberman.game;

import com.bomberman.game.model.Direction;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class DamageTest {

	@Test
	void overlappingFlamesRemoveExactlyOneLife() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);
		EngineTestWorld.fill(engine, 6, 5, Tile.FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(player.lives()).isEqualTo(GameConstants.LIVES - 1);
	}

	@Test
	void invulnerabilityBlocksFurtherHitsForTwoSeconds() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);
		player.position(5.5, 5.5);
		EngineTestWorld.stepTicks(engine, 30);

		assertThat(player.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(engine.snapshot().players().getFirst().invulnerable()).isTrue();
	}

	@Test
	void respawnsAtTheCornerOrTheNearestFreeFloorCell() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		EngineTestWorld.fill(engine, 1, 1, Tile.BLOCK);
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(player.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(EngineTestWorld.tileAt(engine, player.cellX(), player.cellY())).isEqualTo(Tile.FLOOR);
		assertThat(player.x() != 5.5 || player.y() != 5.5).isTrue();
	}

	@Test
	void upgradesSurviveLosingALifeAndRespawning() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.increaseMaxBombs();
		player.increaseMaxBombs();
		player.increaseRange();
		player.increaseSpeed();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(player.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(player.maxBombs()).isEqualTo(3);
		assertThat(player.range()).isEqualTo(2);
		assertThat(player.speedLevel()).isOne();
		assertThat(player.invulnerable(engine.elapsedMs())).isTrue();
	}

	@Test
	void eliminatesAtZeroLivesAndFreezesTheBody() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);

		for (int hit = 0; hit < GameConstants.LIVES; hit++) {
			player.invulnerableUntil(0);
			player.position(5.5, 5.5);
			engine.step(GameConstants.SERVER_TICK_MS);
		}

		assertThat(player.alive()).isFalse();
		assertThat(player.lives()).isZero();
		double x = player.x();
		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 5);
		assertThat(player.x()).isEqualTo(x);
	}

}
