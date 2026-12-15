package com.upo.pissir.occ.api;

import com.upo.pissir.occ.api.Viste.*;
import com.upo.pissir.occ.auth.RuoliRichiesti;
import com.upo.pissir.occ.auth.Sessione;
import com.upo.pissir.occ.core.LiveEventBus;
import com.upo.pissir.occ.core.StateExecutor;
import com.upo.pissir.occ.fault.FaultManager;
import com.upo.pissir.occ.model.Ruolo;
import com.upo.pissir.occ.alert.AlertService;
import com.upo.pissir.occ.traffic.TrafficLogicEngine;
import com.upo.pissir.occ.traffic.TrattaService;
import com.upo.pissir.occ.traffic.TrattaService.DatiTratta;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;

/**
 * API REST della centrale operativa. Tutti gli endpoint richiedono un utente autenticato; quelli
 * annotati con {@link RuoliRichiesti} sono riservati al ruolo indicato.
 */
@RestController
@RequestMapping("/api")
public class TrafficoController {

    public record RichiestaGuasto(String tipo, String descrizione) {}

    public record RichiestaIntervento(String squadra, String note) {}

    private final VistaService viste;
    private final StateExecutor executor;
    private final TrafficLogicEngine traffico;
    private final TrattaService tratte;
    private final FaultManager guasti;
    private final AlertService allarmi;
    private final LiveEventBus live;

    public TrafficoController(VistaService viste, StateExecutor executor, TrafficLogicEngine traffico, TrattaService tratte,
                              FaultManager guasti, AlertService allarmi, LiveEventBus live) {
        this.viste = viste;
        this.executor = executor;
        this.traffico = traffico;
        this.tratte = tratte;
        this.guasti = guasti;
        this.allarmi = allarmi;
        this.live = live;
    }

    // ---------------------------------------------------------------- situazione corrente

    /** Istantanea completa: KPI, stazioni, collegamenti, treni con previsioni, allarmi attivi. */
    @GetMapping("/stato")
    public StatoSistema stato() {
        return viste.stato();
    }

    /** Flusso Server-Sent Events con gli eventi della rete in tempo reale. */
    @GetMapping(path = "/eventi", produces = "text/event-stream")
    public SseEmitter eventi() {
        return live.registra();
    }

    // ---------------------------------------------------------------- treni

    @GetMapping("/treni/{codice}")
    public TrenoDettaglio treno(@PathVariable String codice) {
        return viste.dettaglioTreno(codice.toUpperCase());
    }

    @PostMapping("/treni/{codice}/sopprimi")
    @RuoliRichiesti(Ruolo.ADMIN)
    public ResponseEntity<Void> sopprimi(@PathVariable String codice, @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        executor.call(() -> traffico.sopprimi(codice.toUpperCase(), s.username()));
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/treni/{codice}/riattiva")
    @RuoliRichiesti(Ruolo.ADMIN)
    public ResponseEntity<Void> riattiva(@PathVariable String codice, @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        executor.call(() -> traffico.riattiva(codice.toUpperCase(), s.username()));
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- stazioni

    /** Stato della stazione, treni attesi in ingresso/uscita, transiti recenti, guasti. */
    @GetMapping("/stazioni/{nome}")
    public StazioneDettaglio stazione(@PathVariable String nome) {
        return viste.dettaglioStazione(nome.toLowerCase());
    }

    /** Solo per dimostrazione: il nodo stazione simula un guasto permanente e lo segnala. */
    @PostMapping("/stazioni/{nome}/simula-guasto")
    @RuoliRichiesti(Ruolo.ADMIN)
    public ResponseEntity<Void> simulaGuasto(@PathVariable String nome, @RequestBody RichiestaGuasto r) {
        String tipo = r.tipo() == null || r.tipo().isBlank() ? "GUASTO_BINARIO" : r.tipo();
        executor.call(() -> { guasti.simulaGuasto(nome.toLowerCase(), tipo, r.descrizione()); return null; });
        return ResponseEntity.accepted().build();
    }

    // ---------------------------------------------------------------- tratte

    @GetMapping("/tratte")
    public List<TrattaVista> tratte() {
        return viste.tratte();
    }

    @PostMapping("/tratte")
    @RuoliRichiesti(Ruolo.ADMIN)
    public TrattaVista creaTratta(@RequestBody DatiTratta d, @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        long id = executor.call(() -> tratte.crea(d, s.username()).getId());
        return viste.tratta(id);
    }

    @PutMapping("/tratte/{id}")
    @RuoliRichiesti(Ruolo.ADMIN)
    public TrattaVista aggiornaTratta(@PathVariable long id, @RequestBody DatiTratta d,
                                      @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        executor.call(() -> tratte.aggiorna(id, d, s.username()));
        return viste.tratta(id);
    }

    @DeleteMapping("/tratte/{id}")
    @RuoliRichiesti(Ruolo.ADMIN)
    public ResponseEntity<Void> eliminaTratta(@PathVariable long id, @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        executor.call(() -> { tratte.elimina(id, s.username()); return null; });
        return ResponseEntity.noContent().build();
    }

    // ---------------------------------------------------------------- guasti

    @GetMapping("/guasti")
    public List<GuastoVista> guasti() {
        return viste.guasti();
    }

    /** Il tecnico invia una squadra di operatori a riparare la stazione. */
    @PostMapping("/guasti/{id}/intervento")
    @RuoliRichiesti(Ruolo.TECNICO)
    public GuastoVista intervento(@PathVariable long id, @RequestBody RichiestaIntervento r,
                                  @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        if (r.squadra() == null || r.squadra().isBlank()) throw new ApiException.RichiestaNonValida("Indicare la squadra da inviare.");
        return executor.call(() -> VistaService.guasto(guasti.inviaSquadra(id, r.squadra().trim(), r.note(), s.username())));
    }

    // ---------------------------------------------------------------- allarmi e storico

    @GetMapping("/allarmi")
    public List<AllarmeVista> allarmi(@RequestParam(defaultValue = "false") boolean attivi) {
        return viste.allarmi(attivi);
    }

    @PostMapping("/allarmi/{id}/presa-in-carico")
    public AllarmeVista presaInCarico(@PathVariable long id, @RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        return executor.call(() -> VistaService.allarme(allarmi.prendiInCarico(id, s.username())));
    }

    @GetMapping("/transiti")
    public List<TransitoVista> transiti(@RequestParam(required = false) String treno,
                                        @RequestParam(required = false) String stazione,
                                        @RequestParam(required = false) String tipo,
                                        @RequestParam(defaultValue = "100") int limite) {
        return viste.transiti(treno == null ? null : treno.toUpperCase(), stazione, tipo, limite);
    }
}
