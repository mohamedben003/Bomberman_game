package com.bomberman.persistence.repository;

import com.bomberman.persistence.entity.ParticipationEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ParticipationRepository extends JpaRepository<ParticipationEntity, UUID> {

	List<ParticipationEntity> findByMatchId(UUID matchId);

}
