package com.bomberman.persistence.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.util.UUID;

/** One player's outcome in one match. The database enforces one row per match and player. */
@Entity
@Table(name = "participations")
public class ParticipationEntity {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "match_id", nullable = false)
	private MatchEntity match;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "player_id", nullable = false)
	private PlayerEntity player;

	@Column(nullable = false, length = 16)
	private String corner;

	@Column(name = "remaining_lives", nullable = false)
	private int remainingLives;

	@Column(nullable = false, length = 16)
	private String result;

	protected ParticipationEntity() {
		// for JPA
	}

	public ParticipationEntity(MatchEntity match, PlayerEntity player, String corner, int remainingLives,
			String result) {
		this.match = match;
		this.player = player;
		this.corner = corner;
		this.remainingLives = remainingLives;
		this.result = result;
	}

	public UUID getId() {
		return id;
	}

	public MatchEntity getMatch() {
		return match;
	}

	public PlayerEntity getPlayer() {
		return player;
	}

	public String getCorner() {
		return corner;
	}

	public int getRemainingLives() {
		return remainingLives;
	}

	public String getResult() {
		return result;
	}

}
