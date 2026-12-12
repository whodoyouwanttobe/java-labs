package org.example.server.event;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.example.server.ContactService;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Канал «живых» изменений: Server-Sent Events.
 *
 * <p>Клиент один раз открывает {@code GET /api/events} и получает события по мере их появления.
 * При обрыве переподключается с заголовком {@code Last-Event-ID} — сервер догоняет пропущенное
 * из {@link EventLog}. Раз в 15 секунд уходит комментарий-пульс, чтобы прокси не закрыли
 * «молчащее» соединение.
 */
@RestController
@RequestMapping("/api/events")
public class EventController {

    private static final long HEARTBEAT_MS = 15_000;

    private final EventLog log;
    private final List<SseEmitter> emitters = new CopyOnWriteArrayList<>();
    /** Один замок и на догон при подписке, и на рассылку — иначе события могут обогнать историю. */
    private final Object sendLock = new Object();
    private final ContactService service;

    public EventController(ContactService service) {
        this.service = service;
        this.log = service.eventLog();
    }

    @PostConstruct
    void register() {
        service.addEventListener(this::broadcast);
    }

    @PreDestroy
    void closeAll() {
        synchronized (sendLock) {
            for (SseEmitter emitter : emitters) {
                emitter.complete();
            }
            emitters.clear();
        }
    }

    @GetMapping(produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream(@RequestHeader(name = "Last-Event-ID", required = false) String lastEventId,
                             @RequestParam(name = "since", required = false) Long since) {
        long from = parseRevision(lastEventId, since);
        SseEmitter emitter = new SseEmitter(0L);
        emitter.onCompletion(() -> emitters.remove(emitter));
        emitter.onTimeout(() -> emitters.remove(emitter));
        emitter.onError(error -> emitters.remove(emitter));

        synchronized (sendLock) {
            emitters.add(emitter);
            try {
                // Комментарий сразу сбрасывает заголовки: без него клиент не узнает, что подписка жива.
                emitter.send(SseEmitter.event().comment("connected"));
                for (ContactEvent event : log.since(from)) {
                    send(emitter, event);
                }
            } catch (IOException | IllegalStateException error) {
                emitters.remove(emitter);
                emitter.completeWithError(error);
            }
        }
        return emitter;
    }

    /** Журнал за прошлое — для панели истории и для клиентов без SSE. */
    @GetMapping(value = "/history", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ContactEvent> history(@RequestParam(name = "since", defaultValue = "0") long since) {
        return log.since(since);
    }

    /** Текущая ревизия: клиент сравнивает её со своей, чтобы понять, нужен ли полный снимок. */
    @GetMapping(value = "/revision", produces = MediaType.APPLICATION_JSON_VALUE)
    public Revision revision() {
        return new Revision(log.currentRevision());
    }

    private void broadcast(ContactEvent event) {
        synchronized (sendLock) {
            for (SseEmitter emitter : emitters) {
                try {
                    send(emitter, event);
                } catch (IOException | IllegalStateException error) {
                    emitters.remove(emitter);
                    emitter.complete();
                }
            }
        }
    }

    @Scheduled(fixedRate = HEARTBEAT_MS)
    public void heartbeat() {
        synchronized (sendLock) {
            for (SseEmitter emitter : emitters) {
                try {
                    emitter.send(SseEmitter.event().comment("ping"));
                } catch (IOException | IllegalStateException error) {
                    emitters.remove(emitter);
                    emitter.complete();
                }
            }
        }
    }

    private static void send(SseEmitter emitter, ContactEvent event) throws IOException {
        emitter.send(SseEmitter.event()
                .id(Long.toString(event.id()))
                .name(event.kind().name().toLowerCase(Locale.ROOT))
                .data(event, MediaType.APPLICATION_JSON));
    }

    private static long parseRevision(String lastEventId, Long since) {
        if (lastEventId != null && !lastEventId.isBlank()) {
            try {
                return Long.parseLong(lastEventId.trim());
            } catch (NumberFormatException ignored) {
                // некорректный заголовок трактуем как «догонять нечего»
            }
        }
        return since == null ? Long.MAX_VALUE : Math.max(0, since);
    }

    /** Ответ {@code GET /api/events/revision}. */
    public record Revision(long revision) {
    }
}
