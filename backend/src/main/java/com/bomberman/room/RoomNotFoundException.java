package com.bomberman.room;

public class RoomNotFoundException extends RuntimeException {

	public RoomNotFoundException() {
		super("No room with that code.");
	}

}
