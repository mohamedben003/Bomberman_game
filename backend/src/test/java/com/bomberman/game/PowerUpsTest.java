package com.bomberman.game;

import com.bomberman.game.model.Direction;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class PowerUpsTest {

	@Test
	void pickupsReachTheHudAndOnlyShieldExpires() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState p = engine.players().getFirst();
		for (Tile tile : new Tile[] { Tile.POWERUP_KICK, Tile.POWERUP_REMOTE, Tile.POWERUP_SHIELD }) {
			engine.state().setTile(engine.state().cellAt(p.cellX(), p.cellY()), tile);
			assertThat(engine.step(33).tilesChanged()).isTrue();
		}
		var stats = engine.snapshot().players().getFirst();
		assertThat(stats.kick() && stats.remote()).isTrue();
		assertThat(stats.shieldSeconds()).isEqualTo(5);
		for (int i = 0; i < 152; i++) engine.step(33);
		stats = engine.snapshot().players().getFirst();
		assertThat(stats.shieldSeconds()).isZero();
		assertThat(stats.kick() && stats.remote()).isTrue();
	}

	@Test
	void kickPushesAnAdjacentBombOneCell() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		PlayerState other = engine.players().get(1);
		player.position(4.5, 5.5);
		other.position(5.5, 5.5);
		player.enableKick();
		engine.placeBomb(1);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);

		engine.setDirection(0, Direction.RIGHT);
		boolean tilesChanged = false;
		for (int i = 0; i < 4; i++) {
			tilesChanged |= engine.step(GameConstants.SERVER_TICK_MS).tilesChanged();
		}

		assertThat(tilesChanged).isTrue();
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.BOMB);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isNotEqualTo(Tile.BOMB);
		assertThat(engine.state().bombAt(6, 5)).isNotNull();
		assertThat(engine.state().bombAt(5, 5)).isNull();
	}

	@Test
	void kickDoesNothingWhenTheCellBeyondIsBlocked() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		PlayerState other = engine.players().get(1);
		player.position(4.5, 5.5);
		other.position(5.5, 5.5);
		player.enableKick();
		EngineTestWorld.fill(engine, 6, 5, Tile.WALL);
		engine.placeBomb(1);

		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 10);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.WALL);
		assertThat(player.x()).isLessThan(5.0);
	}

	@Test
	void kickDoesNotPushABombOntoAnotherPlayer() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		PlayerState other = engine.players().get(1);
		player.position(4.5, 5.5);
		other.position(5.5, 5.5);
		player.enableKick();
		engine.placeBomb(1);
		other.position(6.5, 5.5);

		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 4);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(EngineTestWorld.tileAt(engine, 6, 5)).isEqualTo(Tile.FLOOR);
		assertThat(player.x()).isLessThan(5.0);
	}

	@Test
	void withoutKickAnAdjacentBombBlocksThePlayer() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		PlayerState other = engine.players().get(1);
		player.position(4.5, 5.5);
		other.position(5.5, 5.5);
		engine.placeBomb(1);

		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 10);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(player.x()).isLessThan(5.0);
	}

	@Test
	void shieldGivesFiveSecondsOfInvulnerability() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.POWERUP_SHIELD);

		engine.step(GameConstants.SERVER_TICK_MS);
		long collectedAt = engine.elapsedMs();

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLOOR);
		assertThat(player.invulnerable(collectedAt)).isTrue();
		assertThat(player.invulnerable(collectedAt + GameConstants.SHIELD_MS - 100)).isTrue();
		assertThat(player.invulnerable(collectedAt + GameConstants.SHIELD_MS)).isFalse();

		EngineTestWorld.fill(engine, 5, 5, Tile.FLAME);
		engine.step(GameConstants.SERVER_TICK_MS);
		assertThat(player.lives()).isEqualTo(GameConstants.LIVES);
	}

	@Test
	void remotePlacesBombsWhileUnderTheCapAndDetonatesAtTheCap() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.POWERUP_REMOTE);

		engine.step(GameConstants.SERVER_TICK_MS);
		player.increaseMaxBombs();
		assertThat(engine.placeBomb(0)).isTrue();
		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 16);
		engine.stop(0);
		assertThat(engine.placeBomb(0)).isTrue();

		assertThat(player.activeBombs()).isEqualTo(2);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(EngineTestWorld.tileAt(engine, 7, 5)).isEqualTo(Tile.BOMB);

		assertThat(engine.placeBomb(0)).isTrue();
		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLAME);
		assertThat(EngineTestWorld.tileAt(engine, 7, 5)).isEqualTo(Tile.BOMB);
		assertThat(player.activeBombs()).isOne();
	}

	@Test
	void remoteDetonatesTheOldestBombOnTheNextStep() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		EngineTestWorld.fill(engine, 5, 5, Tile.POWERUP_REMOTE);

		engine.step(GameConstants.SERVER_TICK_MS);
		assertThat(player.hasRemote()).isTrue();

		assertThat(engine.placeBomb(0)).isTrue();
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
		assertThat(engine.placeBomb(0)).isTrue();
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.FLAME);
		assertThat(player.activeBombs()).isZero();
	}

}
