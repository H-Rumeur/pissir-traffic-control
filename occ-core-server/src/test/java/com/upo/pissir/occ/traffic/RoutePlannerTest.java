package com.upo.pissir.occ.traffic;

import com.upo.pissir.common.Messages.Direzione;
import com.upo.pissir.occ.model.Collegamento;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.Tratta;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RoutePlannerTest {

    private final Stazione to = new Stazione("torino", "Torino", "TO", 4, 0, 0);
    private final Stazione vc = new Stazione("vercelli", "Vercelli", "VC", 2, 0, 0);
    private final Stazione no = new Stazione("novara", "Novara", "NO", 2, 0, 0);
    private final Stazione ge = new Stazione("genova", "Genova", "GE", 2, 0, 0);
    private final List<Collegamento> rete = List.of(new Collegamento(to, vc, 18, 80), new Collegamento(vc, no, 9, 23));

    @Test
    void ilRitornoPercorreLeFermateInOrdineInverso() {
        Tratta t = new Tratta("FR1", "Test", "FR", List.of(to, vc, no));
        assertEquals(List.of(to, vc, no), RoutePlanner.fermate(t, Direzione.ANDATA));
        assertEquals(List.of(no, vc, to), RoutePlanner.fermate(t, Direzione.RITORNO));
    }

    @Test
    void ilTempoDiPercorrenzaValeInEntrambiISensi() {
        assertEquals(18, RoutePlanner.tempo(rete, "torino", "vercelli"));
        assertEquals(18, RoutePlanner.tempo(rete, "vercelli", "torino"));
        assertEquals(RoutePlanner.TEMPO_DEFAULT_MIN, RoutePlanner.tempo(rete, "torino", "genova"));
    }

    @Test
    void durataTotaleComprendeLeSosteIntermedie() {
        // 18 + 9 di percorrenza + una sosta intermedia da 2 minuti a Vercelli
        assertEquals(29, RoutePlanner.durataTotale(List.of(to, vc, no), rete, 2));
    }

    @Test
    void validaUnaTrattaCorretta() {
        assertTrue(RoutePlanner.valida(List.of(to, vc, no), rete).isEmpty());
    }

    @Test
    void rifiutaFermateNonCollegateDuplicateOTroppoPoche() {
        assertFalse(RoutePlanner.valida(List.of(to, ge), rete).isEmpty(), "Torino e Genova non sono collegate");
        assertFalse(RoutePlanner.valida(List.of(to, vc, to), rete).isEmpty(), "stazione ripetuta");
        assertFalse(RoutePlanner.valida(List.of(to), rete).isEmpty(), "una sola fermata");
    }
}
