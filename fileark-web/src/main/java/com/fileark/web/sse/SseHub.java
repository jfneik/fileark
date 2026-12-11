package com.fileark.web.sse;

import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/** SSE 订阅注册表 */
@Component
public class SseHub {

    private final Map<Long, List<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter subscribe(long scanId) {
        SseEmitter emitter = new SseEmitter(0L);
        emitters.computeIfAbsent(scanId, k -> new CopyOnWriteArrayList<>()).add(emitter);
        Runnable cleanup = () -> remove(scanId, emitter);
        emitter.onCompletion(cleanup);
        emitter.onTimeout(cleanup);
        emitter.onError(e -> cleanup.run());
        return emitter;
    }

    public void send(long scanId, String event, Object data) {
        List<SseEmitter> list = emitters.get(scanId);
        if (list == null) {
            return;
        }
        for (SseEmitter emitter : list) {
            try {
                emitter.send(SseEmitter.event().name(event).data(data));
            } catch (IOException | IllegalStateException e) {
                remove(scanId, emitter);
            }
        }
    }

    public void complete(long scanId) {
        List<SseEmitter> list = emitters.remove(scanId);
        if (list != null) {
            list.forEach(SseEmitter::complete);
        }
    }

    private void remove(long scanId, SseEmitter emitter) {
        emitters.computeIfPresent(scanId, (k, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }
}
