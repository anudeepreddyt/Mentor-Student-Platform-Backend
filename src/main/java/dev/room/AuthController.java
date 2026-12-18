package dev.room;

import jakarta.servlet.http.*;
import jakarta.validation.Valid;
import java.security.Principal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
class AuthService {
  final Accounts users;
  final Tickets tickets;
  final BCryptPasswordEncoder passwords;
  final Security security;

  @Value("${app.secure}")
  boolean secure;

  static ResponseStatusException deny() {
    return new ResponseStatusException(HttpStatus.UNAUTHORIZED);
  }

  static String email(String s) {
    return s.trim().toLowerCase(Locale.ROOT);
  }

  static void checkPassword(String password) {
    if (password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 72)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST);
  }

  @Transactional
  public void register(Signup in) {
    checkPassword(in.password());
    Account a = new Account();
    a.email = email(in.email());
    a.fullName = in.fullName().trim();
    a.role = in.role();
    a.passwordHash = passwords.encode(in.password());
    users.saveAndFlush(a);
  }

  void cookie(HttpServletResponse res, String token, long seconds) {
    res.addHeader(
        "Set-Cookie",
        ResponseCookie.from("room_refresh", token)
            .httpOnly(true)
            .secure(secure)
            .sameSite("Strict")
            .path("/api/auth")
            .maxAge(seconds)
            .build()
            .toString());
  }

  Map<String, Object> session(Account a, HttpServletResponse res) {
    String token = UUID.randomUUID().toString() + UUID.randomUUID();
    Ticket t = new Ticket();
    t.id = Security.hash(token);
    t.userId = a.id;
    t.expires = Instant.now().plusSeconds(604800);
    tickets.save(t);
    cookie(res, token, 604800);
    return Map.of("accessToken", security.issue(a.id), "user", a.profile());
  }

  @Transactional
  public Map<String, Object> login(Login in, HttpServletResponse res) {
    checkPassword(in.password());
    Account a = users.findByEmail(email(in.email())).orElseThrow(AuthService::deny);
    if (!passwords.matches(in.password(), a.passwordHash)) throw deny();
    return session(a, res);
  }

  @Transactional
  public Map<String, Object> rotate(
      String token, String origin, String client, HttpServletResponse res, boolean logout) {
    if (!List.of(security.origins).contains(origin) || !"web".equals(client)) throw deny();
    var old = tickets.findTicketById(Security.hash(token));
    old.ifPresent(tickets::delete);
    if (logout) {
      cookie(res, "", 0);
      return Map.of();
    }
    Ticket t = old.filter(x -> x.expires.isAfter(Instant.now())).orElseThrow(AuthService::deny);
    return session(users.findById(t.userId).orElseThrow(AuthService::deny), res);
  }
}

@RestController
@RequestMapping("/api")
@RequiredArgsConstructor
class AuthController {
  final AuthService auth;
  final Accounts users;

  @PostMapping("/auth/register")
  void register(@Valid @RequestBody Signup in) {
    auth.register(in);
  }

  @PostMapping("/auth/login")
  Object login(@Valid @RequestBody Login in, HttpServletResponse res) {
    return auth.login(in, res);
  }

  @PostMapping({"/auth/refresh", "/auth/logout"})
  Object rotate(
      @CookieValue(value = "room_refresh", defaultValue = "") String token,
      @RequestHeader("Origin") String origin,
      @RequestHeader("X-Room-Client") String client,
      HttpServletRequest req,
      HttpServletResponse res) {
    return auth.rotate(token, origin, client, res, req.getRequestURI().endsWith("/logout"));
  }

  @GetMapping({"/auth/me", "/users/profile"})
  Profile me(Principal p) {
    return users
        .findById(UUID.fromString(p.getName()))
        .orElseThrow(AuthService::deny)
        .profile();
  }

  @PutMapping("/users/profile")
  @Transactional
  public Profile change(Principal p, @Valid @RequestBody Name name) {
    Account a = users.findById(UUID.fromString(p.getName())).orElseThrow(AuthService::deny);
    a.fullName = name.fullName().trim();
    a.updatedAt = Instant.now();
    return a.profile();
  }
}

@RestControllerAdvice
class Errors {
  @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
  @ResponseStatus(HttpStatus.CONFLICT)
  void conflict() {}
}
