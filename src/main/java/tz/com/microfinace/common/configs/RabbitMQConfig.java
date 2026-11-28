package tz.com.microfinace.common.configs;

import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Messages to notification-service (templated emails, SMS) go as JSON, which is what its Jackson message converter
 * reads; Spring's default would send Java-serialised objects it cannot read. Boot applies this converter to the
 * auto-configured RabbitTemplate. Queues are declared by notification-service; the delivery-report queue is declared here
 * too (same durable definition) so this listener starts even before notification-service has.
 */
@Configuration
public class RabbitMQConfig {

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }

    @Bean
    public org.springframework.amqp.core.Queue smsDeliveryReportQueue(
            @org.springframework.beans.factory.annotation.Value("${notification.sms.delivery-queue:sms_delivery_reports}") String name) {
        return new org.springframework.amqp.core.Queue(name, true);
    }
}
