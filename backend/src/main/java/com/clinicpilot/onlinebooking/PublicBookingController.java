package com.clinicpilot.onlinebooking;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.clinicpilot.onlinebooking.OnlineBookingDtos.BookingView;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.CancelBookingRequest;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.Confirmation;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.FreeDay;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.OnlineBookingRequest;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.PublicBookingPage;
import com.clinicpilot.onlinebooking.OnlineBookingDtos.RescheduleBookingRequest;

import jakarta.validation.Valid;

/**
 * Online booking without a sign-in. {@code /booking/{token}} is the clinic's
 * link, the same token its QR code carries; {@code /bookings/{manageToken}} is
 * the private link to one booking. The clinic always comes from the token.
 */
@RestController
@RequestMapping("/api/v1/public")
public class PublicBookingController {

    private final PublicBookingService service;

    public PublicBookingController(PublicBookingService service) {
        this.service = service;
    }

    @GetMapping("/booking/{token}")
    public PublicBookingPage page(@PathVariable("token") String token) {
        return service.page(token);
    }

    @GetMapping("/booking/{token}/doctors/{doctorId}/free-times")
    public List<FreeDay> freeTimes(@PathVariable("token") String token, @PathVariable("doctorId") UUID doctorId) {
        return service.freeTimes(token, doctorId);
    }

    @PostMapping("/booking/{token}")
    @ResponseStatus(HttpStatus.CREATED)
    public Confirmation book(@PathVariable("token") String token, @Valid @RequestBody OnlineBookingRequest request) {
        return service.book(token, request);
    }

    @GetMapping("/bookings/{manageToken}")
    public BookingView booking(@PathVariable("manageToken") String manageToken) {
        return service.view(manageToken);
    }

    @GetMapping("/bookings/{manageToken}/free-times")
    public List<FreeDay> freeTimesFor(@PathVariable("manageToken") String manageToken) {
        return service.freeTimesFor(manageToken);
    }

    @PostMapping("/bookings/{manageToken}/cancel-request")
    public BookingView requestCancel(@PathVariable("manageToken") String manageToken,
                                     @Valid @RequestBody CancelBookingRequest request) {
        return service.requestCancel(manageToken, request);
    }

    @PostMapping("/bookings/{manageToken}/reschedule-request")
    public BookingView requestReschedule(@PathVariable("manageToken") String manageToken,
                                         @Valid @RequestBody RescheduleBookingRequest request) {
        return service.requestReschedule(manageToken, request);
    }
}
