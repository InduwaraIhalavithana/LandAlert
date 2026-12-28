package lk.warnings.alert;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lk.warnings.account.SignedIn;
import lk.warnings.alert.DeviceRepository.Saved;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Optional;

/** Alerts in the browser that asks. There is no list of a person's other devices, and none can be changed from here. */
@RestController
@RequestMapping(path = "/api/v1/me/device", produces = MediaType.APPLICATION_JSON_VALUE)
class DeviceController {
    /** What the browser's push service gave it. */
    record NewDevice(@NotNull @Size(max = 1000) String endpoint, @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{87}") String p256dh,
                     @NotNull @Pattern(regexp = "[A-Za-z0-9_-]{22}") String auth, @NotNull @Pattern(regexp = "en|si|ta") String language) {}

    /** {@code key}: our public key, which the browser needs to turn alerts on. The other two are missing when alerts are off here. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    record Device(String key, @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED) String endpoint,
                  @Schema(requiredMode = Schema.RequiredMode.NOT_REQUIRED) String language) {}

    private final DeviceService devices;
    private final DeviceCookie cookie;
    private final PushKey key;

    DeviceController(DeviceService devices, DeviceCookie cookie, PushKey key) {
        this.devices = devices;
        this.cookie = cookie;
        this.key = key;
    }

    @GetMapping
    Device device(HttpServletRequest request, HttpServletResponse response) {
        Optional<String> token = DeviceCookie.of(request);
        Optional<Saved> saved = devices.find(SignedIn.userId(request), token);
        if (saved.isPresent()) cookie.give(token.orElseThrow(), response);
        return new Device(key.open(), saved.map(Saved::endpoint).orElse(null), saved.map(Saved::language).orElse(null));
    }

    /** Also for another language, or a new address of the same browser. */
    @PutMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void turnOn(@Valid @RequestBody NewDevice body, HttpServletRequest request, HttpServletResponse response) {
        String token = DeviceCookie.of(request).orElseGet(DeviceCookie::made);
        devices.turnOn(SignedIn.userId(request), body.endpoint(), body.p256dh(), body.auth(), body.language(), token);
        cookie.give(token, response);
    }

    @DeleteMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void turnOff(HttpServletRequest request, HttpServletResponse response) {
        devices.turnOff(SignedIn.userId(request), DeviceCookie.of(request));
        cookie.takeBack(response);
    }
}
