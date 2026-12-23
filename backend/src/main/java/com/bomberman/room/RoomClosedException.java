package com.bomberman.room;

public class RoomClosedException extends RuntimeException {

	public RoomClosedException() {
		super("That room is not accepting players.");
	}

}
