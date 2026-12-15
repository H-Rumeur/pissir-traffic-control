package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.StatoTreno;
import com.upo.pissir.occ.model.Treno;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface TrenoRepository extends JpaRepository<Treno, Long> {
    Optional<Treno> findByCodiceTreno(String codiceTreno);
    List<Treno> findByStato(StatoTreno stato);
}
