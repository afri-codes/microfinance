package tz.com.microfinace.auth.services;

import afriUtils.dto.SmsBody;
import afriUtils.dto.TemplatedEmail;
import afriUtils.enums.EmailType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.test.util.ReflectionTestUtils;
import tz.com.microfinace.auth.entities.User;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AccountNotifierTest {
    @Mock RabbitTemplate rabbitTemplate;
    AccountNotifier notifier;
    User user;

    @BeforeEach
    void setUp() {
        notifier = new AccountNotifier(rabbitTemplate);
        ReflectionTestUtils.setField(notifier, "templatedEmailQueue", "templated_emails_queue");
        ReflectionTestUtils.setField(notifier, "smsOutQueue", "smsout_queue");
        ReflectionTestUtils.setField(notifier, "activationUrl", "https://app.example/activate");
        ReflectionTestUtils.setField(notifier, "resetPasswordUrl", "https://app.example/reset?token=");
        user = User.builder().name("Asha Juma").firstName("Asha").email("asha@mwanga.example").mobileNumber("+255 712 000 001")
                .tenantId(UUID.randomUUID()).build();
        user.setId(UUID.randomUUID());
    }

    @Test
    void activationEmailCarriesTheTemplatePlaceholdersNotificationServiceExpects() {
        notifier.sendActivation(user, "raw-token", "123456");

        ArgumentCaptor<TemplatedEmail> email = ArgumentCaptor.forClass(TemplatedEmail.class);
        verify(rabbitTemplate).convertAndSend(eq("templated_emails_queue"), email.capture());
        assertThat(email.getValue().getTo()).isEqualTo("asha@mwanga.example");
        // account-activation.html uses {{name}}, {{activationLink}} and {{activationCode}}
        assertThat(email.getValue().getProperties()).containsEntry("activationLink", "https://app.example/activate?token=raw-token")
                .containsEntry("activationCode", "123456").containsEntry("name", "Asha Juma");
        assertThat(email.getValue().getCompanyId()).isEqualTo(user.getTenantId().toString());
    }

    @Test
    void smsIsSkippedUntilAnSmsClientIsConfiguredThenSentWithItsCredentials() {
        notifier.sendActivation(user, "raw-token", "123456");
        verify(rabbitTemplate, never()).convertAndSend(eq("smsout_queue"), any(Object.class));

        ReflectionTestUtils.setField(notifier, "smsClientId", "mf-client");
        ReflectionTestUtils.setField(notifier, "smsClientSecret", "s3cret");
        notifier.sendActivation(user, "raw-token", "123456");

        ArgumentCaptor<SmsBody> sms = ArgumentCaptor.forClass(SmsBody.class);
        verify(rabbitTemplate).convertAndSend(eq("smsout_queue"), sms.capture());
        assertThat(sms.getValue().getClientId()).isEqualTo("mf-client");
        assertThat(sms.getValue().getClientSecret()).isEqualTo("s3cret");
        assertThat(sms.getValue().getSenderMobileNumber()).containsExactly("255712000001");
        assertThat(sms.getValue().getMessage()).contains("123456");
    }

    @Test
    void aBrokerFailureNeverBreaksTheCaller() {
        doThrow(new RuntimeException("broker down")).when(rabbitTemplate).convertAndSend(eq("templated_emails_queue"), any(Object.class));
        notifier.sendPasswordReset(user, "raw-token"); // no exception
    }

    /** What notification-service does: its Jackson 2 converter must read what this app's converter writes. */
    @Test
    void messagesAreJsonThatNotificationServicesConverterReadsBack() {
        TemplatedEmail email = new TemplatedEmail();
        email.setEmailType(EmailType.PASSWORD_RESET);
        email.setTo("asha@mwanga.example");
        email.setSubject("Account password reset link");
        email.setProperties(java.util.Map.of("name", "Asha Juma", "resetUrl", "https://app.example/reset?token=t"));
        SmsBody sms = new SmsBody();
        sms.setClientId("mf-client");
        sms.setClientSecret("s3cret");
        sms.setMessage("Activation code: 123456");
        sms.setSenderMobileNumber(List.of("255712000001"));

        JacksonJsonMessageConverter ours = new JacksonJsonMessageConverter();
        Jackson2JsonMessageConverter theirs = new Jackson2JsonMessageConverter();

        Message emailMessage = ours.toMessage(email, new MessageProperties());
        assertThat(emailMessage.getMessageProperties().getContentType()).isEqualTo("application/json");
        TemplatedEmail received = (TemplatedEmail) theirs.fromMessage(emailMessage);
        assertThat(received.getEmailType()).isEqualTo(EmailType.PASSWORD_RESET);
        assertThat(received.getTo()).isEqualTo("asha@mwanga.example");
        assertThat(received.getProperties()).containsEntry("resetUrl", "https://app.example/reset?token=t");

        SmsBody receivedSms = (SmsBody) theirs.fromMessage(ours.toMessage(sms, new MessageProperties()));
        assertThat(receivedSms.getClientId()).isEqualTo("mf-client");
        assertThat(receivedSms.getSenderMobileNumber()).containsExactly("255712000001");
    }
}
