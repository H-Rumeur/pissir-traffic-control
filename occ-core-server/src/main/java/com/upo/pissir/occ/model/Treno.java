package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Stato corrente di un convoglio, aggiornato dall'ingestion dei messaggi MQTT. */
@Entity
@Table(name = "treni")
public class Treno {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, unique = true, length = 12)
    private String codiceTreno;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StatoTreno stato = StatoTreno.NON_ATTIVO;

    @Column(nullable = false, length = 8)
    private String direzione = "ANDATA";

    @ManyToOne
    @JoinColumn(name = "stazione_precedente_id")
    private Stazione stazionePrecedente;

    @ManyToOne
    @JoinColumn(name = "stazione_attuale_id")
    private Stazione stazioneAttuale;

    @ManyToOne
    @JoinColumn(name = "prossima_stazione_id")
    private Stazione prossimaStazione;

    /** Tempo standard della tratta in corso (minuti simulati). */
    private int tempoTrattaMin;

    private Instant ingressoStazione;
    private Instant partenzaEffettiva;
    private Instant arrivoPrevisto;
    private Instant inizioCorsa;

    /** Ritardo accumulato nella corsa corrente, in minuti simulati. */
    private int ritardoMinuti;

    /** Ultimo ritardo comunicato al treno (per non inviare avvisi ripetuti). */
    private int ritardoNotificato;

    /** Avanzamento sulla tratta corrente in [0,1], dalla telemetria. */
    private double progresso;

    @Column(length = 20)
    private String statoTelemetria;

    private Instant ultimaTelemetria;

    @Column(length = 200)
    private String ultimoMessaggio;

    protected Treno() {}

    public Treno(String codiceTreno) {
        this.codiceTreno = codiceTreno;
    }

    /** Azzera la posizione (nuovo servizio o soppressione). */
    public void azzeraPosizione() {
        stazionePrecedente = null;
        prossimaStazione = null;
        partenzaEffettiva = null;
        arrivoPrevisto = null;
        ingressoStazione = null;
        progresso = 0;
    }

    public Long getId() { return id; }
    public String getCodiceTreno() { return codiceTreno; }
    public StatoTreno getStato() { return stato; }
    public void setStato(StatoTreno stato) { this.stato = stato; }
    public String getDirezione() { return direzione; }
    public void setDirezione(String direzione) { this.direzione = direzione; }
    public Stazione getStazionePrecedente() { return stazionePrecedente; }
    public void setStazionePrecedente(Stazione s) { this.stazionePrecedente = s; }
    public Stazione getStazioneAttuale() { return stazioneAttuale; }
    public void setStazioneAttuale(Stazione s) { this.stazioneAttuale = s; }
    public Stazione getProssimaStazione() { return prossimaStazione; }
    public void setProssimaStazione(Stazione s) { this.prossimaStazione = s; }
    public int getTempoTrattaMin() { return tempoTrattaMin; }
    public void setTempoTrattaMin(int tempoTrattaMin) { this.tempoTrattaMin = tempoTrattaMin; }
    public Instant getIngressoStazione() { return ingressoStazione; }
    public void setIngressoStazione(Instant ingressoStazione) { this.ingressoStazione = ingressoStazione; }
    public Instant getPartenzaEffettiva() { return partenzaEffettiva; }
    public void setPartenzaEffettiva(Instant partenzaEffettiva) { this.partenzaEffettiva = partenzaEffettiva; }
    public Instant getArrivoPrevisto() { return arrivoPrevisto; }
    public void setArrivoPrevisto(Instant arrivoPrevisto) { this.arrivoPrevisto = arrivoPrevisto; }
    public Instant getInizioCorsa() { return inizioCorsa; }
    public void setInizioCorsa(Instant inizioCorsa) { this.inizioCorsa = inizioCorsa; }
    public int getRitardoMinuti() { return ritardoMinuti; }
    public void setRitardoMinuti(int ritardoMinuti) { this.ritardoMinuti = ritardoMinuti; }
    public int getRitardoNotificato() { return ritardoNotificato; }
    public void setRitardoNotificato(int ritardoNotificato) { this.ritardoNotificato = ritardoNotificato; }
    public double getProgresso() { return progresso; }
    public void setProgresso(double progresso) { this.progresso = progresso; }
    public String getStatoTelemetria() { return statoTelemetria; }
    public void setStatoTelemetria(String statoTelemetria) { this.statoTelemetria = statoTelemetria; }
    public Instant getUltimaTelemetria() { return ultimaTelemetria; }
    public void setUltimaTelemetria(Instant ultimaTelemetria) { this.ultimaTelemetria = ultimaTelemetria; }
    public String getUltimoMessaggio() { return ultimoMessaggio; }
    public void setUltimoMessaggio(String ultimoMessaggio) {
        this.ultimoMessaggio = ultimoMessaggio != null && ultimoMessaggio.length() > 200 ? ultimoMessaggio.substring(0, 200) : ultimoMessaggio;
    }
}
