package com.riskledger.service;

import com.riskledger.domain.RiskEvent;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import org.springframework.http.MediaType;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Pushes events to connected dashboards. Listeners are held in memory, so this works for a single instance. */
@Component
public class EventStream {
    private final List<SseEmitter> clients = new CopyOnWriteArrayList<>();

    public SseEmitter open() {
        SseEmitter client = new SseEmitter(0L);
        client.onCompletion(() -> clients.remove(client));
        client.onError(e -> clients.remove(client));
        clients.add(client);
        send(client, SseEmitter.event().comment("connected"));
        return client;
    }

    /** Runs after commit only, so a dashboard is never told about a change that was rolled back. */
    @TransactionalEventListener
    public void publish(RiskEvent event) {
        clients.forEach(c -> send(c, SseEmitter.event().name("risk").data(event, MediaType.APPLICATION_JSON)));
    }

    @Scheduled(fixedRate = 25_000)
    void heartbeat() {
        clients.forEach(c -> send(c, SseEmitter.event().comment("keep-alive")));
    }

    private void send(SseEmitter client, SseEmitter.SseEventBuilder event) {
        try {
            client.send(event);
        } catch (IOException | IllegalStateException e) { // the browser went away
            clients.remove(client);
        }
    }
}
