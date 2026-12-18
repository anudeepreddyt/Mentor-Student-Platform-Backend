package dev.room;

import jakarta.persistence.*;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.*;
import org.springframework.data.jpa.repository.*;

@Entity
@Table(name = "users")
class Account {
  @Id UUID id = UUID.randomUUID();
  String fullName, email, passwordHash, role;
  Instant createdAt = Instant.now(), updatedAt = createdAt;

  Profile profile() {
    return new Profile(id, fullName, email, role);
  }
}

@Entity
@Table(name = "sessions")
class Room {
  @Id UUID id = UUID.randomUUID();
  UUID mentorId, studentId;
  String sessionName, inviteTokenHash, language, status = "WAITING";
  Instant createdAt = Instant.now(), startedAt, endedAt;

  boolean member(UUID uid) {
    return uid != null && (uid.equals(mentorId) || uid.equals(studentId));
  }

  boolean ended() {
    return status.equals("ENDED");
  }
}

@Entity
@Table(name = "messages")
class Chat {
  @Id UUID id;
  UUID sessionId, senderId;
  String message;
  Instant createdAt = Instant.now();
}

@Entity
@Table(name = "code_snapshots")
class Snapshot {
  @Id UUID id = UUID.randomUUID();
  UUID sessionId;
  String code = "", language;
  long revision;
  Instant updatedAt = Instant.now();

  CodeView view() {
    return new CodeView(code, language, revision);
  }
}

@Entity
@Table(name = "refresh_tokens")
class Ticket {
  @Id String id;
  UUID userId;
  Instant expires;
}

interface Accounts extends JpaRepository<Account, UUID> {
  Optional<Account> findByEmail(String email);
}

interface Rooms extends JpaRepository<Room, UUID> {
  List<Room> findByMentorIdOrStudentIdOrderByCreatedAtDesc(UUID mentor, UUID student);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Room> findByInviteTokenHash(String token);

  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Room> findRoomById(UUID id);
}

interface Chats extends JpaRepository<Chat, UUID> {
  List<Chat> findBySessionIdOrderByCreatedAt(UUID id);
}

interface Snapshots extends JpaRepository<Snapshot, UUID> {
  Snapshot findBySessionId(UUID id);
}

interface Tickets extends JpaRepository<Ticket, String> {
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  Optional<Ticket> findTicketById(String id);
}

record Profile(UUID id, String fullName, String email, String role) {}

record Name(@NotBlank @Size(max = 80) String fullName) {}

record Login(
    @NotBlank @Email @Size(max = 254) String email, @NotBlank @Size(max = 72) String password) {}

record Signup(
    @NotBlank @Size(max = 80) String fullName,
    @NotBlank @Email @Size(max = 254) String email,
    @NotBlank @Size(min = 8, max = 72) String password,
    @NotNull @Pattern(regexp = "MENTOR|STUDENT") String role) {}

record NewRoom(@NotBlank @Size(max = 80) String sessionName, @NotBlank String language) {}

record Invite(@NotBlank String token) {}

record Action(@NotNull UUID sessionId) {}

record RoomView(
    UUID id,
    String sessionName,
    String mentor,
    String student,
    String status,
    String language,
    Instant createdAt,
    String token) {}

record CodeView(String code, String language, long revision) {}

record ChatView(UUID id, UUID senderId, String sender, String message, Instant createdAt) {}

record Edit(String code, String language) {}

record Event(String type, UUID senderId, Object data) {}
