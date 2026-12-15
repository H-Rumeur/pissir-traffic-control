package com.upo.pissir.occ.auth;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.util.Arrays;
import java.util.Optional;

/** Controlla il cookie di sessione su ogni richiesta /api/** e applica {@link RuoliRichiesti}. */
@Component
public class AuthInterceptor implements HandlerInterceptor {

    private final AuthService auth;

    public AuthInterceptor(AuthService auth) {
        this.auth = auth;
    }

    @Override
    public boolean preHandle(HttpServletRequest req, HttpServletResponse res, Object handler) throws IOException {
        if (!(handler instanceof HandlerMethod metodo)) return true;

        Optional<Sessione> sessione = auth.sessione(token(req));
        if (sessione.isEmpty()) {
            errore(res, HttpServletResponse.SC_UNAUTHORIZED, "Sessione assente o scaduta: effettuare l'accesso.");
            return false;
        }
        RuoliRichiesti ruoli = metodo.getMethodAnnotation(RuoliRichiesti.class);
        if (ruoli == null) ruoli = metodo.getBeanType().getAnnotation(RuoliRichiesti.class);
        if (ruoli != null && Arrays.stream(ruoli.value()).noneMatch(r -> r == sessione.get().ruolo())) {
            errore(res, HttpServletResponse.SC_FORBIDDEN, "Operazione non consentita al ruolo " + sessione.get().ruolo() + ".");
            return false;
        }
        req.setAttribute(Sessione.ATTRIBUTO_RICHIESTA, sessione.get());
        return true;
    }

    public static String token(HttpServletRequest req) {
        if (req.getCookies() == null) return null;
        return Arrays.stream(req.getCookies()).filter(c -> AuthService.COOKIE.equals(c.getName()))
                .map(Cookie::getValue).findFirst().orElse(null);
    }

    private static void errore(HttpServletResponse res, int stato, String messaggio) throws IOException {
        res.setStatus(stato);
        res.setContentType("application/json;charset=UTF-8");
        res.getWriter().write("{\"errore\":\"" + messaggio.replace("\"", "'") + "\"}");
    }
}
