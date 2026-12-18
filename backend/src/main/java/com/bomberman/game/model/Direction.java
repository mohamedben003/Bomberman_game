package com.bomberman.game.model;

/** Four-directional movement only; no diagonals. */
public enum Direction {

	UP(0, -1),
	DOWN(0, 1),
	LEFT(-1, 0),
	RIGHT(1, 0);

	private final int dx;
	private final int dy;

	Direction(int dx, int dy) {
		this.dx = dx;
		this.dy = dy;
	}

	public int dx() {
		return dx;
	}

	public int dy() {
		return dy;
	}

	public boolean horizontal() {
		return dx != 0;
	}

	public static Direction fromWire(String value) {
		if (value == null) {
			return null;
		}
		for (Direction direction : values()) {
			if (direction.name().equals(value)) {
				return direction;
			}
		}
		return null;
	}

}
