package br.com.teraploy.api;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
final class InvitationDelivery {
    private final ObjectProvider<JavaMailSender> mail;
    private final String sender;

    InvitationDelivery(
            ObjectProvider<JavaMailSender> mail, @Value("${INVITE_FROM:}") String sender) {
        this.mail = mail;
        this.sender = sender;
    }

    Map<String, Object> send(Map<String, Object> invite) {
        var client = mail.getIfAvailable();
        if (client == null || sender.isBlank()) return invite;
        var message = new SimpleMailMessage();
        message.setFrom(sender);
        message.setTo(Db.str(invite, "email"));
        message.setSubject("Convite para a equipe no Teraploy");
        message.setText(
                "Use o link em até 24 horas para entrar na equipe. Se já tiver uma conta, entre"
                        + " antes de aceitar.\n\n"
                        + invite.get("link")
                        + "\n\nSe não reconhecer o convite, ignore esta mensagem.");
        try {
            client.send(message);
            invite.remove("link");
            invite.remove("token");
        } catch (MailException unavailable) {
        }
        return invite;
    }
}
