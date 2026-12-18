package dev.room;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

class RoomTest {
  UUID mentor = UUID.randomUUID(), student = UUID.randomUUID();
  Room room = new Room();
  Rooms rooms =
      (Rooms)
          java.lang.reflect.Proxy.newProxyInstance(
              Rooms.class.getClassLoader(),
              new Class<?>[] {Rooms.class},
              (proxy, method, args) -> {
                if (Set.of("findRoomById", "findById").contains(method.getName()))
                  return room.id.equals(args[0]) ? Optional.of(room) : Optional.empty();
                throw new AssertionError("Unexpected call " + method.getName());
              });
  RoomService service = new RoomService(null, rooms, null, null, null, null);

  RoomTest() {
    room.mentorId = mentor;
    room.studentId = student;
  }

  @Test
  void outsiderCannotRead() {
    assertThrows(
        ResponseStatusException.class, () -> service.access(room.id, UUID.randomUUID(), false));
  }

  @Test
  void studentCannotEnd() {
    assertThrows(ResponseStatusException.class, () -> service.status(room.id, student, true));
    assertFalse(room.ended());
  }

  @Test
  void endedIsReadOnly() {
    room.status = "ENDED";
    assertSame(room, service.access(room.id, student, false));
    assertThrows(ResponseStatusException.class, () -> service.access(room.id, mentor, true));
  }

  @Test
  void privateInvite() {
    Security s = new Security("12345678901234567890123456789012");
    assertEquals(43, s.invite(room.id).length());
    assertNotEquals(s.invite(room.id), s.invite(UUID.randomUUID()));
  }

  @Test
  void signedIdentity() {
    Security s = new Security("12345678901234567890123456789012");
    String token = s.issue(mentor);
    assertEquals(mentor.toString(), s.decoder().decode(token).getSubject());
    assertThrows(Exception.class, () -> s.decoder().decode(token + "broken"));
  }

  @Test
  void rejectsLongChat() {
    assertThrows(
        ResponseStatusException.class,
        () -> service.chat(room.id, student, UUID.randomUUID(), "a".repeat(2001)));
  }
}
