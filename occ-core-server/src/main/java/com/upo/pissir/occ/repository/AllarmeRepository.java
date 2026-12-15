package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.Allarme;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AllarmeRepository extends JpaRepository<Allarme, Long> {
    Optional<Allarme> findFirstByChiaveAndAttivoTrue(String chiave);
    List<Allarme> findByAttivoTrueOrderByCreatoIlDesc();
    List<Allarme> findTop100ByOrderByCreatoIlDesc();
    List<Allarme> findByAttivoTrueAndChiaveStartingWith(String prefisso);
}
