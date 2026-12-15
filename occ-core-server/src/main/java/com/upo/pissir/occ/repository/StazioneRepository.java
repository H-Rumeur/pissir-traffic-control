package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.Stazione;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface StazioneRepository extends JpaRepository<Stazione, Long> {
    Optional<Stazione> findByNome(String nome);
}
