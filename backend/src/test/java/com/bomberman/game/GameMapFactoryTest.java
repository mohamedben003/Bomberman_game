package com.bomberman.game;

import com.bomberman.game.model.Corner;
import com.bomberman.game.model.GeneratedMap;
import com.bomberman.game.model.Tile;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class GameMapFactoryTest {

	@Test
	void producesTheDocumentedDimensions() {
		GeneratedMap map = GameMapFactory.generate(7L);

		assertThat(map.tiles()).hasSize(GameConstants.COLS * GameConstants.ROWS);
		assertThat(GameConstants.COLS).isEqualTo(15);
		assertThat(GameConstants.ROWS).isEqualTo(13);
	}

	@Test
	void isDeterministicForTheSameSeed() {
		GeneratedMap first = GameMapFactory.generate(42L);
		GeneratedMap second = GameMapFactory.generate(42L);
		GeneratedMap other = GameMapFactory.generate(43L);

		assertThat(first.tiles()).containsExactly(second.tiles());
		assertThat(first.hiddenPowerUps()).isEqualTo(second.hiddenPowerUps());
		assertThat(first.tiles()).isNotEqualTo(other.tiles());
	}

	@Test
	void keepsTheBorderAndPillarsWalled() {
		GeneratedMap map = GameMapFactory.generate(11L);

		for (int x = 0; x < GameConstants.COLS; x++) {
			assertThat(tile(map, x, 0)).isEqualTo(Tile.WALL);
			assertThat(tile(map, x, GameConstants.ROWS - 1)).isEqualTo(Tile.WALL);
		}
		for (int y = 0; y < GameConstants.ROWS; y++) {
			assertThat(tile(map, 0, y)).isEqualTo(Tile.WALL);
			assertThat(tile(map, GameConstants.COLS - 1, y)).isEqualTo(Tile.WALL);
		}
		for (int y = 2; y < GameConstants.ROWS - 1; y += 2) {
			for (int x = 2; x < GameConstants.COLS - 1; x += 2) {
				assertThat(tile(map, x, y)).isEqualTo(Tile.WALL);
			}
		}
	}

	@Test
	void leavesEverySpawnAndItsThreeCellArmClear() {
		GeneratedMap map = GameMapFactory.generate(3L);

		for (Corner corner : Corner.values()) {
			int sx = corner.cellX();
			int sy = corner.cellY();
			int stepX = sx < GameConstants.COLS / 2 ? 1 : -1;
			int stepY = sy < GameConstants.ROWS / 2 ? 1 : -1;
			for (int i = 0; i <= GameConstants.SAFE_ZONE_ARM; i++) {
				assertThat(tile(map, sx + stepX * i, sy)).isEqualTo(Tile.FLOOR);
				assertThat(tile(map, sx, sy + stepY * i)).isEqualTo(Tile.FLOOR);
			}
		}
	}

	@Test
	void hidesAllSixPowerUpTypesAcrossEnoughBlocks() {
		GeneratedMap map = GameMapFactory.generate(19L);

		long blocks = 0;
		for (int code : map.tiles()) {
			if (code == Tile.BLOCK.code()) {
				blocks++;
			}
		}
		assertThat(blocks).isGreaterThanOrEqualTo(GameConstants.MIN_BLOCKS);
		assertThat(map.hiddenPowerUps()).hasSizeGreaterThanOrEqualTo(18);
		assertThat(map.hiddenPowerUps().values())
			.contains(Tile.POWERUP_BOMB.code(), Tile.POWERUP_FLAME.code(), Tile.POWERUP_SPEED.code(),
					Tile.POWERUP_KICK.code(), Tile.POWERUP_SHIELD.code(), Tile.POWERUP_REMOTE.code());

		for (Map.Entry<Integer, Integer> entry : map.hiddenPowerUps().entrySet()) {
			assertThat(map.tiles()[entry.getKey()]).isEqualTo(Tile.BLOCK.code());
		}
	}

	private static Tile tile(GeneratedMap map, int x, int y) {
		return Tile.fromCode(map.tiles()[y * GameConstants.COLS + x]);
	}

}
