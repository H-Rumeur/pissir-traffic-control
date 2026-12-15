package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "guasti")
public class Guasto {

    /** Chi ha rilevato il guasto. */
    public enum Origine { STAZIONE, SENSORE, MONITORAGGIO }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "stazione_id")
    private Stazione stazione;

    /** Es. GUASTO_BINARIO, DERAGLIAMENTO, SENSORE_IN, NODO_NON_RAGGIUNGIBILE. */
    @Column(nullable = false, length = 40)
    private String tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private Origine origine;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private StatoGuasto stato = StatoGuasto.SEGNALATO;

    @Column(length = 300)
    private String descrizione;

    @Column(length = 80)
    private String squadra;

    @Column(length = 300)
    private String note;

    @Column(length = 40)
    private String inviataDa;

    @Column(nullable = false)
    private Instant apertoIl;

    private Instant interventoIl;
    private Instant risoltoIl;

    protected Guasto() {}

    public Guasto(Stazione stazione, String tipo, Origine origine, String descrizione) {
        this.stazione = stazione;
        this.tipo = tipo;
        this.origine = origine;
        this.descrizione = descrizione;
        this.apertoIl = Instant.now();
    }

    public boolean isAperto() { return stato != StatoGuasto.RISOLTO; }

    public Long getId() { return id; }
    public Stazione getStazione() { return stazione; }
    public String getTipo() { return tipo; }
    public Origine getOrigine() { return origine; }
    public StatoGuasto getStato() { return stato; }
    public void setStato(StatoGuasto stato) { this.stato = stato; }
    public String getDescrizione() { return descrizione; }
    public String getSquadra() { return squadra; }
    public void setSquadra(String squadra) { this.squadra = squadra; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getInviataDa() { return inviataDa; }
    public void setInviataDa(String inviataDa) { this.inviataDa = inviataDa; }
    public Instant getApertoIl() { return apertoIl; }
    public Instant getInterventoIl() { return interventoIl; }
    public void setInterventoIl(Instant interventoIl) { this.interventoIl = interventoIl; }
    public Instant getRisoltoIl() { return risoltoIl; }
    public void setRisoltoIl(Instant risoltoIl) { this.risoltoIl = risoltoIl; }
}
