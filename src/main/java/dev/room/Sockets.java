package dev.room;

import com.fasterxml.jackson.databind.JsonNode;
import java.security.Principal;
import java.time.Instant;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.*;
import org.springframework.messaging.handler.annotation.MessageMapping;
import org.springframework.messaging.simp.config.*;
import org.springframework.messaging.simp.stomp.*;
import org.springframework.messaging.support.*;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.stereotype.Controller;
import org.springframework.web.socket.config.annotation.*;

@Configuration
@EnableWebSocketMessageBroker
@RequiredArgsConstructor
class Sockets implements WebSocketMessageBrokerConfigurer, ChannelInterceptor {
  final JwtDecoder decoder;
  final Security security;
  final Rooms rooms;

  record Member(String name, Instant expiry) implements Principal {
    public String getName() {
      return name;
    }
  }

  public void registerStompEndpoints(StompEndpointRegistry registry) {
    registry.setPreserveReceiveOrder(true);
    registry.addEndpoint("/ws").setAllowedOrigins(security.origins).withSockJS();
  }

  public void configureWebSocketTransport(WebSocketTransportRegistration r) {
    r.setMessageSizeLimit(512000).setSendBufferSizeLimit(2048000);
  }

  public void configureMessageBroker(MessageBrokerRegistry registry) {
    registry.enableSimpleBroker("/topic");
    registry.setApplicationDestinationPrefixes("/app");
    registry.setPreservePublishOrder(true);
  }

  public void configureClientInboundChannel(ChannelRegistration r) {
    r.interceptors(this);
  }

  public Message<?> preSend(Message<?> msg, MessageChannel channel) {
    var a = MessageHeaderAccessor.getAccessor(msg, StompHeaderAccessor.class);
    if (a == null) return msg;
    var command = a.getCommand();
    if (command == StompCommand.CONNECT || command == StompCommand.STOMP) {
      String token = a.getFirstNativeHeader("Authorization");
      RoomService.require(token != null && token.startsWith("Bearer "));
      var jwt = decoder.decode(token.substring(7));
      a.setUser(new Member(jwt.getSubject(), jwt.getExpiresAt()));
    } else if (command == StompCommand.SEND || command == StompCommand.SUBSCRIBE) {
      Member u = (Member) a.getUser();
      RoomService.require(u != null && u.expiry().isAfter(Instant.now()));
      String dst = a.getDestination();
      if (command == StompCommand.SEND)
        RoomService.require(Set.of("/app/code", "/app/chat", "/app/signal").contains(dst));
      else {
        RoomService.require(dst != null && dst.matches("/topic/session/[0-9a-f-]{36}"));
        Room room = rooms.findById(UUID.fromString(dst.substring(15))).orElseThrow();
        RoomService.require(!room.ended() && room.member(UUID.fromString(u.name())));
      }
    } else if (command != null
        && command != StompCommand.DISCONNECT
        && command != StompCommand.UNSUBSCRIBE) throw AuthService.deny();
    return msg;
  }
}

@Controller
@RequiredArgsConstructor
class LiveController {
  final RoomService service;

  record Live(
      UUID sessionId, UUID id, String code, String language, String message, JsonNode signal) {}

  @MessageMapping("/code")
  void code(Live x, Principal p) {
    service.edit(x.sessionId(), UUID.fromString(p.getName()), new Edit(x.code(), x.language()));
  }

  @MessageMapping("/chat")
  void chat(Live x, Principal p) {
    service.chat(x.sessionId(), UUID.fromString(p.getName()), x.id(), x.message());
  }

  @MessageMapping("/signal")
  void signal(Live x, Principal p) {
    service.signal(x.sessionId(), UUID.fromString(p.getName()), x.signal());
  }
}
