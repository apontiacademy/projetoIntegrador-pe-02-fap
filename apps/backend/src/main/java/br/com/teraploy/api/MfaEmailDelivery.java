package br.com.teraploy.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

@Component
final class MfaEmailDelivery {
    private final ObjectProvider<JavaMailSender> mail;
    private final String sender;
    private final String host;

    MfaEmailDelivery(
            ObjectProvider<JavaMailSender> mail,
            @Value("${MFA_EMAIL_FROM:}") String sender,
            @Value("${INVITE_FROM:}") String invitationSender,
            @Value("${spring.mail.host:}") String host) {
        this.mail = mail;
        this.sender = sender.isBlank() ? invitationSender : sender;
        this.host = host;
    }

    boolean available() {
        return !host.isBlank() && !sender.isBlank() && mail.getIfAvailable() != null;
    }

    boolean send(String email, String code) {
        var client = mail.getIfAvailable();
        if (client == null || host.isBlank() || sender.isBlank()) return false;
        var message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(email);
        message.setSubject("Código de acesso ao Teraploy");
        message.setText(
                "Código de verificação: " + code + "\n\n"
                        + "Use o código na tela de acesso do Teraploy. Ele expira em até 3 minutos. "
                        + "Se você não iniciou este acesso, ignore a mensagem.");
        try {
            client.send(message);
            return true;
        } catch (MailException unavailable) {
            return false;
        }
    }
}
