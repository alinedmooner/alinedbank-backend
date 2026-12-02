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
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Plays an SMS gateway: {@code POST /simulator/v1/sms} takes a message, and {@code GET
 * /simulator/v1/sms} lists the latest {@value #KEPT} messages, newest first: a recipient's with
 * {@code ?recipient=}, everyone's without. Messages live in memory and are lost on restart; nothing
 * is ever sent.
 */
@RestController
class SmsInboxController {

  /** Messages kept per recipient, and in the list of everyone's. */
  static final int KEPT = 20;

  /** The messages, per recipient, newest first. */
  private final Map<String, Deque<Sms>> inboxes = new ConcurrentHashMap<>();

  /** Everyone's messages, newest first. */
  private final Deque<Sms> everyone = new ArrayDeque<>();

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
    Sms sms = new Sms(request.recipient(), request.text(), clock.instant());
    keep(inboxes.computeIfAbsent(request.recipient(), recipient -> new ArrayDeque<>()), sms);
    keep(everyone, sms);
  }

  /**
   * Lists the latest messages.
   *
   * @param recipient whose messages; everyone's when absent
   * @return the messages, newest first
   */
  @GetMapping("/simulator/v1/sms")
  Inbox read(@RequestParam @Nullable String recipient) {
    Deque<Sms> inbox = recipient == null ? everyone : inboxes.get(recipient);
    if (inbox == null) {
      return new Inbox(List.of());
    }
    synchronized (inbox) {
      return new Inbox(List.copyOf(inbox));
    }
  }

  /**
   * Adds a message to a list, dropping the oldest beyond {@value #KEPT}.
   *
   * @param inbox the list
   * @param sms the message
   */
  private static void keep(Deque<Sms> inbox, Sms sms) {
    synchronized (inbox) {
      inbox.addFirst(sms);
      while (inbox.size() > KEPT) {
        inbox.removeLast();
      }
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
   * @param recipient who it was for
   * @param text the message
   * @param receivedAt when it arrived
   */
  record Sms(String recipient, String text, Instant receivedAt) {}

  /**
   * Messages.
   *
   * @param items newest first
   */
  record Inbox(List<Sms> items) {}
}
