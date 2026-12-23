package com.bomberman.game;

import com.bomberman.game.model.Direction;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PowerUpEffectsTest {

	private GameEngine collect(Tile pickup) {
		GameEngine engine = EngineTestWorld.engine(2);
		engine.players().getFirst().position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, pickup);
		engine.step(GameConstants.SERVER_TICK_MS);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLOOR);
		return engine;
	}

	@Test
	void bombAllowsTwoSimultaneousBombsOnDifferentTiles() {
		GameEngine engine = collect(Tile.POWERUP_BOMB);
		assertThat(engine.placeBomb(0)).isTrue();
		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 10);
		assertThat(engine.placeBomb(0)).isTrue();
		assertThat(engine.snapshot().players().getFirst().activeBombs()).isEqualTo(2);
	}

	@Test
	void flameExtendsTheNextBlastByOneTile() {
		GameEngine engine = collect(Tile.POWERUP_FLAME);
		assertThat(engine.placeBomb(0)).isTrue();
		engine.step(GameConstants.BOMB_FUSE_MS);
		assertThat(EngineTestWorld.tileAt(engine, 7, 5)).isEqualTo(Tile.FLAME);
		assertThat(EngineTestWorld.tileAt(engine, 8, 5)).isEqualTo(Tile.FLOOR);
	}

	@Test
	void speedChangesDistanceTravelledAndStopsAtTheCap() {
		GameEngine engine = collect(Tile.POWERUP_SPEED);
		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 10);
		var player = engine.snapshot().players().getFirst();
		assertThat(player.speed()).isCloseTo(4.1, within(0.001));
		assertThat(player.x()).isCloseTo(5.5 + 4.1 * 0.33, within(0.001));
		engine.stop(0);
		for (int i = 0; i < 3; i++) {
			EngineTestWorld.fill(engine, 6, 5, Tile.POWERUP_SPEED);
			engine.step(GameConstants.SERVER_TICK_MS);
		}
		assertThat(engine.snapshot().players().getFirst().speed()).isCloseTo(5.3, within(0.001));
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLOOR);
	}
}
