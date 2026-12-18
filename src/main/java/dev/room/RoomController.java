package dev.room;

import jakarta.validation.Valid;
import java.security.Principal;
import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.*;

@RestController
@RequiredArgsConstructor
@RequestMapping("/api/sessions")
class RoomController {
  final RoomService service;

  @Value("${app.turn}")
  String turn;

  @Value("${app.turn-secret}")
  String secret;

  UUID uid(Principal p) {
    return UUID.fromString(p.getName());
  }

  @PostMapping("/create")
  RoomView create(@Valid @RequestBody NewRoom in, Principal p) {
    return service.create(in, uid(p));
  }

  @PostMapping("/preview")
  Object preview(@Valid @RequestBody Invite in, Principal p) {
    return service.preview(in.token(), uid(p));
  }

  @PostMapping("/join")
  RoomView join(@Valid @RequestBody Invite in, Principal p) {
    return service.join(in.token(), uid(p));
  }

  @PostMapping("/start")
  RoomView start(@Valid @RequestBody Action in, Principal p) {
    return service.status(in.sessionId(), uid(p), false);
  }

  @PostMapping("/end")
  RoomView end(@Valid @RequestBody Action in, Principal p) {
    return service.status(in.sessionId(), uid(p), true);
  }

  @GetMapping("/my")
  List<RoomView> list(Principal p) {
    return service.list(uid(p));
  }

  @GetMapping("/{id}")
  RoomView get(@PathVariable UUID id, Principal p) {
    return service.get(id, uid(p));
  }

  @GetMapping("/{id}/messages")
  List<ChatView> history(@PathVariable UUID id, Principal p) {
    return service.history(id, uid(p));
  }

  @GetMapping("/{id}/code")
  CodeView read(@PathVariable UUID id, Principal p) {
    return service.read(id, uid(p));
  }

  @PutMapping("/{id}/code")
  CodeView write(@PathVariable UUID id, @RequestBody Edit in, Principal p) {
    return service.edit(id, uid(p), in);
  }

  @GetMapping("/{id}/ice")
  Object ice(@PathVariable UUID id, Principal p) {
    service.access(id, uid(p), false);
    var servers = new ArrayList<Map<String, String>>();
    servers.add(Map.of("urls", "stun:stun.l.google.com:19302"));
    if (!turn.isBlank() && !secret.isBlank()) {
      String name = Instant.now().plusSeconds(3600).getEpochSecond() + ":" + uid(p);
      servers.add(
          Map.of(
              "urls",
              turn,
              "username",
              name,
              "credential",
              Security.sign(
                  "HmacSHA1", secret.getBytes(java.nio.charset.StandardCharsets.UTF_8), name)));
    }
    return servers;
  }
}
