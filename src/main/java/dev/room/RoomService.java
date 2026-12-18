package dev.room;

import static org.springframework.http.HttpStatus.*;

import java.time.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.*;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
@Transactional
class RoomService {
  final Accounts users;
  final Rooms rooms;
  final Chats chats;
  final Snapshots snapshots;
  final Security security;
  final SimpMessagingTemplate broker;
  static final Set<String> languages =
      Set.of("java", "python", "javascript", "typescript", "c", "cpp", "sql", "plaintext");

  static void require(boolean ok) {
    if (!ok) throw new ResponseStatusException(FORBIDDEN);
  }

  static void valid(boolean ok) {
    if (!ok) throw new ResponseStatusException(BAD_REQUEST);
  }

  Account user(UUID id) {
    return users.findById(id).orElseThrow(AuthService::deny);
  }

  RoomView view(Room r, UUID uid) {
    return new RoomView(
        r.id,
        r.sessionName,
        user(r.mentorId).fullName,
        r.studentId == null ? null : user(r.studentId).fullName,
        r.status,
        r.language,
        r.createdAt,
        uid.equals(r.mentorId) && !r.ended() ? security.invite(r.id) : null);
  }

  public Room access(UUID id, UUID uid, boolean write) {
    Room r =
        (write ? rooms.findRoomById(id) : rooms.findById(id))
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    require(r.member(uid));
    if (write && r.ended()) throw new ResponseStatusException(GONE);
    return r;
  }

  void publish(Room r, UUID from, String type, Object data) {
    Event event = new Event(type, from, data);
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          public void afterCommit() {
            broker.convertAndSend("/topic/session/" + r.id, event);
          }
        });
  }

  public RoomView create(NewRoom in, UUID uid) {
    require(user(uid).role.equals("MENTOR"));
    valid(languages.contains(in.language()));
    Room r = new Room();
    r.mentorId = uid;
    r.sessionName = in.sessionName().trim();
    r.language = in.language();
    r.inviteTokenHash = Security.hash(security.invite(r.id));
    rooms.saveAndFlush(r);
    Snapshot s = new Snapshot();
    s.sessionId = r.id;
    s.language = r.language;
    snapshots.save(s);
    return view(r, uid);
  }

  public Map<String, String> preview(String token, UUID uid) {
    Room r =
        rooms
            .findByInviteTokenHash(Security.hash(token))
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    if (r.ended()
        || (!r.member(uid) && r.createdAt.plus(Duration.ofDays(7)).isBefore(Instant.now())))
      throw new ResponseStatusException(GONE);
    if (!r.member(uid) && r.studentId != null) throw new ResponseStatusException(CONFLICT);
    return Map.of("sessionName", r.sessionName, "mentor", user(r.mentorId).fullName);
  }

  public RoomView join(String token, UUID uid) {
    Room r =
        rooms
            .findByInviteTokenHash(Security.hash(token))
            .orElseThrow(() -> new ResponseStatusException(NOT_FOUND));
    if (r.ended()) throw new ResponseStatusException(GONE);
    if (!r.member(uid)) {
      require(user(uid).role.equals("STUDENT"));
      if (r.studentId != null) throw new ResponseStatusException(CONFLICT);
      if (r.createdAt.plus(Duration.ofDays(7)).isBefore(Instant.now()))
        throw new ResponseStatusException(GONE);
      r.studentId = uid;
      publish(r, uid, "ROOM", "JOINED");
    }
    return view(r, uid);
  }

  public RoomView status(UUID id, UUID uid, boolean end) {
    Room r = access(id, uid, true);
    require(r.mentorId.equals(uid));
    if (end) {
      r.endedAt = Instant.now();
      r.status = "ENDED";
    } else if (r.startedAt == null) {
      r.startedAt = Instant.now();
      r.status = "ACTIVE";
    }
    publish(r, uid, "ROOM", r.status);
    return view(r, uid);
  }

  public RoomView get(UUID id, UUID uid) {
    return view(access(id, uid, false), uid);
  }

  public List<RoomView> list(UUID uid) {
    return rooms.findByMentorIdOrStudentIdOrderByCreatedAtDesc(uid, uid).stream()
        .map(r -> view(r, uid))
        .toList();
  }

  public CodeView read(UUID id, UUID uid) {
    access(id, uid, false);
    return snapshots.findBySessionId(id).view();
  }

  public CodeView edit(UUID id, UUID uid, Edit in) {
    Room r = access(id, uid, true);
    valid(in.code() != null && in.code().length() <= 64000 && languages.contains(in.language()));
    Snapshot s = snapshots.findBySessionId(id);
    s.code = in.code();
    s.language = r.language = in.language();
    s.revision++;
    s.updatedAt = Instant.now();
    publish(r, uid, "CODE", s.view());
    return s.view();
  }

  ChatView message(Chat c) {
    return new ChatView(c.id, c.senderId, user(c.senderId).fullName, c.message, c.createdAt);
  }

  public List<ChatView> history(UUID id, UUID uid) {
    access(id, uid, false);
    return chats.findBySessionIdOrderByCreatedAt(id).stream().map(this::message).toList();
  }

  public void chat(UUID id, UUID uid, UUID messageId, String text) {
    Room r = access(id, uid, true);
    valid(messageId != null && text != null && !text.isBlank() && text.length() <= 2000);
    if (chats.existsById(messageId)) return;
    Chat c = new Chat();
    c.id = messageId;
    c.sessionId = id;
    c.senderId = uid;
    c.message = text.trim();
    chats.save(c);
    publish(r, uid, "CHAT", message(c));
  }

  public void signal(UUID id, UUID uid, com.fasterxml.jackson.databind.JsonNode payload) {
    Room r = access(id, uid, true);
    valid(payload != null && payload.isObject() && payload.toString().length() < 32000);
    if (r.studentId != null) publish(r, uid, "SIGNAL", payload);
  }
}
