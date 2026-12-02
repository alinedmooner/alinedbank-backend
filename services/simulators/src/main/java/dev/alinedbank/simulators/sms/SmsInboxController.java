package dev.alinedbank.simulators.sms;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plays an SMS gateway: {@code POST /simulator/v1/sms} takes a message, and {@code GET
 * /simulator/v1/sms?recipient=} lists the recipient's latest {@value #KEPT}, newest first. Messages
 * live in memory and are lost on restart; nothing is ever sent.
 */
@RestController
class SmsInboxController {

  /** Messages kept per recipient. */
  static final int KEPT = 20;

  /** The messages, per recipient, newest first. */
  private final Map<String, Deque<Sms>> inboxes = new ConcurrentHashMap<>();

  /** The source of instants. */
  private final Clock clock;

  /**
   * Creates the gateway.
   *
   * @param clock the source of instants
   */
  SmsInboxController(Clock clock) {
    this.clock = clock;
  }

  /**
   * Takes a message.
   *
   * @param request the message
   */
  @PostMapping("/simulator/v1/sms")
  @ResponseStatus(HttpStatus.ACCEPTED)
  void send(@Valid @RequestBody SmsRequest request) {
    Deque<Sms> inbox =
        inboxes.computeIfAbsent(request.recipient(), recipient -> new ArrayDeque<>());
    synchronized (inbox) {
      inbox.addFirst(new Sms(request.text(), clock.instant()));
      while (inbox.size() > KEPT) {
        inbox.removeLast();
      }
    }
  }

  /**
   * Lists a recipient's latest messages.
   *
   * @param recipient the recipient
   * @return the messages, newest first
   */
  @GetMapping("/simulator/v1/sms")
  Inbox read(@RequestParam String recipient) {
    Deque<Sms> inbox = inboxes.get(recipient);
    if (inbox == null) {
      return new Inbox(List.of());
    }
    synchronized (inbox) {
      return new Inbox(List.copyOf(inbox));
    }
  }

  /**
   * A message to send.
   *
   * @param recipient who receives it
   * @param text the message
   */
  record SmsRequest(@NotBlank String recipient, @NotBlank @Size(max = 480) String text) {}

  /**
   * A message received.
   *
   * @param text the message
   * @param receivedAt when it arrived
   */
  record Sms(String text, Instant receivedAt) {}

  /**
   * A recipient's messages.
   *
   * @param items newest first
   */
  record Inbox(List<Sms> items) {}
}
