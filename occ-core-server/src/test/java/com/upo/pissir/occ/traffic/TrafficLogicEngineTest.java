package com.upo.pissir.occ.traffic;

import com.upo.pissir.common.Messages.Esito;
import com.upo.pissir.common.Messages.NextStationRequest;
import com.upo.pissir.common.Messages.NextStationResponse;
import com.upo.pissir.occ.alert.AlertService;
import com.upo.pissir.occ.config.OccProperties;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.core.StateExecutor;
import com.upo.pissir.occ.model.Collegamento;
import com.upo.pissir.occ.model.Stazione;
import com.upo.pissir.occ.model.StatoTreno;
import com.upo.pissir.occ.model.Tratta;
import com.upo.pissir.occ.model.Treno;
import com.upo.pissir.occ.mqtt.MqttGateway;
import com.upo.pissir.occ.repository.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Logica "prossima stazione" della centrale, con repository simulati (nessun DB né broker). */
class TrafficLogicEngineTest {

    private final TrenoRepository treni = mock(TrenoRepository.class);
    private final TrattaRepository tratte = mock(TrattaRepository.class);
    private final CollegamentoRepository collegamenti = mock(CollegamentoRepository.class);
    private TrafficLogicEngine engine;

    private final Stazione to = new Stazione("torino", "Torino", "TO", 4, 0, 0);
    private final Stazione vc = new Stazione("vercelli", "Vercelli", "VC", 2, 0, 0);
    private final Stazione no = new Stazione("novara", "Novara", "NO", 2, 0, 0);

    @BeforeEach
    void setUp() {
        OccProperties props = new OccProperties(null, new OccProperties.Simulazione(1000, 2),
                new OccProperties.Monitoraggio(10, 60, 5, 3), new OccProperties.Riparazione(15),
                new OccProperties.Sicurezza(8), List.of());
        engine = new TrafficLogicEngine(treni, mock(StazioneRepository.class), tratte, collegamenti,
                mock(TransitoRepository.class), mock(MqttGateway.class), mock(AlertService.class),
                mock(LiveEventBus.class), mock(StateExecutor.class), props);
        when(tratte.findByCodiceTreno("FR1")).thenReturn(Optional.of(new Tratta("FR1", "Test", "FR", List.of(to, vc, no))));
        when(collegamenti.findAll()).thenReturn(List.of(new Collegamento(to, vc, 18, 80), new Collegamento(vc, no, 9, 23)));
        when(treni.findByCodiceTreno("FR1")).thenReturn(Optional.of(new Treno("FR1")));
    }

    private NextStationResponse chiedi(String stazione, String direzione) {
        return engine.calcolaRisposta(new NextStationRequest("r1", stazione, "FR1", direzione, 0));
    }

    @Test
    void andataDaTorinoProseguePerVercelliConIlTempoDelCollegamento() {
        NextStationResponse r = chiedi("torino", "ANDATA");
        assertEquals(Esito.OK, r.esito());
        assertEquals("vercelli", r.prossimaStazione());
        assertEquals(18, r.tempoPercorrenzaMin());
        assertEquals("r1", r.richiestaId(), "la risposta deve riportare l'id della richiesta");
    }

    @Test
    void alRitornoLaSequenzaEInvertita() {
        NextStationResponse r = chiedi("novara", "RITORNO");
        assertEquals("vercelli", r.prossimaStazione());
        assertEquals(9, r.tempoPercorrenzaMin());
    }

    @Test
    void ultimaFermataECapolinea() {
        assertEquals(Esito.CAPOLINEA, chiedi("novara", "ANDATA").esito());
        assertEquals(Esito.CAPOLINEA, chiedi("torino", "RITORNO").esito());
    }

    @Test
    void stazioneNonPrevistaDallaTratta() {
        assertEquals(Esito.FUORI_ROTTA, chiedi("genova", "ANDATA").esito());
    }

    @Test
    void trenoSoppressoNonRiparte() {
        Treno t = new Treno("FR1");
        t.setStato(StatoTreno.SOPPRESSO);
        when(treni.findByCodiceTreno("FR1")).thenReturn(Optional.of(t));
        assertEquals(Esito.SOPPRESSO, chiedi("torino", "ANDATA").esito());
    }

    @Test
    void trenoSenzaTrattaESconosciuto() {
        when(tratte.findByCodiceTreno("FR1")).thenReturn(Optional.empty());
        assertEquals(Esito.SCONOSCIUTO, chiedi("torino", "ANDATA").esito());
    }
}
