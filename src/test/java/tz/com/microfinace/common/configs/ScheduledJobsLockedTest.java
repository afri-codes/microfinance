package tz.com.microfinace.common.configs;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Production runs several pods, and every pod's scheduler fires each job: without a ShedLock lock a job runs once per
 * pod (refunds, invoices and fees twice). ShedLock also refuses to lock a method returning a primitive, so a job that
 * returns a count is scheduled through a void wrapper.
 */
class ScheduledJobsLockedTest {
    /** Jobs that must run on every pod: each flushes what that pod collected. */
    static final Set<String> PER_POD = Set.of("tz.com.microfinace.billing.services.ApiMetering.flush");

    @Test
    void everyScheduledJobIsLockedToOnePod() throws Exception {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Component.class));
        List<String> unlocked = new ArrayList<>(), primitive = new ArrayList<>(), lockNames = new ArrayList<>();
        int jobs = 0;
        for (BeanDefinition bean : scanner.findCandidateComponents("tz.com.microfinace")) {
            for (Method m : Class.forName(bean.getBeanClassName()).getDeclaredMethods()) {
                if (!m.isAnnotationPresent(Scheduled.class)) continue;
                jobs++;
                String name = m.getDeclaringClass().getName() + "." + m.getName();
                SchedulerLock lock = m.getAnnotation(SchedulerLock.class);
                if (lock == null) {
                    if (!PER_POD.contains(name)) unlocked.add(name);
                    continue;
                }
                lockNames.add(lock.name());
                if (m.getReturnType().isPrimitive() && m.getReturnType() != void.class) primitive.add(name);
            }
        }
        assertThat(jobs).isGreaterThan(30);
        assertThat(unlocked).as("scheduled jobs without @SchedulerLock").isEmpty();
        assertThat(primitive).as("locked jobs returning a primitive (ShedLock refuses them)").isEmpty();
        assertThat(new HashSet<>(lockNames)).as("lock names are unique").hasSameSizeAs(lockNames);
    }
}
