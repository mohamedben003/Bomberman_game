package com.bomberman.game;

import com.bomberman.game.model.Bomb;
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

	@Test
	void kicksAnAdjacentBombTowardTheOpponentAndStaysSafe() {
		GameEngine engine = soloWorld();
		PlayerState bot = engine.players().get(BOT_SLOT);
		PlayerState human = engine.players().get(1);
		bot.position(2.5, 1.5);
		assertThat(engine.placeBomb(BOT_SLOT)).isTrue();
		bot.enableKick();
		bot.position(1.5, 1.5);
		human.position(4.5, 1.5);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 20);

		assertThat(EngineTestWorld.tileAt(engine, 3, 1)).isEqualTo(Tile.BOMB);
		assertThat(EngineTestWorld.tileAt(engine, 2, 1)).isNotEqualTo(Tile.BOMB);

		run(engine, brain, 130);

		assertThat(human.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(bot.lives()).isEqualTo(GameConstants.LIVES);
		assertThat(bot.alive()).isTrue();
	}

	@Test
	void usesRemoteToDetonateEarlyWhenTheOpponentIsInTheBlast() {
		GameEngine engine = soloWorld();
		PlayerState bot = engine.players().get(BOT_SLOT);
		PlayerState human = engine.players().get(1);
		bot.position(2.5, 1.5);
		assertThat(engine.placeBomb(BOT_SLOT)).isTrue();
		bot.enableRemote();
		bot.position(1.5, 1.5);
		human.position(3.5, 1.5);
		BotBrain brain = new BotBrain(BOT_SLOT);

		run(engine, brain, 60);

		assertThat(human.lives()).isEqualTo(GameConstants.LIVES - 1);
		assertThat(bot.lives()).isEqualTo(GameConstants.LIVES);
		assertThat(bot.alive()).isTrue();
	}

	@Test
	void placesABombWhileAnotherIsActiveWithRemote() {
		GameEngine engine = soloWorld();
		PlayerState bot = engine.players().get(BOT_SLOT);
		EngineTestWorld.fill(engine, 2, 1, Tile.BLOCK);
		bot.enableRemote();
		bot.increaseMaxBombs();
		BotBrain brain = new BotBrain(BOT_SLOT);
		int maxBombsAlive = 0;

		for (int i = 0; i < 80 && !engine.finished(); i++) {
			brain.think(engine);
			engine.step(GameConstants.SERVER_TICK_MS);
			maxBombsAlive = Math.max(maxBombsAlive, engine.state().bombs().size());
		}

		assertThat(maxBombsAlive).isEqualTo(2);
	}

	@Test
	void placesBombsCentredInItsOwnCell() {
		GameEngine engine = soloWorld();
		PlayerState bot = engine.players().get(BOT_SLOT);
		EngineTestWorld.fill(engine, 6, 5, Tile.BLOCK);
		bot.position(5.15, 5.5);
		BotBrain brain = new BotBrain(BOT_SLOT);
		boolean placed = false;

		for (int i = 0; i < 40 && !placed && !engine.finished(); i++) {
			int before = engine.state().bombs().size();
			brain.think(engine);
			if (engine.state().bombs().size() > before) {
				Bomb bomb = engine.state().bombs().getLast();
				assertThat(bomb.cellX()).isEqualTo(bot.cellX());
				assertThat(bomb.cellY()).isEqualTo(bot.cellY());
				assertThat(Math.abs(bot.x() - (bomb.cellX() + 0.5))).isLessThanOrEqualTo(0.1);
				assertThat(Math.abs(bot.y() - (bomb.cellY() + 0.5))).isLessThanOrEqualTo(0.1);
				placed = true;
				break;
			}
			engine.step(GameConstants.SERVER_TICK_MS);
		}

		assertThat(placed).isTrue();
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
