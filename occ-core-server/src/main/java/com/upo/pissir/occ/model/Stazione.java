package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.time.Instant;

@Entity
@Table(name = "stazioni")
public class Stazione {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identificativo usato nei topic MQTT (minuscolo, senza spazi). */
    @Column(nullable = false, unique = true, length = 40)
    private String nome;

    @Column(nullable = false, length = 80)
    private String nomeVisualizzato;

    @Column(nullable = false, length = 4)
    private String sigla;

    private int numeroBinari = 2;

    /** Coordinate dello schema di rete (sistema di riferimento della mappa della web app). */
    private double posX;
    private double posY;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 24)
    private StatoStazione stato = StatoStazione.NON_CONNESSA;

    @Column(length = 2)
    private String sensoreIn;

    @Column(length = 2)
    private String sensoreOut;

    private Instant ultimoHeartbeat;

    /** Messaggi nel buffer locale della stazione (dall'ultimo heartbeat). */
    private int messaggiInBuffer;

    protected Stazione() {}

    public Stazione(String nome, String nomeVisualizzato, String sigla, int numeroBinari, double posX, double posY) {
        this.nome = nome;
        this.nomeVisualizzato = nomeVisualizzato;
        this.sigla = sigla;
        this.numeroBinari = numeroBinari;
        this.posX = posX;
        this.posY = posY;
    }

    public boolean isFuoriServizio() {
        return stato == StatoStazione.GUASTA || stato == StatoStazione.NON_RAGGIUNGIBILE;
    }

    public Long getId() { return id; }
    public String getNome() { return nome; }
    public String getNomeVisualizzato() { return nomeVisualizzato; }
    public String getSigla() { return sigla; }
    public int getNumeroBinari() { return numeroBinari; }
    public double getPosX() { return posX; }
    public double getPosY() { return posY; }
    public StatoStazione getStato() { return stato; }
    public void setStato(StatoStazione stato) { this.stato = stato; }
    public String getSensoreIn() { return sensoreIn; }
    public void setSensoreIn(String sensoreIn) { this.sensoreIn = sensoreIn; }
    public String getSensoreOut() { return sensoreOut; }
    public void setSensoreOut(String sensoreOut) { this.sensoreOut = sensoreOut; }
    public Instant getUltimoHeartbeat() { return ultimoHeartbeat; }
    public void setUltimoHeartbeat(Instant ultimoHeartbeat) { this.ultimoHeartbeat = ultimoHeartbeat; }
    public int getMessaggiInBuffer() { return messaggiInBuffer; }
    public void setMessaggiInBuffer(int messaggiInBuffer) { this.messaggiInBuffer = messaggiInBuffer; }
}
