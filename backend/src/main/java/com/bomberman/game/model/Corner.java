package com.bomberman.game.model;

/**
 * Spawn corners. Slots are assigned in join order at match start:
 * {@code 0=TOP_LEFT, 1=BOTTOM_RIGHT, 2=TOP_RIGHT, 3=BOTTOM_LEFT}.
 */
public enum Corner {

	TOP_LEFT(1, 1),
	BOTTOM_RIGHT(13, 11),
	TOP_RIGHT(13, 1),
	BOTTOM_LEFT(1, 11);

	private final int cellX;
	private final int cellY;

	Corner(int cellX, int cellY) {
		this.cellX = cellX;
		this.cellY = cellY;
	}

	public int cellX() {
		return cellX;
	}

	public int cellY() {
		return cellY;
	}

	public double spawnX() {
		return cellX + 0.5;
	}

	public double spawnY() {
		return cellY + 0.5;
	}

	public static Corner forSlot(int slot) {
		return switch (slot) {
			case 0 -> TOP_LEFT;
			case 1 -> BOTTOM_RIGHT;
			case 2 -> TOP_RIGHT;
			case 3 -> BOTTOM_LEFT;
			default -> throw new IllegalArgumentException("Slot must be 0..3: " + slot);
		};
	}

}
