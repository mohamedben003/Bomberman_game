package com.bomberman.game;

import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class BombsTest {

	@Test
	void explodesExactlyOnTheThreeSecondFuse() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		assertThat(engine.placeBomb(0)).isTrue();

		EngineTestWorld.stepTicks(engine, 90);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(player.activeBombs()).isOne();

		EngineTestWorld.stepTicks(engine, 1);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLAME);
		assertThat(player.activeBombs()).isZero();
	}

	@Test
	void flamesStopAtWallsAndDoNotDamageThem() {
		GameEngine engine = EngineTestWorld.engine(2);
		EngineTestWorld.fill(engine, 5, 4, Tile.WALL);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		engine.placeBomb(0);

		EngineTestWorld.stepTicks(engine, 91);

		assertThat(EngineTestWorld.tileAt(engine, 5, 4)).isEqualTo(Tile.WALL);
		assertThat(EngineTestWorld.tileAt(engine, 5, 3)).isNotEqualTo(Tile.FLAME);
	}

	@Test
	void destroysOnlyTheFirstBlockInEachDirection() {
		GameEngine engine = EngineTestWorld.engine(2);
		EngineTestWorld.fill(engine, 6, 5, Tile.BLOCK);
		EngineTestWorld.fill(engine, 7, 5, Tile.BLOCK);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		player.increaseRange();
		engine.placeBomb(0);

		EngineTestWorld.stepTicks(engine, 91);

		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLAME);
		assertThat(EngineTestWorld.tileAt(engine, 7, 5)).isEqualTo(Tile.BLOCK);
	}

	@Test
	void chainsAdjacentBombsInTheSameTickAndOnlyOnce() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState first = engine.players().get(0);
		PlayerState second = engine.players().get(1);
		first.position(5.5, 5.5);
		second.position(6.5, 5.5);
		assertThat(engine.placeBomb(0)).isTrue();
		assertThat(engine.placeBomb(1)).isTrue();

		EngineTestWorld.stepTicks(engine, 91);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLAME);
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLAME);
		assertThat(first.activeBombs()).isZero();
		assertThat(second.activeBombs()).isZero();
	}

	@Test
	void revealsAHiddenPowerUpOnlyAfterTheFlameExpires() {
		int[] tiles = EngineTestWorld.floorMap();
		EngineTestWorld.fillAt(tiles, 6, 5, Tile.BLOCK);
		Map<Integer, Integer> hidden = new HashMap<>();
		hidden.put(6 * 1 + 5 * GameConstants.COLS, Tile.POWERUP_FLAME.code());
		GameEngine engine = EngineTestWorld.engine(tiles, hidden, 2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		engine.placeBomb(0);

		EngineTestWorld.stepTicks(engine, 91);
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLAME);

		EngineTestWorld.stepTicks(engine, 16);

		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.POWERUP_FLAME);
	}

	@Test
	void blowingUpAPowerUpLeavesAFlameAndNoPickup() {
		GameEngine engine = EngineTestWorld.engine(2);
		EngineTestWorld.fill(engine, 6, 5, Tile.POWERUP_SPEED);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		engine.placeBomb(0);

		EngineTestWorld.stepTicks(engine, 91);

		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLAME);
	}

	@Test
	void collectsPowerUpsOnceAndHonoursTheCaps() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.POWERUP_BOMB);
		EngineTestWorld.fill(engine, 6, 5, Tile.POWERUP_FLAME);

		engine.step(GameConstants.SERVER_TICK_MS);
		assertThat(player.maxBombs()).isEqualTo(GameConstants.BASE_BOMBS + 1);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLOOR);

		engine.setDirection(0, com.bomberman.game.model.Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 10);
		assertThat(player.range()).isEqualTo(GameConstants.BASE_RANGE + 1);

		for (int i = 0; i < 20; i++) {
			player.increaseMaxBombs();
			player.increaseRange();
			player.increaseSpeed();
		}
		assertThat(player.maxBombs()).isEqualTo(GameConstants.MAX_BOMBS);
		assertThat(player.range()).isEqualTo(GameConstants.MAX_RANGE);
		assertThat(player.speedLevel()).isEqualTo(GameConstants.MAX_SPEED_LEVEL);
	}

}
