package com.bomberman.room;

import java.security.SecureRandom;
import java.util.Locale;

/**
 * Generates six-character room codes. The alphabet drops characters that look alike
 * (I, L, O, 0, 1) so a code is easy to read and to say out loud.
 */
public final class RoomCode {

	public static final int LENGTH = 6;

	private static final char[] ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789".toCharArray();
	private static final SecureRandom RANDOM = new SecureRandom();

	private RoomCode() {
	}

	public static String generate() {
		StringBuilder code = new StringBuilder(LENGTH);
		for (int i = 0; i < LENGTH; i++) {
			code.append(ALPHABET[RANDOM.nextInt(ALPHABET.length)]);
		}
		return code.toString();
	}

	/** Trims and upper-cases a user-typed code. Returns {@code null} for a blank value. */
	public static String normalize(String raw) {
		if (raw == null) {
			return null;
		}
		String trimmed = raw.strip().toUpperCase(Locale.ROOT);
		return trimmed.isEmpty() ? null : trimmed;
	}

	/** True when the normalized code has the documented length and alphabet. */
	public static boolean isValid(String code) {
		if (code == null || code.length() != LENGTH) {
			return false;
		}
		for (int i = 0; i < code.length(); i++) {
			char value = code.charAt(i);
			boolean allowed = false;
			for (char candidate : ALPHABET) {
				if (candidate == value) {
					allowed = true;
					break;
				}
			}
			if (!allowed) {
				return false;
			}
		}
		return true;
	}

}
