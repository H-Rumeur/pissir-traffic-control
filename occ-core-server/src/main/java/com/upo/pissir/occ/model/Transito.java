package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Storico dei passaggi rilevati dai sensori di stazione. */
@Entity
@Table(name = "transiti", indexes = {
        @Index(name = "idx_transiti_treno", columnList = "codiceTreno"),
        @Index(name = "idx_transiti_stazione", columnList = "stazione"),
        @Index(name = "idx_transiti_ts", columnList = "timestampEvento")
})
public class Transito {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** UUID assegnato dalla stazione: garantisce l'idempotenza della ricezione. */
    @Column(nullable = false, unique = true, length = 36)
    private String eventoId;

    @Column(nullable = false, length = 12)
    private String codiceTreno;

    @Column(nullable = false, length = 40)
    private String stazione;

    @Column(nullable = false, length = 10)
    private String tipo;

    @Column(length = 8)
    private String direzione;

    @Column(nullable = false)
    private Instant timestampEvento;

    @Column(nullable = false)
    private Instant timestampRicezione;

    /** true se il transito è arrivato in ritardo dal buffer locale della stazione. */
    private boolean differito;

    private int ritardoMinuti;

    protected Transito() {}

    public Transito(String eventoId, String codiceTreno, String stazione, String tipo, String direzione,
                    Instant timestampEvento, boolean differito) {
        this.eventoId = eventoId;
        this.codiceTreno = codiceTreno;
        this.stazione = stazione;
        this.tipo = tipo;
        this.direzione = direzione;
        this.timestampEvento = timestampEvento;
        this.timestampRicezione = Instant.now();
        this.differito = differito;
    }

    public Long getId() { return id; }
    public String getEventoId() { return eventoId; }
    public String getCodiceTreno() { return codiceTreno; }
    public String getStazione() { return stazione; }
    public String getTipo() { return tipo; }
    public String getDirezione() { return direzione; }
    public Instant getTimestampEvento() { return timestampEvento; }
    public Instant getTimestampRicezione() { return timestampRicezione; }
    public boolean isDifferito() { return differito; }
    public int getRitardoMinuti() { return ritardoMinuti; }
    public void setRitardoMinuti(int ritardoMinuti) { this.ritardoMinuti = ritardoMinuti; }
}
