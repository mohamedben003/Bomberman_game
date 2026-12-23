package com.bomberman.game;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.Participant;
import com.bomberman.game.model.PlayerState;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class BotBrainTest {

	private static final int BOT_SLOT = 0;

	@Test
	void walksNextToABlockAndDestroysItWithoutDying() {
		GameEngine engine = soloWorld();
		EngineTestWorld.fill(engine, 3, 1, Tile.BLOCK);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 220);

		assertThat(EngineTestWorld.tileAt(engine, 3, 1)).isNotEqualTo(Tile.BLOCK);
		assertThat(engine.players().get(BOT_SLOT).lives()).isEqualTo(GameConstants.LIVES);
	}

	@Test
	void collectsANearbyPowerUp() {
		GameEngine engine = soloWorld();
		EngineTestWorld.fill(engine, 3, 1, Tile.POWERUP_FLAME);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 120);

		assertThat(engine.players().get(BOT_SLOT).range()).isEqualTo(GameConstants.BASE_RANGE + 1);
	}

	@Test
	void neverBombsWhenNoEscapeCellExists() {
		GameEngine engine = soloWorld();
		// A pocket around the block: any bomb next to it traps the bot in its own blast.
		EngineTestWorld.fill(engine, 2, 2, Tile.WALL);
		EngineTestWorld.fill(engine, 1, 2, Tile.WALL);
		EngineTestWorld.fill(engine, 3, 1, Tile.BLOCK);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 250);

		assertThat(EngineTestWorld.tileAt(engine, 3, 1)).isEqualTo(Tile.BLOCK);
		assertThat(engine.players().get(BOT_SLOT).lives()).isEqualTo(GameConstants.LIVES);
		assertThat(engine.players().get(BOT_SLOT).alive()).isTrue();
	}

	@Test
	void bombsAnAdjacentOpponentAndEscapesTheBlast() {
		GameEngine engine = soloWorld();
		PlayerState human = engine.players().get(1);
		human.position(2.5, 1.5);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 120);

		assertThat(human.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(engine.players().get(BOT_SLOT).lives()).isEqualTo(GameConstants.LIVES);
		assertThat(engine.players().get(BOT_SLOT).alive()).isTrue();
	}

	private static GameEngine soloWorld() {
		List<PlayerState> players = List.of(
				new PlayerState(new Participant(UUID.randomUUID(), "Bot", BOT_SLOT, true),
						Corner.forSlot(BOT_SLOT)),
				new PlayerState(new Participant(UUID.randomUUID(), "Human", 1), Corner.forSlot(1)));
		return new GameEngine(new GameState(EngineTestWorld.floorMap(), new HashMap<>(), players));
	}

	private static void run(GameEngine engine, BotBrain brain, int ticks) {
		for (int i = 0; i < ticks && !engine.finished(); i++) {
			brain.think(engine);
			engine.step(GameConstants.SERVER_TICK_MS);
		}
	}

}
