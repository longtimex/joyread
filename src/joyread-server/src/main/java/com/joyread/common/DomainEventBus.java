package com.joyread.common;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * 进程内领域事件总线（对应 SDS 3.1.2 Spring ApplicationEventBus 跨模块解耦设计）
 */
public class DomainEventBus {
    private final Map<Class<?>, List<Consumer<Object>>> listeners = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public <T> void subscribe(Class<T> eventType, Consumer<T> handler) {
        listeners.computeIfAbsent(eventType, k -> new CopyOnWriteArrayList<>())
                .add(evt -> handler.accept((T) evt));
    }

    public void publish(Object event) {
        if (event == null) return;
        List<Consumer<Object>> handlers = listeners.get(event.getClass());
        if (handlers != null) {
            for (Consumer<Object> h : handlers) {
                try {
                    h.accept(event);
                } catch (RuntimeException ex) {
                    System.err.println("[DomainEventBus] Listener failed for " + event.getClass().getSimpleName() + ": " + ex.getMessage());
                }
            }
        }
    }

    public record BookParsedEvent(long bookId, long uploaderId, String title, boolean success) {}
    public record ProgressUpdatedEvent(long userId, long bookId, int chapterIndex, double percent, String platform) {}
    public record CardReviewedEvent(long userId, String cardUuid, int rating, int newIntervalDays) {}
    public record EntityChangedEvent(long userId, long syncVersion, String entityType, String sourceDeviceId) {}
}
