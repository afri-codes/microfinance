package tz.com.microfinace.common.configs;

import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Messages to notification-service (templated emails, SMS) go as JSON, which is what its Jackson message converter
 * reads; Spring's default would send Java-serialised objects it cannot read. Boot applies this converter to the
 * auto-configured RabbitTemplate. Queues are declared by notification-service, so none are declared here.
 */
@Configuration
public class RabbitMQConfig {

    @Bean
    public MessageConverter jsonMessageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
