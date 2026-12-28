package lk.warnings.alert;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** Lets the tests of other packages do what the timer does. */
@Component
public class AlertSteps {
    @Autowired private AlertSender sender;
    @Autowired private AlertRepository alerts;
    @Autowired private PushKey key;

    /** Works out who has to be told what, and sends all of it. */
    public void run() throws InterruptedException {
        sender.run();
    }

    /** The same through the timer's own door: comes back at once. */
    public void look() {
        sender.look();
    }

    /** Only works out who gets this alert. */
    public int plan(long alert) {
        return alerts.plan(alert, key.open());
    }

    /** The questions asked every few seconds. */
    public void ask() {
        alerts.failed(Long.MAX_VALUE);
        alerts.giveUp();
        alerts.open();
        alerts.due(AlertSender.BATCH).forEach(alerts::take);
    }

    public String key() {
        return key.open();
    }
}
