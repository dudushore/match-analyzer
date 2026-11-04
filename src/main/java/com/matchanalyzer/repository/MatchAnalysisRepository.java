package com.matchanalyzer.repository;

import com.matchanalyzer.model.MatchAnalysis;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public interface MatchAnalysisRepository extends JpaRepository<MatchAnalysis, UUID> {
}

