package com.upo.pissir.occ.api;

import com.upo.pissir.occ.api.Viste.UtenteVista;
import com.upo.pissir.occ.auth.AuthInterceptor;
import com.upo.pissir.occ.auth.AuthService;
import com.upo.pissir.occ.auth.Sessione;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.Duration;
import java.util.Map;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Credenziali(String username, String password) {}

    private final AuthService auth;

    public AuthController(AuthService auth) {
        this.auth = auth;
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody Credenziali c, HttpServletRequest req) {
        return auth.login(c.username(), c.password())
                .<ResponseEntity<?>>map(token -> {
                    Sessione s = auth.sessione(token).orElseThrow();
                    return ResponseEntity.ok()
                            .header(HttpHeaders.SET_COOKIE, cookie(token, auth.durata(), req.isSecure()).toString())
                            .body(new UtenteVista(s.username(), s.nome(), s.ruolo().name()));
                })
                .orElseGet(() -> ResponseEntity.status(HttpServletResponse.SC_UNAUTHORIZED)
                        .body(Map.of("errore", "Nome utente o password non corretti.")));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest req) {
        auth.logout(AuthInterceptor.token(req));
        return ResponseEntity.noContent()
                .header(HttpHeaders.SET_COOKIE, cookie("", Duration.ZERO, req.isSecure()).toString()).build();
    }

    @GetMapping("/me")
    public UtenteVista me(@RequestAttribute(Sessione.ATTRIBUTO_RICHIESTA) Sessione s) {
        return new UtenteVista(s.username(), s.nome(), s.ruolo().name());
    }

    /** Cookie HttpOnly (non leggibile da JavaScript) e SameSite=Strict (protezione CSRF). */
    private static ResponseCookie cookie(String valore, Duration durata, boolean https) {
        return ResponseCookie.from(AuthService.COOKIE, valore)
                .httpOnly(true).secure(https).sameSite("Strict").path("/").maxAge(durata).build();
    }
}
