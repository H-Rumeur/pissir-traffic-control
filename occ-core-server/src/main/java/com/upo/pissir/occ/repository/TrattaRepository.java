package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.Tratta;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TrattaRepository extends JpaRepository<Tratta, Long> {
    Optional<Tratta> findByCodiceTreno(String codiceTreno);
}
