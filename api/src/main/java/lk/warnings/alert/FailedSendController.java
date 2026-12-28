package lk.warnings.alert;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** For the admin: which alerts did not arrive, and why. Never whose they were. SecurityConfig lets only the admin in. */
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
class FailedSendController {
    record FailedPage(List<AlertRepository.Failed> sends, boolean more) {}

    private final AlertRepository alerts;

    FailedSendController(AlertRepository alerts) {
        this.alerts = alerts;
    }

    /** Newest first. For the next page, send the last number as {@code before}. */
    @GetMapping("/failed-sends")
    FailedPage failed(@RequestParam(required = false) Long before) {
        List<AlertRepository.Failed> found = alerts.failed(before == null ? Long.MAX_VALUE : before);
        return new FailedPage(found.stream().limit(AlertRepository.PAGE).toList(), found.size() > AlertRepository.PAGE);
    }
}
