package com.upo.pissir.occ.auth;

import com.upo.pissir.occ.config.OccProperties;
import com.upo.pissir.occ.model.Utente;
import com.upo.pissir.occ.repository.UtenteRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Autenticazione tradizionale (variante 2): utenti memorizzati nel DB della centrale con password
 * cifrata BCrypt; al login viene generato un token casuale che il browser conserva in un cookie
 * HttpOnly. Le sessioni sono tenute in memoria e scadono dopo la durata configurata.
 */
@Service
public class AuthService {

    public static final String COOKIE = "OCC_SESSION";

    private final UtenteRepository utenti;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Sessione> sessioni = new ConcurrentHashMap<>();
    private final Duration durata;

    public AuthService(UtenteRepository utenti, OccProperties props) {
        this.utenti = utenti;
        this.durata = Duration.ofHours(props.sicurezza().durataSessioneOre());
    }

    /** @return il token di sessione, vuoto se le credenziali non sono valide */
    public Optional<String> login(String username, String password) {
        if (username == null || password == null) return Optional.empty();
        Optional<Utente> u = utenti.findByUsername(username.trim().toLowerCase());
        if (u.isEmpty() || !encoder.matches(password, u.get().getPasswordHash())) return Optional.empty();

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessioni.put(token, new Sessione(u.get().getUsername(), u.get().getNome(), u.get().getRuolo(), Instant.now().plus(durata)));
        return Optional.of(token);
    }

    public Optional<Sessione> sessione(String token) {
        if (token == null) return Optional.empty();
        Sessione s = sessioni.get(token);
        if (s == null) return Optional.empty();
        if (s.scaduta()) {
            sessioni.remove(token);
            return Optional.empty();
        }
        return Optional.of(s);
    }

    public void logout(String token) {
        if (token != null) sessioni.remove(token);
    }

    public String hash(String password) {
        return encoder.encode(password);
    }

    public Duration durata() { return durata; }

    @Scheduled(fixedRate = 600_000)
    void pulisciSessioniScadute() {
        sessioni.values().removeIf(Sessione::scaduta);
    }
}
