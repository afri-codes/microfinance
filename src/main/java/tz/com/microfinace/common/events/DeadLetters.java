package tz.com.microfinace.common.events;

import afriUtils.enums.ResponseEnum;
import afriUtils.responses.AfriException;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.springframework.aop.support.AopUtils;
import org.springframework.context.ApplicationContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import tz.com.microfinace.auth.services.AuthContext;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Dead letters of the asynchronous handlers (BP-46 event replay). A {@code @TransactionalEventListener} or
 * {@code @KafkaListener} of this application that throws would otherwise only log the error and the event would be
 * lost; here the event is stored with the handler and the error, the failure is not re-thrown (a Kafka message is not
 * redelivered forever), and operations staff replay it once the cause is fixed, or discard it with a reason.
 */
@Slf4j
@Aspect
@Component
public class DeadLetters {
    private static final ThreadLocal<Boolean> REPLAYING = new ThreadLocal<>();
    private final FailedEventRepository repository;
    private final ApplicationContext context;
    private final JsonMapper json = JsonMapper.builder().build();

    public DeadLetters(FailedEventRepository repository, ApplicationContext context) {
        this.repository = repository;
        this.context = context;
    }

    @Around("within(tz.com.microfinace..*) && (@annotation(org.springframework.transaction.event.TransactionalEventListener)"
            + " || @annotation(org.springframework.kafka.annotation.KafkaListener))")
    public Object capture(ProceedingJoinPoint pjp) throws Throwable {
        try {
            return pjp.proceed();
        } catch (Throwable e) {
            if (Boolean.TRUE.equals(REPLAYING.get()) || pjp.getArgs().length != 1) throw e;
            Method m = ((MethodSignature) pjp.getSignature()).getMethod();
            Object event = pjp.getArgs()[0];
            try {
                record(beanName(pjp.getTarget()) + "#" + m.getName(), event, e);
            } catch (RuntimeException storeFailure) {
                log.error("Could not store failed event for {}: {}", m.getName(), storeFailure.getMessage());
                throw e;
            }
            log.error("EVENT_DEAD_LETTER {}#{} {}: {}", pjp.getTarget().getClass().getSimpleName(), m.getName(), event.getClass().getSimpleName(), e.getMessage());
            return null;
        }
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String handler, Object event, Throwable e) {
        FailedEvent f = new FailedEvent();
        f.setHandler(handler);
        f.setEventType(event.getClass().getName());
        f.setPayload(event instanceof String s ? s : json.writeValueAsString(event));
        f.setError(message(e));
        f.setLastAttemptAt(LocalDateTime.now());
        repository.save(f);
    }

    public List<FailedEvent> open() {
        return repository.findTop500ByStatusOrderByCreatedAt(FailedEvent.Status.FAILED);
    }

    /** Calls the handler again with the stored event (through its proxy, so its transaction applies). */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public FailedEvent replay(UUID id, AuthContext ctx) {
        requirePlatform(ctx);
        FailedEvent f = repository.findById(id).orElseThrow(() -> new AfriException("Failed event not found", ResponseEnum.NOT_FOUND));
        if (f.getStatus() != FailedEvent.Status.FAILED) throw new AfriException("The event is " + f.getStatus(), ResponseEnum.VALIDATION_ERROR);
        f.setAttempts(f.getAttempts() + 1);
        f.setLastAttemptAt(LocalDateTime.now());
        REPLAYING.set(true);
        try {
            String[] h = f.getHandler().split("#");
            Object bean = context.getBean(h[0]);
            Class<?> type = Class.forName(f.getEventType());
            Object event = type == String.class ? f.getPayload() : json.readValue(f.getPayload(), type);
            Method m = AopUtils.getTargetClass(bean).getMethod(h[1], type);
            m.invoke(bean, event);
            f.setStatus(FailedEvent.Status.REPLAYED);
            f.setResolvedBy(ctx.userId());
            log.info("EVENT_REPLAYED {} {} by {}", f.getHandler(), f.getId(), ctx.userId());
        } catch (InvocationTargetException e) {
            f.setError(message(e.getTargetException()));
        } catch (Exception e) {
            f.setError("Replay could not start: " + message(e));
        } finally {
            REPLAYING.remove();
        }
        return repository.save(f);
    }

    public FailedEvent discard(UUID id, String reason, AuthContext ctx) {
        requirePlatform(ctx);
        if (reason == null || reason.isBlank()) throw new AfriException("Say why the event is discarded", ResponseEnum.VALIDATION_ERROR);
        FailedEvent f = repository.findById(id).orElseThrow(() -> new AfriException("Failed event not found", ResponseEnum.NOT_FOUND));
        f.setStatus(FailedEvent.Status.DISCARDED);
        f.setResolvedBy(ctx.userId());
        f.setResolutionNote(reason.trim());
        return repository.save(f);
    }

    private String beanName(Object target) {
        Class<?> type = AopUtils.getTargetClass(target);
        String[] names = context.getBeanNamesForType(type);
        return names.length > 0 ? names[0] : type.getName();
    }

    private static String message(Throwable e) {
        String m = e.getClass().getSimpleName() + ": " + e.getMessage();
        return m.length() > 2000 ? m.substring(0, 2000) : m;
    }

    private static void requirePlatform(AuthContext ctx) {
        if (!ctx.isPlatform()) throw new AfriException("Failed events are handled by platform operations", ResponseEnum.FORBIDDEN);
    }
}
