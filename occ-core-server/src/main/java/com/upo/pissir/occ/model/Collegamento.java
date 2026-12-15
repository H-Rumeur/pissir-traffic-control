package com.upo.pissir.occ.model;

import jakarta.persistence.*;

/** Binario che collega due stazioni, percorribile in entrambi i sensi. */
@Entity
@Table(name = "collegamenti", uniqueConstraints = @UniqueConstraint(columnNames = {"stazione_a_id", "stazione_b_id"}))
public class Collegamento {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(optional = false)
    @JoinColumn(name = "stazione_a_id")
    private Stazione stazioneA;

    @ManyToOne(optional = false)
    @JoinColumn(name = "stazione_b_id")
    private Stazione stazioneB;

    /** Tempo di percorrenza standard in minuti (simulati). */
    private int tempoMinuti;

    private int lunghezzaKm;

    protected Collegamento() {}

    public Collegamento(Stazione a, Stazione b, int tempoMinuti, int lunghezzaKm) {
        this.stazioneA = a;
        this.stazioneB = b;
        this.tempoMinuti = tempoMinuti;
        this.lunghezzaKm = lunghezzaKm;
    }

    public boolean collega(String x, String y) {
        String a = stazioneA.getNome(), b = stazioneB.getNome();
        return (a.equals(x) && b.equals(y)) || (a.equals(y) && b.equals(x));
    }

    public Long getId() { return id; }
    public Stazione getStazioneA() { return stazioneA; }
    public Stazione getStazioneB() { return stazioneB; }
    public int getTempoMinuti() { return tempoMinuti; }
    public int getLunghezzaKm() { return lunghezzaKm; }
}
