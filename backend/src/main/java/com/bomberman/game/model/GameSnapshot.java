package com.bomberman.game.model;

import java.util.List;

/** Snapshot of one authoritative tick. Identical for every player in the match. */
public record GameSnapshot(int tick, List<PlayerSnapshot> players) {

}
