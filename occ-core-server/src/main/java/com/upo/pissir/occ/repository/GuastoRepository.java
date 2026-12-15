package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.Guasto;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoGuasto;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GuastoRepository extends JpaRepository<Guasto, Long> {
    List<Guasto> findByStazioneAndStatoNot(Stazione stazione, StatoGuasto stato);
    List<Guasto> findByStatoNotOrderByApertoIlDesc(StatoGuasto stato);
    List<Guasto> findTop100ByOrderByApertoIlDesc();
    List<Guasto> findByStato(StatoGuasto stato);
}
