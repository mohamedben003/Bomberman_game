package com.bomberman.game.model;

import java.util.Map;

/**
 * Output of {@code GameMapFactory}. The hidden power-up map is engine-private: it is only revealed
 * to clients when the hiding block is destroyed and its flame expires.
 */
public record GeneratedMap(int[] tiles, Map<Integer, Integer> hiddenPowerUps) {

}
