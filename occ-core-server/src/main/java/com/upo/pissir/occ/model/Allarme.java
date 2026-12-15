package com.upo.pissir.occ.model;

import jakarta.persistence.*;

import java.time.Instant;

/** Anomalia generata automaticamente dalla centrale. */
@Entity
@Table(name = "allarmi", indexes = @Index(name = "idx_allarmi_chiave", columnList = "chiave"))
public class Allarme {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    /** Identifica la condizione (es. TRENO_FERMO:FR9510): al massimo un allarme attivo per chiave. */
    @Column(nullable = false, length = 80)
    private String chiave;

    @Column(nullable = false, length = 40)
    private String tipo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 10)
    private LivelloAllarme livello;

    @Column(nullable = false, length = 300)
    private String messaggio;

    @Column(length = 40)
    private String stazione;

    @Column(length = 12)
    private String codiceTreno;

    private boolean attivo = true;

    @Column(nullable = false)
    private Instant creatoIl;

    @Column(length = 40)
    private String presoInCaricoDa;

    private Instant presoInCaricoIl;
    private Instant chiusoIl;

    protected Allarme() {}

    public Allarme(String chiave, String tipo, LivelloAllarme livello, String messaggio, String stazione, String codiceTreno) {
        this.chiave = chiave;
        this.tipo = tipo;
        this.livello = livello;
        this.messaggio = messaggio;
        this.stazione = stazione;
        this.codiceTreno = codiceTreno;
        this.creatoIl = Instant.now();
    }

    public Long getId() { return id; }
    public String getChiave() { return chiave; }
    public String getTipo() { return tipo; }
    public LivelloAllarme getLivello() { return livello; }
    public String getMessaggio() { return messaggio; }
    public String getStazione() { return stazione; }
    public String getCodiceTreno() { return codiceTreno; }
    public boolean isAttivo() { return attivo; }
    public void setAttivo(boolean attivo) { this.attivo = attivo; }
    public Instant getCreatoIl() { return creatoIl; }
    public String getPresoInCaricoDa() { return presoInCaricoDa; }
    public void setPresoInCaricoDa(String presoInCaricoDa) { this.presoInCaricoDa = presoInCaricoDa; }
    public Instant getPresoInCaricoIl() { return presoInCaricoIl; }
    public void setPresoInCaricoIl(Instant presoInCaricoIl) { this.presoInCaricoIl = presoInCaricoIl; }
    public Instant getChiusoIl() { return chiusoIl; }
    public void setChiusoIl(Instant chiusoIl) { this.chiusoIl = chiusoIl; }
}
