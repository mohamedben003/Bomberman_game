package com.bomberman.game;

import com.bomberman.game.model.Direction;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MovementTest {

	@Test
	void movesAlivePlayersAtTheDocumentedSpeed() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		engine.setDirection(0, Direction.RIGHT);

		EngineTestWorld.stepTicks(engine, 10);

		assertThat(player.x()).isCloseTo(5.5 + 10 * GameConstants.BASE_SPEED * 0.033, within(0.02));
		assertThat(player.y()).isEqualTo(5.5);
		assertThat(player.direction()).isEqualTo(Direction.RIGHT);
		assertThat(player.moving()).isTrue();
	}

	@Test
	void stopsAtTheIndestructibleBorder() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(1.5, 1.5);
		engine.setDirection(0, Direction.LEFT);

		EngineTestWorld.stepTicks(engine, 60);

		assertThat(player.x()).isGreaterThanOrEqualTo(1.0 + GameConstants.PLAYER_HITBOX_HALF - 0.001);
		assertThat(player.moving()).isFalse();
	}

	@Test
	void blocksCannotBeWalkedThroughEvenWithALargeDelta() {
		GameEngine engine = EngineTestWorld.engine(2);
		EngineTestWorld.fill(engine, 2, 1, Tile.BLOCK);
		PlayerState player = engine.players().getFirst();
		player.position(1.5, 1.5);
		engine.setDirection(0, Direction.RIGHT);

		engine.step(1_000);

		assertThat(player.x() + GameConstants.PLAYER_HITBOX_HALF).isLessThanOrEqualTo(2.0 + 1e-9);
	}

	@Test
	void slidesTowardTheLaneCentreWhenATurnIsBlocked() {
		GameEngine engine = EngineTestWorld.engine(2);
		EngineTestWorld.fill(engine, 2, 1, Tile.WALL);
		PlayerState player = engine.players().getFirst();
		player.position(1.65, 1.52);
		engine.setDirection(0, Direction.RIGHT);

		engine.step(GameConstants.SERVER_TICK_MS);

		assertThat(player.y()).isCloseTo(1.5, within(0.001));
		assertThat(player.x()).isEqualTo(1.65);
	}

	@Test
	void theOwnersBombIsPassableOnlyUntilTheyLeaveIt() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState player = engine.players().getFirst();
		player.position(5.5, 5.5);
		assertThat(engine.placeBomb(0)).isTrue();

		engine.setDirection(0, Direction.RIGHT);
		EngineTestWorld.stepTicks(engine, 12);
		assertThat(player.x()).isGreaterThan(6.0 + GameConstants.PLAYER_HITBOX_HALF);

		engine.setDirection(0, Direction.LEFT);
		EngineTestWorld.stepTicks(engine, 12);

		assertThat(player.x()).isGreaterThanOrEqualTo(6.0 + GameConstants.PLAYER_HITBOX_HALF - 0.001);
		assertThat(EngineTestWorld.tileAt(engine, 5, 5)).isEqualTo(Tile.BOMB);
	}

	@Test
	void playersMayShareATile() {
		GameEngine engine = EngineTestWorld.engine(2);
		PlayerState first = engine.players().get(0);
		PlayerState second = engine.players().get(1);
		first.position(5.5, 5.5);
		second.position(5.5, 5.5);
		engine.setDirection(0, Direction.RIGHT);
		engine.setDirection(1, Direction.RIGHT);

		EngineTestWorld.stepTicks(engine, 3);

		assertThat(first.x()).isEqualTo(second.x());
	}

	private static org.assertj.core.data.Offset<Double> within(double value) {
		return org.assertj.core.data.Offset.offset(value);
	}

}
