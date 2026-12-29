package lk.warnings.report;

import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lk.warnings.account.SignedIn;
import lk.warnings.report.ReportBoard.ReportList;
import lk.warnings.report.ReportRepository.MyVote;
import lk.warnings.report.ReportService.Spot;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Community warnings. Reading is for everyone and the same for everyone; what belongs to one person is under /me. */
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
class ReportController {
    /** The pin goes in the body, because addresses end up in logs. {@code different}: reports close to it that the person was asked about and said are something else. */
    record NewReport(@NotNull Report.Type type, @NotNull Double latitude, @NotNull Double longitude, @Size(max = 100) List<@NotNull Long> different) {}

    /** A report of the signed-in person. */
    record MyReport(long id) {}

    /** {@code blocked}: the admin stopped this person from posting, voting and commenting. */
    record Standing(boolean blocked) {}

    record NewVote(@NotNull Report.Vote vote) {}

    private final ReportService reports;
    private final Blocks blocks;

    ReportController(ReportService reports, Blocks blocks) {
        this.reports = reports;
        this.blocks = blocks;
    }

    /** All active ones at once: the map of the whole country needs them all. */
    @GetMapping("/reports")
    @ApiResponse(responseCode = "200", content = @Content(schema = @Schema(implementation = ReportList.class)))
    ResponseEntity<byte[]> reports(@RequestHeader(name = HttpHeaders.ACCEPT_ENCODING, defaultValue = "") @Parameter(hidden = true) String accepts) {
        ReportBoard.Answer all = reports.all();
        var answer = ResponseEntity.ok().header(HttpHeaders.VARY, HttpHeaders.ACCEPT_ENCODING);
        // nginx passes on what is zipped already as it is. Someone who refuses it (q=0) is rare and gets the plain one.
        return accepts.contains("gzip") && !accepts.matches(".*gzip\\s*;\\s*q=0(\\.0*)?\\s*(,.*)?")
            ? answer.header(HttpHeaders.CONTENT_ENCODING, "gzip").body(all.zipped()) : answer.body(all.plain());
    }

    @GetMapping("/me/reports")
    List<MyReport> myReports(HttpServletRequest request) {
        return reports.of(SignedIn.userId(request)).stream().map(MyReport::new).toList();
    }

    @PostMapping("/me/reports")
    @ResponseStatus(HttpStatus.CREATED)
    MyReport postReport(@Valid @RequestBody NewReport body, HttpServletRequest request) {
        return new MyReport(reports.post(SignedIn.userId(request), body.type(), new Spot(body.latitude(), body.longitude()),
            body.different() == null ? List.of() : body.different()));
    }

    /** My votes on active reports. */
    @GetMapping("/me/votes")
    List<MyVote> myVotes(HttpServletRequest request) {
        return reports.votesOf(SignedIn.userId(request));
    }

    /** One vote per person and report, so sending it again or changing it goes to the same address. */
    @PutMapping("/me/votes/{report}")
    MyVote vote(@PathVariable long report, @Valid @RequestBody NewVote body, HttpServletRequest request) {
        return reports.vote(SignedIn.userId(request), report, body.vote());
    }

    @GetMapping("/me/flags")
    List<Long> myFlags(HttpServletRequest request) {
        return reports.flagsOf(SignedIn.userId(request));
    }

    /** Asks the admin to look at a bad post. Sending it again changes nothing. */
    @PutMapping("/me/flags/{report}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void flag(@PathVariable long report, HttpServletRequest request) {
        reports.flag(SignedIn.userId(request), report);
    }

    /** Whether I may post, vote and comment. */
    @GetMapping("/me/standing")
    Standing myStanding(HttpServletRequest request) {
        return new Standing(blocks.has(SignedIn.userId(request)));
    }

    @DeleteMapping("/me/reports/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteReport(@PathVariable long id, HttpServletRequest request) {
        reports.withdraw(SignedIn.userId(request), id);
    }
}
