package lk.warnings.admin;

import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** SecurityConfig lets only the admin reach anything under /api/v1/admin. */
@RestController
@RequestMapping(path = "/api/v1/admin", produces = MediaType.APPLICATION_JSON_VALUE)
class AdminController {
    private final AdminLog log;

    AdminController(AdminLog log) {
        this.log = log;
    }

    /** Newest first. For the next page, send the number of the last line as {@code before}. */
    @GetMapping("/log")
    AdminLog.LogPage adminLog(@RequestParam(required = false) Long before) {
        return log.page(before == null ? Long.MAX_VALUE : before);
    }
}
