package com.riskledger.web;

import com.riskledger.domain.RiskEvent;
import com.riskledger.repository.RiskEventRepository;
import com.riskledger.service.EventStream;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/events")
@Tag(name = "Events")
public class EventController {
    private final RiskEventRepository events;
    private final EventStream stream;

    public EventController(RiskEventRepository events, EventStream stream) {
        this.events = events;
        this.stream = stream;
    }

    @GetMapping
    public List<RiskEvent> recent() {
        return events.findTop30ByOrderByIdDesc();
    }

    @GetMapping(path = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        return stream.open();
    }
}
