package lk.warnings.mail;

import jakarta.mail.MessagingException;
import lk.warnings.web.Refused;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.task.TaskExecutor;
import org.springframework.core.task.TaskRejectedException;
import org.springframework.http.HttpStatus;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/** Sends mail outside the request. Mail errors can quote the address, so only their type is ever logged. */
@Component
public class Mailer {
    private static final Logger LOG = LoggerFactory.getLogger(Mailer.class);
    private static final int[] WAIT_SECONDS = {2, 10};

    private final JavaMailSenderImpl server;
    private final TaskExecutor background;
    private final String from;

    Mailer(JavaMailSenderImpl server, @Qualifier("applicationTaskExecutor") TaskExecutor background, @Value("${app.mail-from}") String from) {
        this.server = server;
        this.background = background;
        this.from = from;
    }

    /** Says so at once when the mail server does not answer, whoever the mail is for. */
    public void mustBeUp() {
        try {
            server.testConnection();
        } catch (MessagingException e) {
            LOG.error("The mail server does not answer: {}", e.getClass().getSimpleName());
            throw down();
        }
    }

    /** Runs work that ends in a mail. The caller's answer cannot depend on it, so it gives nothing away about who has an account. */
    public void later(Runnable work) {
        try {
            background.execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException e) {
                    LOG.error("Mail was not sent: {}", e.getClass().getSimpleName());
                }
            });
        } catch (TaskRejectedException e) {
            LOG.error("Too many mails are waiting");
            throw down();
        }
    }

    /** One try, for a caller that comes back later by itself. Only call this inside {@link #later} too. */
    public void sendOnce(String to, String subject, String text) {
        SimpleMailMessage mail = new SimpleMailMessage();
        mail.setFrom(from);
        mail.setTo(to);
        mail.setSubject(subject);
        mail.setText(text);
        server.send(mail);
    }

    /** Only call this inside {@link #later}: it waits and tries again when sending fails. */
    public void send(String to, String subject, String text) {
        for (int i = 0; ; i++) {
            try {
                sendOnce(to, subject, text);
                return;
            } catch (MailException e) {
                if (i == WAIT_SECONDS.length) throw e;
                try {
                    Thread.sleep(WAIT_SECONDS[i] * 1000L);
                } catch (InterruptedException stop) {
                    Thread.currentThread().interrupt();
                    throw e;
                }
            }
        }
    }

    private static Refused down() {
        return new Refused(HttpStatus.SERVICE_UNAVAILABLE, Refused.Reason.MAIL_DOWN, "Email is not working right now. Try again later.");
    }
}
