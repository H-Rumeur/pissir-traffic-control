package com.upo.pissir.occ.repository;

import com.upo.pissir.occ.model.Transito;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface TransitoRepository extends JpaRepository<Transito, Long> {

    boolean existsByEventoId(String eventoId);

    List<Transito> findByCodiceTrenoAndTimestampEventoGreaterThanEqualOrderByTimestampEventoAsc(String codiceTreno, Instant da);

    @Query("""
            select t from Transito t
            where (:treno is null or t.codiceTreno = :treno)
              and (:stazione is null or t.stazione = :stazione)
              and (:tipo is null or t.tipo = :tipo)
            order by t.timestampEvento desc""")
    List<Transito> cerca(@Param("treno") String treno, @Param("stazione") String stazione,
                         @Param("tipo") String tipo, Pageable pagina);

    long countByTimestampEventoGreaterThanEqual(Instant da);
}
