package dev.dp.platform.identity;

import dev.dp.platform.common.ApiException;
import dev.dp.platform.config.DpProperties;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;

@RestController
@RequestMapping("/api/v1")
public class GoogleController {

    private static final String STATE_COOKIE = "dp_google_state";

    private final GoogleService google;
    private final AuthService auth;
    private final DpProperties props;

    public GoogleController(GoogleService google, AuthService auth, DpProperties props) {
        this.google = google;
        this.auth = auth;
        this.props = props;
    }

    @GetMapping("/auth/google/start")
    public ResponseEntity<Void> start(@RequestParam(defaultValue = "/app") String returnTo,
                                      HttpServletResponse response) {
        try {
            if (!google.configured()) {
                throw new ApiException(503, "Google OAuth is not configured on this install");
            }
            String state = google.createState(returnTo);
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, state)
                    .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax")
                    .path("/api/v1/auth/google").maxAge(Duration.ofMinutes(10)).build().toString());
            return redirect(google.authorizeUrl(state));
        } catch (RuntimeException e) {
            return redirect(dashboard("/login?google_error=" + enc(message(e))));
        }
    }

    @GetMapping("/auth/google/callback")
    public ResponseEntity<Void> callback(@RequestParam(required = false) String code,
                                         @RequestParam(required = false) String state,
                                         @RequestParam(required = false) String error,
                                         @RequestParam(required = false) String error_description,
                                         HttpServletRequest request,
                                         HttpServletResponse response) {
        String returnTo = "/app";
        try {
            String cookie = stateCookie(request);
            if (cookie == null) {
                throw ApiException.badRequest("Google OAuth state is missing; try again");
            }
            String callbackState = state == null ? "" : state;
            if (!MessageDigest.isEqual(cookie.getBytes(StandardCharsets.US_ASCII),
                    callbackState.getBytes(StandardCharsets.US_ASCII))) {
                throw ApiException.badRequest("Google OAuth state does not match this browser; try again");
            }
            returnTo = google.parseState(cookie).returnTo();
            clearStateCookie(response);
        } catch (RuntimeException e) {
            clearStateCookie(response);
            return redirect(dashboard("/login?google_error=" + enc(message(e))));
        }

        if (error != null && !error.isBlank()) {
            String message = error_description == null || error_description.isBlank() ? error : error_description;
            return redirect(dashboard("/login?google_error=" + enc(message)));
        }

        try {
            GoogleService.OAuthToken token = google.exchange(code);
            GoogleService.GoogleUser user = google.user(token.accessToken());
            AuthService.AuthResult result = auth.googleLogin(user.subject(), user.email(), user.emailVerified(),
                    user.name(), user.avatarUrl(), props.signupEnabled(), request.getHeader("User-Agent"));
            response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(AuthService.SESSION_COOKIE, result.sessionToken())
                    .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax").path("/")
                    .maxAge(Duration.ofDays(30)).build().toString());
            return redirect(dashboard(withParam(returnTo, "google", "signed-in")));
        } catch (RuntimeException e) {
            return redirect(dashboard("/login?google_error=" + enc(message(e))));
        }
    }

    private static String stateCookie(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie cookie : request.getCookies()) {
            if (STATE_COOKIE.equals(cookie.getName())) return cookie.getValue();
        }
        return null;
    }

    private void clearStateCookie(HttpServletResponse response) {
        response.addHeader(HttpHeaders.SET_COOKIE, ResponseCookie.from(STATE_COOKIE, "")
                .httpOnly(true).secure(props.cookieSecure()).sameSite("Lax")
                .path("/api/v1/auth/google").maxAge(0).build().toString());
    }

    private String dashboard(String path) {
        return props.dashboardUrl().replaceAll("/+$", "") + (path.startsWith("/") ? path : "/" + path);
    }

    private static ResponseEntity<Void> redirect(String location) {
        return ResponseEntity.status(302).location(URI.create(location)).build();
    }

    private static String withParam(String path, String key, String value) {
        String base = path == null || path.isBlank() ? "/app" : path;
        return base + (base.contains("?") ? "&" : "?") + enc(key) + "=" + enc(value);
    }

    private static String enc(String value) {
        return URLEncoder.encode(value == null ? "" : value, StandardCharsets.UTF_8);
    }

    private static String message(Throwable e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? "Google authorization failed" : message;
    }
}
